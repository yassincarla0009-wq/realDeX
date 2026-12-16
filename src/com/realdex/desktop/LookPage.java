package com.realdex.desktop;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

/**
 * The Settings tab: match the phone's Material You colors, and choose how app icons look.
 * A small preview of the TV desktop shows the result right away; the TV itself updates live too.
 */
final class LookPage {

    private final Context ctx;
    private final Desk ui;
    private final Runnable onChanged;
    final LinearLayout view;

    private FrameLayout preview;
    private LinearLayout swatches;
    private final TextView[] iconOptions = new TextView[3];

    LookPage(Context ctx, Desk ui, Runnable onChanged) {
        this.ctx = ctx;
        this.ui = ui;
        this.onChanged = onChanged;
        view = new LinearLayout(ctx);
        view.setOrientation(LinearLayout.VERTICAL);
        build();
    }

    private SharedPreferences prefs() { return Theme.prefs(ctx); }

    private void build() {
        view.removeAllViews();

        // ---- live preview of the TV desktop
        view.addView(header("Preview"));
        preview = new FrameLayout(ctx);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(190));
        pl.bottomMargin = ui.dp(10);
        view.addView(preview, pl);
        swatches = new LinearLayout(ctx);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        swatches.setGravity(Gravity.CENTER);
        view.addView(swatches);

