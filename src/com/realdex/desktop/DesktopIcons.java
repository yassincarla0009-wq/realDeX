package com.realdex.desktop;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * App icons on the desktop, top-left, like a PC. Click to open; right-click (or long-press) to remove.
 * Add more from the Start menu by right-clicking (or long-pressing) an app.
 */
final class DesktopIcons {

    static final String PREFS = "realdex_desktop", KEY = "icons";
    private static final String[] DEFAULTS = {
            "com.coloros.filemanager", "com.google.android.documentsui", "com.android.chrome",
            "com.google.android.youtube", "com.android.vending", "com.coloros.gallery3d",
            "com.google.android.apps.photos", "com.android.settings"};

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The packages on the desktop, in order. First run: a few useful ones that are installed. */
    static List<String> list(Context c) {
        String v = prefs(c).getString(KEY, null);
        if (v != null) return v.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(v.split(",")));
        List<String> out = new ArrayList<>();
        for (String p : DEFAULTS) {
            if (c.getPackageManager().getLaunchIntentForPackage(p) != null && out.size() < 6) out.add(p);
        }
        return out;
    }

    private static void save(Context c, List<String> pkgs) {
        prefs(c).edit().putString(KEY, TextUtils.join(",", pkgs)).apply();
    }

    static final String KEY_HIDDEN = "hidden";
    static final int PER_COLUMN = 5;

    static boolean hidden(Context c) { return prefs(c).getBoolean(KEY_HIDDEN, false); }

    static void setHidden(Context c, boolean hide) { prefs(c).edit().putBoolean(KEY_HIDDEN, hide).apply(); }

    /** Put an app on the desktop at this position (-1 = at the end); moves it if it's already there. */
    static void addAt(Context c, String pkg, int index) {
        List<String> l = list(c);
        int old = l.indexOf(pkg);
        l.remove(pkg);
        if (old >= 0 && old < index) index--;
        if (index < 0 || index > l.size()) index = l.size();
        l.add(index, pkg);
        prefs(c).edit().putString(KEY, TextUtils.join(",", l)).putBoolean(KEY_HIDDEN, false).apply();
    }

    /** Add or remove an app; returns true if it's now on the desktop. */
    static boolean toggle(Context c, String pkg) {
        List<String> l = list(c);
        boolean add = !l.remove(pkg);
        if (add) l.add(pkg);
        save(c, l);
        return add;
    }

    // ------------------------------------------------------------------ view

    /** Builds the icon column for the desktop (rebuilt whenever the list changes). */
    static View build(final Desk desk, List<Desk.App> apps) {
        final Context c = desk.ctx;
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        List<String> pkgs = list(c);
        int perColumn = PER_COLUMN;
        LinearLayout column = null;
        int n = 0;
        for (String pkg : pkgs) {
            Desk.App app = null;
            for (Desk.App a : apps) if (a.component.getPackageName().equals(pkg)) { app = a; break; }
            if (app == null) continue;
            if (n % perColumn == 0) {
                column = new LinearLayout(c);
                column.setOrientation(LinearLayout.VERTICAL);
                grid.addView(column);
            }
            column.addView(icon(desk, app));
            n++;
        }
        return grid;
    }

    private static View icon(final Desk desk, final Desk.App app) {
        final Context c = desk.ctx;
        final LinearLayout cell = new LinearLayout(c);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(desk.dp(6), desk.dp(10), desk.dp(6), desk.dp(8));
        cell.setBackground(desk.clickable(0x00000000, desk.dp(16)));
        final ImageView iv = new ImageView(c);
        iv.setImageDrawable(app.icon);
        iv.setElevation(desk.dp(4));
        cell.addView(iv, new LinearLayout.LayoutParams(desk.dp(54), desk.dp(54)));
        TextView label = desk.text(app.label, 12, Desk.TEXT);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setShadowLayer(desk.dp(3), 0, desk.dp(1), Color.argb(170, 0, 0, 0));
        label.setPadding(0, desk.dp(6), 0, 0);
        cell.addView(label, new LinearLayout.LayoutParams(desk.dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));
        cell.setLayoutParams(new LinearLayout.LayoutParams(desk.dp(96), ViewGroup.LayoutParams.WRAP_CONTENT));

        // hover: a soft glass highlight behind the icon
        cell.setOnHoverListener((v, ev) -> {
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_HOVER_ENTER) {
                v.setBackground(desk.clickable((Desk.TEXT & 0x00FFFFFF) | 0x1A000000, desk.dp(16)));
                iv.animate().scaleX(1.08f).scaleY(1.08f).setDuration(150).setInterpolator(Desk.EASE_OUT).start();
            } else if (a == android.view.MotionEvent.ACTION_HOVER_EXIT) {
                v.setBackground(desk.clickable(0x00000000, desk.dp(16)));
                iv.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(Desk.EASE_OUT).start();
            }
            return false;
        });
        cell.setOnClickListener(v -> { Desk.bounce(iv); desk.launch(app, iv); });
        View.OnLongClickListener menu = v -> { removeMenu(desk, cell, app); return true; };
        cell.setOnLongClickListener(menu);
        cell.setOnContextClickListener(v -> { removeMenu(desk, cell, app); return true; });
        return cell;
    }

    private static void removeMenu(final Desk desk, View anchor, final Desk.App app) {
        final Context c = desk.ctx;
        TextView item = desk.text("Remove from desktop", 14, Desk.TEXT);
        item.setPadding(desk.dp(16), desk.dp(11), desk.dp(16), desk.dp(11));
        item.setBackground(desk.glass(desk.dp(16)));
        final PopupWindow pw = new PopupWindow(item, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        pw.setElevation(desk.dp(10));
        pw.setAnimationStyle(0);
        item.setOnClickListener(v -> {
            pw.dismiss();
            anchor.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(180).withEndAction(() ->
                    DesktopIcons.toggle(c, app.component.getPackageName())).start();
        });
        pw.showAsDropDown(anchor, desk.dp(20), -desk.dp(30));
        item.setAlpha(0f);
        item.animate().alpha(1f).setDuration(150).start();
    }
}
