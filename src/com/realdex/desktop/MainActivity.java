package com.realdex.desktop;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The phone side. Walks you through setup in order:
 *   1. permissions (taskbar over apps, rounded windows, floating windows)
 *   2. cast to the TV
 *   3. open the desktop on the TV
 */
public class MainActivity extends Activity implements DisplayManager.DisplayListener {

    private DisplayManager dm;
    private Desk ui;

    private Button overlayBtn, cornersBtn, stellarBtn, castBtn, openBtn;
    private android.widget.Switch powerSwitch;
    private TextView powerInfo;
    private TextView freeformInfo, stellarInfo, castInfo, openInfo;
    private final Runnable shellChanged = this::refresh;

    private int tab;   // 0 = Setup, 1 = Settings
    private TextView[] tabButtons;
    private View setupPage;
    private LookPage lookPage;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        dm = getSystemService(DisplayManager.class);
        tab = saved != null ? saved.getInt("tab", 0) : 0;
        buildUi();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    /** Builds the whole screen in the current colors (called again when the look changes). */
    private void buildUi() {
        ui = new Desk(this, Display.DEFAULT_DISPLAY);
        getWindow().setStatusBarColor(Theme.wallpaper[0]);
        getWindow().setNavigationBarColor(Theme.wallpaper[0]);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Theme.wallpaper[0]);
        page.setPadding(ui.dp(24), ui.dp(48), ui.dp(24), 0);

        page.addView(ui.text("realDeX", 34, Desk.TEXT));
        TextView sub = ui.text("A desktop for your TV, from your phone", 15, Desk.TEXT_DIM);
        sub.setPadding(0, ui.dp(4), 0, ui.dp(14));
        page.addView(sub);

