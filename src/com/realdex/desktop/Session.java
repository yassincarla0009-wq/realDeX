package com.realdex.desktop;

import android.content.Context;

/**
 * Remembers whether you asked for the desktop on the TV, so the always-on service can keep the taskbar up and
 * bring the desktop back if ColorOS kills it. Cleared when casting stops.
 */
final class Session {

    private static final String PREFS = "realdex", KEY = "desktop_on";

    static void start(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply();
        CornerService.poke();
    }

    static void stop(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, false).apply();
    }

    /** "Stop desktop": close it, put the mouse/keyboard back on the phone; the TV goes back to mirroring. */
    static void stopDesktop(Context c) {
        stop(c);
        DesktopActivity.finishIfAlive();
        Shell.inputBackToPhone(c);
        Remote.stop(c);
        CornerService.poke();
    }

    private static final String KEY_OFF = "realdex_off";

    /** realDeX switched off from the app (someone isn't using it for a while). */
    static boolean off(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OFF, false);
    }

    /** Turn realDeX off (closes the desktop, removes everything from the TV) or back on. */
    static void setOff(Context c, boolean off) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OFF, off).commit();
        if (off) {
            stopDesktop(c);
            Shell.resetDisplays(c);
            Remote.stop(c);
        }
        CornerService.poke();
    }

    static boolean on(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false);
    }
}
