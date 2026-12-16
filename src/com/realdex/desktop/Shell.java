package com.realdex.desktop;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shell access through Stellar, so realDeX can do what only adb could before (move the mouse to the TV,
 * close windows, resize them) without the laptop.
 *
 * Stellar speaks the Shizuku protocol. This is a tiny hand-written client for it: the server sends its
 * binder to {@link StellarProvider}, we attach, ask for permission, and run commands with newProcess().
 */
final class Shell {

    static final String STELLAR_PKG = "roro.stellar.manager";

    private static final String SERVICE = "moe.shizuku.server.IShizukuService";
    private static final String APPLICATION = "moe.shizuku.server.IShizukuApplication";
    private static final String PROCESS = "moe.shizuku.server.IRemoteProcess";
    private static final int GET_UID = 4, NEW_PROCESS = 8, REQUEST_PERMISSION = 15, CHECK_SELF_PERMISSION = 16,
            ATTACH_APPLICATION = 18;
    private static final int P_INPUT = 2, P_WAIT_FOR = 4;
    private static final int APP_BIND = 2, APP_PERMISSION_RESULT = 3;

    private static volatile IBinder service;
    private static volatile boolean granted;
    private static final List<Runnable> listeners = new ArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();

    /** Our side of the conversation: Stellar calls this to say "you're attached" / "permission answer". */
    private static final Binder application = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == APP_BIND || code == APP_PERMISSION_RESULT) {
                data.enforceInterface(APPLICATION);
                if (code == APP_PERMISSION_RESULT) data.readInt();   // request code
                Bundle b = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                if (b != null) {
                    if (code == APP_BIND) granted = b.getBoolean("shizuku:attach-reply-permission-granted", granted);
                    else granted = b.getBoolean("shizuku:request-permission-reply-allowed", false);
                }
                changed();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    // ------------------------------------------------------------------ state

    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(STELLAR_PKG, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    /** Stellar is running and has given us its binder. */
    static boolean connected() {
        IBinder s = service;
        return s != null && s.pingBinder();
    }

    /** Connected and realDeX is allowed in Stellar. */
    static boolean ready(Context c) {
        if (!connected()) return false;
        if (!granted) granted = checkSelfPermission();
        return granted;
    }

    /** Called (on the main thread) whenever the connection or permission changes. */
    static void listen(Runnable r) { synchronized (listeners) { listeners.add(r); } }
    static void unlisten(Runnable r) { synchronized (listeners) { listeners.remove(r); } }

    private static void changed() {
        main.post(() -> {
            List<Runnable> copy;
            synchronized (listeners) { copy = new ArrayList<>(listeners); }
            for (Runnable r : copy) r.run();
        });
    }

    static void onBinderReceived(Context c, IBinder b) {
        service = b;
        try {
            b.linkToDeath(() -> { service = null; granted = false; changed(); }, 0);
        } catch (RemoteException ignored) { }
        attach(c.getPackageName());
        granted = checkSelfPermission();
        changed();
    }

    // ------------------------------------------------------------------ calls

    private static void attach(String pkg) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE);
            d.writeStrongBinder(application);
            Bundle args = new Bundle();
            args.putInt("shizuku:attach-api-version", 13);
            args.putString("shizuku:attach-package-name", pkg);
            d.writeInt(1);
            args.writeToParcel(d, 0);
            service.transact(ATTACH_APPLICATION, d, r, 0);
            r.readException();
        } catch (Exception ignored) {
        } finally { d.recycle(); r.recycle(); }
    }

    private static boolean checkSelfPermission() {
        IBinder s = service;
        if (s == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE);
            s.transact(CHECK_SELF_PERMISSION, d, r, 0);
            r.readException();
            return r.readInt() != 0;
        } catch (Exception e) {
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /** Pops up Stellar's "Allow realDeX?" dialog. The answer arrives through listen(). */
    static boolean requestPermission() {
        IBinder s = service;
        if (s == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE);
            d.writeInt(1);
            s.transact(REQUEST_PERMISSION, d, r, 0);
            r.readException();
            return true;
        } catch (Exception e) {
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /** Runs a shell command as the shell user and returns what it printed. Blocks: never on the main thread. */
    static String run(String command) {
        IBinder s = service;
        if (s == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        IBinder proc;
        try {
            d.writeInterfaceToken(SERVICE);
            d.writeStringArray(new String[]{"sh", "-c", command + " 2>&1"});
            d.writeStringArray(null);
            d.writeString(null);
            s.transact(NEW_PROCESS, d, r, 0);
            r.readException();
            proc = r.readStrongBinder();
        } catch (Exception e) {
            return null;
        } finally { d.recycle(); r.recycle(); }
        if (proc == null) return null;

        String out = "";
        Parcel d2 = Parcel.obtain(), r2 = Parcel.obtain();
        try {
            d2.writeInterfaceToken(PROCESS);
            proc.transact(P_INPUT, d2, r2, 0);
            r2.readException();
            if (r2.readInt() != 0) {
                ParcelFileDescriptor pfd = ParcelFileDescriptor.CREATOR.createFromParcel(r2);
                try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    out = bo.toString("UTF-8");
                }
            }
        } catch (Exception ignored) {
        } finally { d2.recycle(); r2.recycle(); }

        Parcel d3 = Parcel.obtain(), r3 = Parcel.obtain();
        try {
            d3.writeInterfaceToken(PROCESS);
            proc.transact(P_WAIT_FOR, d3, r3, 0);
            r3.readException();
        } catch (Exception ignored) {
        } finally { d3.recycle(); r3.recycle(); }
        return out;
    }

    static void runAsync(final String command) {
        worker.execute(() -> run(command));
    }

    // ------------------------------------------------------------------ desktop jobs

    /**
     * Gets the TV ready: apps can't lock themselves to portrait there, and the mouse and keyboard
     * move to the TV. Safe to call again whenever the desktop opens.
     */
    static void setUpDisplay(final Context c, final int displayId) {
        if (!ready(c)) return;
        final String apk = c.getApplicationInfo().sourceDir;
        Remote.ensure(c);
        worker.execute(() -> {
            run("wm set-ignore-orientation-request -d " + displayId + " true");
            run("CLASSPATH=" + apk + " app_process / com.realdex.desktop.MouseToTv tv");
        });
    }

    /** Undo the TV tweaks on every external display (realDeX switched off). */
    static void resetDisplays(final Context c) {
        if (!ready(c)) return;
        android.hardware.display.DisplayManager dm = c.getSystemService(android.hardware.display.DisplayManager.class);
        for (final android.view.Display d : dm.getDisplays()) {
            if (d.getDisplayId() == android.view.Display.DEFAULT_DISPLAY) continue;
            worker.execute(() -> run("wm set-ignore-orientation-request -d " + d.getDisplayId() + " false"));
        }
    }

    /** Puts the mouse and keyboard back on the phone (when the desktop closes). */
    static void inputBackToPhone(final Context c) {
        if (!ready(c)) return;
        final String apk = c.getApplicationInfo().sourceDir;
        worker.execute(() -> run("CLASSPATH=" + apk + " app_process / com.realdex.desktop.MouseToTv phone"));
    }

    static final class Task {
        int id;
        Rect bounds;
    }

    private static final Pattern ROOT = Pattern.compile("RootTask id=(\\d+) bounds=\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\] displayId=(\\d+)");

    /** The top task of this app on that display, from "am stack list". */
    static Task findTask(String pkg, int displayId) {
        String list = run("am stack list");
        if (list == null) return null;
        Task cur = null;
        for (String line : list.split("\n")) {
            Matcher m = ROOT.matcher(line);
            if (m.find()) {
                cur = null;
                if (Integer.parseInt(m.group(6)) == displayId) {
                    cur = new Task();
                    cur.id = Integer.parseInt(m.group(1));
                    cur.bounds = new Rect(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
                            Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)));
                }
            } else if (cur != null && line.contains("taskId=") && line.contains(": " + pkg + "/")) {
                return cur;
            }
        }
        return null;
    }

    private static final Pattern TASK_PKG = Pattern.compile("taskId=\\d+: ([\\w.]+)/");

    /** Apps with a window (open or minimized) on that display, top first. Blocks: call off the main thread. */
    static List<String> listApps(int displayId) {
        List<String> out = new ArrayList<>();
        String list = run("am stack list");
        if (list == null) return null;
        boolean onDisplay = false;
        for (String line : list.split("\n")) {
            Matcher m = ROOT.matcher(line);
            if (m.find()) { onDisplay = Integer.parseInt(m.group(6)) == displayId; continue; }
            if (!onDisplay) continue;
            Matcher t = TASK_PKG.matcher(line);
            if (t.find() && !out.contains(t.group(1))) out.add(t.group(1));
        }
        return out;
    }

    static void listAppsAsync(final int displayId, final java.util.function.Consumer<List<String>> done) {
        worker.execute(() -> {
            final List<String> apps = listApps(displayId);
            main.post(() -> done.accept(apps));
        });
    }

    /** Does the app still have a task on that display (minimized) or is it gone (closed)? */
    static void hasTaskAsync(final String pkg, final int displayId, final java.util.function.Consumer<Boolean> done) {
        worker.execute(() -> {
            final boolean has = findTask(pkg, displayId) != null;
            main.post(() -> done.accept(has));
        });
    }

    /** Closes the app's window on the TV. */
    static void closeTask(final String pkg, final int displayId) {
        worker.execute(() -> {
            Task t = findTask(pkg, displayId);
            if (t != null) run("am stack remove " + t.id);
        });
    }

    /** After restoring a maximized app, give it a proper desktop-sized window. */
    static void resizeLater(final String pkg, final int displayId, final Rect r) {
        if (!connected() || !granted) return;
        main.postDelayed(() -> worker.execute(() -> {
            Task t = findTask(pkg, displayId);
            if (t != null) run("am task resize " + t.id + " " + r.left + " " + r.top + " " + r.right + " " + r.bottom);
        }), 700);
    }

    /** Apps opened before keep their old window; if it's tall and narrow like a phone, widen it. */
    static void resizeIfPhoneShaped(final String pkg, final int displayId, final Rect r) {
        if (!connected() || !granted) return;
        main.postDelayed(() -> worker.execute(() -> {
            Task t = findTask(pkg, displayId);
            if (t != null && t.bounds.height() > t.bounds.width() && t.bounds.width() < r.width()) {
                run("am task resize " + t.id + " " + r.left + " " + r.top + " " + r.right + " " + r.bottom);
            }
        }), 700);
    }
}
