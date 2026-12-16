package com.realdex.desktop;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;

import java.net.Inet4Address;
import java.security.SecureRandom;

/** "Laptop control" settings: on/off, the pairing code, and starting/stopping {@link RemoteServer} via Stellar. */
final class Remote {

    static final int PORT = 7878;
    private static final String PREFS = "realdex_remote", KEY_ON = "on", KEY_CODE = "code";
    private static final String CLASS = "com.realdex.desktop.RemoteServer";
    /** For pkill/pgrep: "[R]" matches the server but not the shell running this very command. */
    private static final String MATCH = "'com.realdex.desktop.[R]emoteServer'";

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).getBoolean(KEY_ON, false); }

    /** 6-digit pairing code the laptop must send first. Made once, renewable from Settings. */
    static String code(Context c) {
        String code = prefs(c).getString(KEY_CODE, null);
        if (code == null) code = newCode(c);
        return code;
    }

    static String newCode(Context c) {
        String code = String.format(java.util.Locale.US, "%06d", new SecureRandom().nextInt(1_000_000));
        prefs(c).edit().putString(KEY_CODE, code).apply();
        if (enabled(c)) restart(c);
        return code;
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ON, on).apply();
        if (on) restart(c); else stop(c);
    }

    private static String startCommand(Context c) {
        // setsid: fully detached, so it keeps running after this shell (and Stellar's process) exits
        return "CLASSPATH=" + c.getApplicationInfo().sourceDir + " setsid app_process / " + CLASS + " "
                + PORT + " " + code(c) + " </dev/null >" + LOG + " 2>&1 &";
    }

    /** The server's output, for when something goes wrong. */
    static final String LOG = "/data/local/tmp/realdex-remote.log";

    /** Second way to start it, in a subshell, in case the first one gets cleaned up with Stellar's shell. */
    private static String startCommandAlt(Context c) {
        return "(CLASSPATH=" + c.getApplicationInfo().sourceDir + " setsid nohup app_process / " + CLASS + " "
                + PORT + " " + code(c) + " </dev/null >>" + LOG + " 2>&1 &) ; sleep 1";
    }

    /** (Re)start the server, e.g. after a new code. */
    static void restart(Context c) {
        if (!Shell.ready(c)) return;
        // separate commands: a command line that mentions the server would match pkill/pgrep itself
        Shell.runAsync("pkill -f " + MATCH + "; sleep 0.3");
        Shell.runAsync(startCommand(c));
        verifyLater(c);
    }

    /** Make sure it's running (called whenever the desktop opens). */
    static void ensure(Context c) {
        if (!enabled(c) || !Shell.ready(c)) return;
        final String start = startCommand(c);
        new Thread(() -> {
            String running = Shell.run("pgrep -f " + MATCH);
            if (running == null || running.trim().isEmpty()) Shell.run(start);
        }).start();
        verifyLater(c);
    }

    /** 1.5 s later: is it really running? If not, try the other way once. */
    private static void verifyLater(final Context c) {
        final String alt = startCommandAlt(c);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> new Thread(() -> {
            String running = Shell.run("pgrep -f " + MATCH);
            if (running == null || running.trim().isEmpty()) Shell.run(alt);
        }).start(), 1500);
    }

    static void stop(Context c) {
        if (!Shell.ready(c)) return;
        Shell.runAsync("pkill -f " + MATCH);
    }

    /** The phone's Wi-Fi address, to type into realDeX Remote on the laptop. */
    static String address(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
            if (lp != null) for (LinkAddress a : lp.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
            }
        } catch (Exception ignored) { }
        return "unknown (connect to Wi-Fi)";
    }
}
