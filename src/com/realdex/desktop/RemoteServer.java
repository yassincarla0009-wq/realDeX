package com.realdex.desktop;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * "Laptop control": lets the realDeX Remote app on a PC drive the phone with the PC's keyboard and mouse.
 *
 * Runs as the shell user (started by realDeX through Stellar):
 *   CLASSPATH=<realDeX apk> app_process / com.realdex.desktop.RemoteServer PORT CODE
 *
 * It creates a virtual USB keyboard and mouse with Linux UHID (/dev/uhid), so Android sees real devices:
 * real cursor, real typing, and realDeX moves them to the TV like a plugged-in mouse.
 *
 * Protocol (TCP): the client first sends the pairing code and a newline, then frames:
 *   0x01 mouse:    buttons(u8) dx(i16 LE) dy(i16 LE) wheel(i8) hwheel(i8)
 *   0x02 keyboard: 8-byte boot keyboard report (modifiers, 0, 6 key usages)
 *   0x03 ping
 */
public final class RemoteServer {

    private static final int UHID_DESTROY = 1, UHID_CREATE2 = 11, UHID_INPUT2 = 12;
    private static final int BUS_USB = 0x03;
    private static final int EVENT_SIZE = 4 + 128 + 64 + 64 + 2 + 2 + 4 + 4 + 4 + 4 + 4096;

    /** Standard boot keyboard: modifier bits, a reserved byte, then up to 6 pressed keys. */
    private static final byte[] KEYBOARD_DESC = hex(
            "05 01 09 06 A1 01 05 07 19 E0 29 E7 15 00 25 01 75 01 95 08 81 02 95 01 75 08 81 01 "
          + "95 06 75 08 15 00 25 65 05 07 19 00 29 65 81 00 C0");
    /** Mouse: 5 buttons, 16-bit relative X/Y, vertical wheel and horizontal pan. */
    private static final byte[] MOUSE_DESC = hex(
            "05 01 09 02 A1 01 09 01 A1 00 05 09 19 01 29 05 15 00 25 01 95 05 75 01 81 02 95 01 75 03 81 01 "
          + "05 01 09 30 09 31 16 01 80 26 FF 7F 75 10 95 02 81 06 "
          + "09 38 15 81 25 7F 75 08 95 01 81 06 "
          + "05 0C 0A 38 02 15 81 25 7F 75 08 95 01 81 06 C0 C0");

    private static RandomAccessFile keyboard, mouse;

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        String code = args[1];

        keyboard = create("realDeX Remote Keyboard", 0x0001, KEYBOARD_DESC);
        mouse = create("realDeX Remote Mouse", 0x0002, MOUSE_DESC);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            destroy(keyboard);
            destroy(mouse);
        }));
        // give Android a moment to pick up the new devices, then put them on the TV like a real mouse
        Thread.sleep(800);
        moveToTv();

        ServerSocket server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(port));
        System.out.println("realDeX Remote listening on " + port);
        while (true) {
            Socket s = server.accept();
            s.setTcpNoDelay(true);
            try {
                serve(s, code);
            } catch (Exception e) {
                System.out.println("client gone: " + e);
            } finally {
                releaseAll();
                try { s.close(); } catch (IOException ignored) { }
            }
        }
    }

    private static void serve(Socket s, String code) throws IOException {
        s.setSoTimeout(30_000);
        DataInputStream in = new DataInputStream(s.getInputStream());
        String hello = readLine(in);
        if (!code.equals(hello.trim())) {
            s.getOutputStream().write("NO\n".getBytes(StandardCharsets.US_ASCII));
            return;
        }
        s.getOutputStream().write("OK\n".getBytes(StandardCharsets.US_ASCII));
        s.setSoTimeout(0);
        moveToTv();   // the TV may have reconnected since the devices were made
        byte[] kb = new byte[8], ms = new byte[7];
        while (true) {
            int type = in.read();
            if (type < 0) return;
            if (type == 1) {
                in.readFully(ms);
                input(mouse, ms);
            } else if (type == 2) {
                in.readFully(kb);
                input(keyboard, kb);
            } else if (type != 3) {
                return;   // unknown frame: drop the client
            }
        }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0 && c != '\n' && sb.length() < 64) sb.append((char) c);
        return sb.toString();
    }

    /** Let go of every key and button (client disconnected). */
    private static void releaseAll() {
        try {
            input(keyboard, new byte[8]);
            input(mouse, new byte[7]);
        } catch (IOException ignored) { }
    }

    private static void moveToTv() {
        try { MouseToTv.main(new String[]{"tv"}); } catch (Throwable t) { System.out.println("move to TV: " + t); }
    }

    // ------------------------------------------------------------------ UHID

    private static RandomAccessFile create(String name, int product, byte[] desc) throws IOException {
        RandomAccessFile f = new RandomAccessFile("/dev/uhid", "rw");
        ByteBuffer b = ByteBuffer.allocate(EVENT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(UHID_CREATE2);
        byte[] n = name.getBytes(StandardCharsets.US_ASCII);
        b.put(n, 0, Math.min(n.length, 127));
        b.position(4 + 128 + 64 + 64);
        b.putShort((short) desc.length);
        b.putShort((short) BUS_USB);
        b.putInt(0x18D1);          // vendor
        b.putInt(product);         // product
        b.putInt(1);               // version
        b.putInt(0);               // country
        b.put(desc);
        f.write(b.array());
        // drain the events the kernel sends back (start/open/close), so its queue never fills up
        Thread reader = new Thread(() -> {
            byte[] buf = new byte[EVENT_SIZE];
            try { while (f.read(buf) > 0) { } } catch (IOException ignored) { }
        });
        reader.setDaemon(true);
        reader.start();
        return f;
    }

    private static synchronized void input(RandomAccessFile f, byte[] report) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(4 + 2 + report.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(UHID_INPUT2);
        b.putShort((short) report.length);
        b.put(report);
        f.write(b.array());
    }

    private static void destroy(RandomAccessFile f) {
        if (f == null) return;
        try {
            ByteBuffer b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
            b.putInt(UHID_DESTROY);
            f.write(b.array());
            f.close();
        } catch (IOException ignored) { }
    }

    private static byte[] hex(String s) {
        s = s.replace(" ", "");
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