        // ---- colors
        view.addView(header("Colors"));
        LinearLayout colors = card();
        Switch match = new Switch(ctx);
        match.setText("Match my phone (Material You)");
        match.setTextColor(Desk.TEXT);
        match.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        match.setChecked(Theme.matchPhone(ctx));
        match.setOnCheckedChangeListener((b, on) -> {
            prefs().edit().putBoolean(Theme.KEY_MATCH, on).apply();
            changed();
        });
        colors.addView(match, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(48)));
        colors.addView(info("Uses the colors your realme picks from your wallpaper, for the TV wallpaper, taskbar, "
                + "Start menu and this app. Change your wallpaper and the desktop follows. Off: realDeX purple."));
        view.addView(colors);

        // ---- icons
        view.addView(header("App icons"));
        LinearLayout icons = card();
        String[] labels = {"Original", "Themed", "All apps"};
        String[] values = {"original", "themed", "themed_all"};
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final String v = values[i];
            TextView o = ui.text(labels[i], 14, Desk.TEXT);
            o.setGravity(Gravity.CENTER);
            o.setOnClickListener(x -> {
                Desk.bounce(x);
                prefs().edit().putString(Theme.KEY_ICONS, v).apply();
                changed();
            });
            iconOptions[i] = o;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1f);
            if (i > 0) lp.leftMargin = ui.dp(6);
            row.addView(o, lp);
        }
        icons.addView(row);
        TextView ii = info("Themed: apps that ship a one-color icon get your phone's colors, like your home screen. "
                + "All apps: the rest are recolored too (a bit rougher).");
        ii.setPadding(0, ui.dp(10), 0, 0);
        icons.addView(ii);
        view.addView(icons);

        // ---- laptop control
        view.addView(header("Laptop control"));
        LinearLayout lap = card();
        Switch remote = new Switch(ctx);
        remote.setText("Control realDeX from my laptop");
        remote.setTextColor(Desk.TEXT);
        remote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        remote.setChecked(Remote.enabled(ctx));
        lap.addView(remote, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(48)));
        final TextView addr = ui.text("", 22, Desk.TEXT);
        addr.setPadding(0, ui.dp(6), 0, ui.dp(2));
        lap.addView(addr);
        final TextView how = info("");
        lap.addView(how);
        TextView renew = ui.text("New code", 14, Desk.TEXT);
        renew.setGravity(Gravity.CENTER);
        renew.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        renew.setBackground(ui.clickable(0x22FFFFFF, ui.dp(20)));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = ui.dp(10);
        lap.addView(renew, rl);
        final Runnable showRemote = () -> {
            boolean on = Remote.enabled(ctx);
            boolean stellar = Shell.ready(ctx);
            addr.setVisibility(on ? View.VISIBLE : View.GONE);
            renew.setVisibility(on ? View.VISIBLE : View.GONE);
            addr.setText(Remote.address(ctx) + "    code " + Remote.code(ctx));
            how.setText(!stellar
                    ? "Needs Stellar (Setup tab). Lets your Windows laptop's keyboard and mouse control the TV desktop."
                    : on ? "On your laptop, open realDeX Remote, type this address and code, then press Win+0 to control "
                         + "the TV. Win+0 again gives the keyboard and mouse back to the laptop."
                         : "Use your Windows laptop's keyboard and mouse on the TV desktop with the realDeX Remote app.");
        };
        remote.setOnCheckedChangeListener((b, on) -> {
            if (on && !Shell.ready(ctx)) {
                android.widget.Toast.makeText(ctx, "Stellar isn't connected. Start Stellar, then reopen realDeX.",
                        android.widget.Toast.LENGTH_LONG).show();
            }
            Remote.setEnabled(ctx, on);
            showRemote.run();
        });
        renew.setOnClickListener(v -> { Desk.bounce(v); Remote.newCode(ctx); showRemote.run(); });
        showRemote.run();
        view.addView(lap);

        refreshPreview();
    }

    private void changed() {
        Desk.loadTheme(ctx);
        onChanged.run();   // the activity repaints itself; the TV updates through the preference listener
    }

    void refreshPreview() {
        Desk.loadTheme(ctx);
        int mode = Theme.iconMode(ctx);
        for (int i = 0; i < 3; i++) {
            boolean sel = i == mode;
            iconOptions[i].setTextColor(sel ? Desk.ON_PRIMARY : Desk.TEXT);
            iconOptions[i].setBackground(ui.clickable(sel ? Desk.PRIMARY : 0x22FFFFFF, ui.dp(22)));
        }

        preview.removeAllViews();
        GradientDrawable wall = Desk.wallpaper();
        wall.setCornerRadius(ui.dp(20));
        preview.setBackground(wall);
        preview.setClipToOutline(true);

        TextView clock = ui.text("12:00", 30, Desk.TEXT);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        cl.topMargin = ui.dp(22);
        preview.addView(clock, cl);

        // mini taskbar with a few real apps in the chosen icon style
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(6), ui.dp(4), ui.dp(10), ui.dp(4));
        bar.setBackground(Desk.round(Desk.SURFACE, ui.dp(20)));
        View start = new View(ctx);
        start.setBackground(Desk.round(Desk.PRIMARY, ui.dp(14)));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28));
        sp.rightMargin = ui.dp(6);
        bar.addView(start, sp);
        List<Desk.App> apps = ui.loadApps();
        List<Desk.App> pins = ui.pinned(apps);
        for (int i = 0; i < Math.min(5, pins.size()); i++) {
            ImageView iv = new ImageView(ctx);
            Drawable d = pins.get(i).icon;
            iv.setImageDrawable(d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30));
            lp.leftMargin = ui.dp(3);
            bar.addView(iv, lp);
        }
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        bl.bottomMargin = ui.dp(12);
        preview.addView(bar, bl);
        ui.riseIn(bar, 80);

        swatches.removeAllViews();
        int[] sw = {Desk.PRIMARY, Theme.wallpaper[2], Theme.wallpaper[3], Desk.SURFACE_HIGH, Theme.iconTile};
        for (int c : sw) {
            View v = new View(ctx);
            v.setBackground(Desk.round(c | 0xFF000000, ui.dp(12)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24));
            lp.setMargins(ui.dp(5), 0, ui.dp(5), 0);
            swatches.addView(v, lp);
        }
    }

    // ------------------------------------------------------------------ bits

    private TextView header(String s) {
        TextView t = ui.text(s, 13, Desk.PRIMARY);
        t.setPadding(ui.dp(4), ui.dp(20), 0, ui.dp(8));
        return t;
    }

    private TextView info(String s) {
        TextView t = ui.text(s, 13, Desk.TEXT_DIM);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(14));
        c.setBackground(Desk.round(Desk.SURFACE_HIGH, ui.dp(20)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ui.dp(10);
        c.setLayoutParams(lp);
        return c;
    }
}