        // tabs
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        tabs.setBackground(Desk.round(Desk.SURFACE_HIGH, ui.dp(26)));
        String[] names = {"Setup", "Settings"};
        tabButtons = new TextView[2];
        for (int i = 0; i < 2; i++) {
            final int t = i;
            TextView b = ui.text(names[i], 15, Desk.TEXT);
            b.setGravity(Gravity.CENTER);
            b.setOnClickListener(v -> { Desk.bounce(v); showTab(t, true); });
            tabButtons[i] = b;
            tabs.addView(b, new LinearLayout.LayoutParams(0, ui.dp(44), 1f));
        }
        page.addView(tabs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setupPage = buildSetup();
        lookPage = new LookPage(this, ui, this::lookChanged);

        FrameLayout pages = new FrameLayout(this);
        pages.addView(setupPage);
        pages.addView(lookPage.view);
        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, ui.dp(4), 0, ui.dp(32));
        scroll.addView(pages);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(page);
        showTab(tab, false);
        refresh();
    }

    private void showTab(int t, boolean animate) {
        tab = t;
        for (int i = 0; i < 2; i++) {
            boolean sel = i == t;
            tabButtons[i].setTextColor(sel ? Desk.ON_PRIMARY : Desk.TEXT);
            tabButtons[i].setBackground(sel ? Desk.round(Desk.PRIMARY, ui.dp(22)) : null);
        }
        View show = t == 0 ? setupPage : lookPage.view;
        View hide = t == 0 ? lookPage.view : setupPage;
        hide.setVisibility(View.GONE);
        show.setVisibility(View.VISIBLE);
        if (animate) {
            show.setAlpha(0f);
            show.setTranslationX(ui.dp(t == 0 ? -24 : 24));
            show.animate().alpha(1f).translationX(0).setDuration(240).setInterpolator(Desk.EASE_OUT).start();
            scroll.scrollTo(0, 0);
        }
    }

    /** Settings changed: redraw this screen in the new colors (the TV follows through the service). */
    private void lookChanged() {
        buildUi();
    }

    private View buildSetup() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        // ---- on / off
        LinearLayout power = new LinearLayout(this);
        power.setOrientation(LinearLayout.VERTICAL);
        power.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(14));
        power.setBackground(Desk.round(Desk.SURFACE_HIGH, ui.dp(24)));
        LinearLayout.LayoutParams pwl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pwl.topMargin = ui.dp(14);
        powerSwitch = new android.widget.Switch(this);
        powerSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        powerSwitch.setTextColor(Desk.TEXT);
        powerSwitch.setChecked(!Session.off(this));
        powerSwitch.setOnCheckedChangeListener((b, on) -> {
            Session.setOff(this, !on);
            refresh();
        });
        power.addView(powerSwitch, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(52)));
        powerInfo = info("");
        power.addView(powerInfo);
        col.addView(power, pwl);

        // ---- step 1: permissions
        col.addView(header("1  ·  Permissions"));

        overlayBtn = button();
        overlayBtn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));
        col.addView(card(overlayBtn, info("Keeps the taskbar and Start menu on top of apps on the TV. Needed.")));

        cornersBtn = button();
        cornersBtn.setOnClickListener(v -> openAccessibility());
        col.addView(card(cornersBtn, info("Gives floating windows curved corners. realDeX only reads where windows are "
                + "on the TV, never what's in them. Optional. On the next screen turn on \"realDeX rounded windows\".")));

        stellarBtn = button();
        stellarBtn.setOnClickListener(v -> stellarAction());
        stellarInfo = info("");
        col.addView(card(stellarBtn, stellarInfo));

        freeformInfo = info("");
        col.addView(card(null, freeformInfo));

        // ---- step 2: cast
        col.addView(header("2  ·  Cast to your TV"));
        castBtn = button();
        castBtn.setOnClickListener(v -> openCast());
        castInfo = info("");
        col.addView(card(castBtn, castInfo));

        // ---- step 3: desktop
        col.addView(header("3  ·  Start the desktop"));
        openBtn = button();
        openBtn.setOnClickListener(v -> openOnTv());
        openInfo = info("Then connect a mouse and keyboard to the phone.");
        col.addView(card(openBtn, openInfo));
        return col;
    }

    // ------------------------------------------------------------------ UI bits

    private TextView header(String s) {
        TextView t = ui.text(s, 13, Desk.PRIMARY);
        t.setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(8));
        return t;
    }

    private TextView info(String s) {
        TextView t = ui.text(s, 13, Desk.TEXT_DIM);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    private Button button() {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private LinearLayout card(Button b, TextView info) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        c.setBackground(Desk.round(Desk.SURFACE_HIGH, ui.dp(20)));
        if (b != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(50));
            lp.bottomMargin = ui.dp(10);
            c.addView(b, lp);
        }
        c.addView(info);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ui.dp(10);
        c.setLayoutParams(lp);
        return c;
    }

    /** Filled button for the next thing to do, quiet one when done or not possible yet. */
    private void style(Button b, String label, boolean done, boolean enabled) {
        b.setText(done ? "✓  " + label : label);
        b.setEnabled(enabled && !done);
        boolean primary = enabled && !done;
        b.setTextColor(primary ? Desk.ON_PRIMARY : (done ? 0xFF9BE39B : Desk.TEXT_DIM));
        b.setBackground(ui.clickable(primary ? Desk.PRIMARY : ((Desk.SURFACE_HIGH & 0x00FFFFFF) | 0xFF000000) + 0x00101010, ui.dp(25)));
    }

    // ------------------------------------------------------------------ state

    private boolean overlayOk() {
        return Settings.canDrawOverlays(this);
    }

    private boolean cornersOk() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(this, CornerService.class);
        for (String s : on.split(":")) {
            if (s.equalsIgnoreCase(me.flattenToString()) || s.equalsIgnoreCase(me.flattenToShortString())) return true;
        }
        return false;
    }

    private boolean freeformOk() {
        return Settings.Global.getInt(getContentResolver(), "enable_freeform_support", 0) != 0
                || Settings.Global.getInt(getContentResolver(), "force_resizable_activities", 0) != 0;
    }

    private Display findTv() {
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION))
            if (d.getDisplayId() != Display.DEFAULT_DISPLAY) return d;
        return null;
    }

    private void refresh() {
        boolean overlay = overlayOk(), corners = cornersOk(), freeform = freeformOk();
        Display tv = findTv();

        style(overlayBtn, overlay ? "Taskbar can show over apps" : "Allow taskbar over apps", overlay, true);
        style(cornersBtn, corners ? "Rounded windows on" : "Turn on rounded windows", corners, overlay);

        if (!Shell.installed(this)) {
            style(stellarBtn, "Get Stellar", false, false);
            stellarInfo.setText("Stellar gives realDeX the same powers as the laptop: it moves your mouse and keyboard to "
                    + "the TV, closes maximized windows and makes phone-shaped windows wide. Install Stellar first.");
        } else if (!Shell.connected()) {
            style(stellarBtn, "Start Stellar", false, true);
            stellarInfo.setText("Open Stellar and start it (Wireless debugging works without a PC). Then close and reopen "
                    + "realDeX so Stellar can find it. Optional, but without it the mouse stays on the phone.");
        } else if (!Shell.ready(this)) {
            style(stellarBtn, "Allow realDeX in Stellar", false, true);
            stellarInfo.setText("Stellar is running. Tap to allow realDeX: it moves your mouse and keyboard to the TV, "
                    + "closes maximized windows and makes phone-shaped windows wide.");
        } else {
            style(stellarBtn, "Stellar connected", true, true);
            stellarInfo.setText("Mouse and keyboard will move to the TV when the desktop opens, and back when you stop casting.");
        }

        freeformInfo.setText(freeform
                ? "✓  Floating windows are turned on for this phone."
                : "✗  Floating windows are off. In Developer options turn on \"Enable freeform windows\" and "
                + "\"Force activities to be resizable\", then restart the phone. Until then apps open full screen.");
        freeformInfo.setTextColor(freeform ? 0xFF9BE39B : 0xFFFFB4AB);

        boolean ready = overlay;   // rounded windows and floating windows are nice to have, not required
        if (tv == null) {
            style(castBtn, "Cast to TV", false, ready);
            castInfo.setText(ready ? "Pick your TV in the cast list, then come back here."
                    : "Allow the taskbar first.");
        } else {
            android.graphics.Point size = new android.graphics.Point();
            tv.getRealSize(size);
            style(castBtn, "Casting to " + tv.getName(), true, true);
            castInfo.setText(size.x + " × " + size.y);
        }

        boolean off = Session.off(this);
        powerSwitch.setText(off ? "realDeX is off" : "realDeX is on");
        powerInfo.setText(off
                ? "Nothing from realDeX runs on the TV: casting just mirrors your phone. Switch it on to use the desktop again."
                : "Not using the TV desktop for a while? Switch realDeX off: the desktop closes, the TV mirrors your phone "
                + "again and the mouse and keyboard come back to the phone.");
        style(openBtn, off ? "Turn realDeX on first" : "Open desktop on TV", false, ready && tv != null && !off);
    }

    // ------------------------------------------------------------------ actions

    private void openAccessibility() {
        // Straight to realDeX's own switch where the phone supports it, otherwise the accessibility list.
        Intent i = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, new ComponentName(this, CornerService.class).flattenToString());
        try {
            startActivity(i);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
    }

    private void stellarAction() {
        if (!Shell.connected()) {
            Intent i = getPackageManager().getLaunchIntentForPackage(Shell.STELLAR_PKG);
            if (i != null) startActivity(i);
        } else {
            Shell.requestPermission();
        }
    }

    private void openCast() {
        try {
            startActivity(new Intent(Settings.ACTION_CAST_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        }
    }

    private void openOnTv() {
        if (Session.off(this)) { refresh(); return; }
        Display tv = findTv();
        if (tv == null || !overlayOk()) { refresh(); return; }
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLaunchDisplayId(tv.getDisplayId());
        Intent i = new Intent(this, DesktopActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i, o.toBundle());
            openInfo.setText("Desktop is open on " + tv.getName() + ". Connect a mouse and keyboard to the phone.");
        } catch (SecurityException e) {
            openInfo.setText("Android blocked opening the desktop on the TV:\n" + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /** Accessibility can be switched off behind our back (ColorOS does it after app updates): keep the screen honest. */
    private final android.database.ContentObserver a11yObserver =
            new android.database.ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override public void onChange(boolean selfChange) { refresh(); }
            };

    @Override
    protected void onResume() {
        super.onResume();
        dm.registerDisplayListener(this, new Handler(Looper.getMainLooper()));
        Shell.listen(shellChanged);
        getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, a11yObserver);
        refresh();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) refresh();
    }

    @Override
    protected void onPause() {
        dm.unregisterDisplayListener(this);
        Shell.unlisten(shellChanged);
        getContentResolver().unregisterContentObserver(a11yObserver);
        super.onPause();
    }

    @Override public void onDisplayAdded(int id) { refresh(); }
    @Override public void onDisplayRemoved(int id) { refresh(); }
    @Override public void onDisplayChanged(int id) { refresh(); }
}
