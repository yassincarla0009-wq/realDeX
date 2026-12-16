package com.realdex.desktop;

import android.app.ActivityOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The taskbar and Start menu as floating windows on the TV.
 *
 * Taskbar: Start · pinned apps · running apps · tray (Wi-Fi, battery, time and date). A dot under an icon
 * means the app is open; a wider bar marks the window in front. Clicking an open app brings it back.
 *
 * Normally the always-on rounded-windows service owns this (window type ACCESSIBILITY_OVERLAY), so the
 * taskbar survives ColorOS killing the desktop activity. Without that service, the desktop activity owns it.
 */
final class TaskbarHost {

    private final Context ctx;
    private final WindowManager wm;
    final Desk desk;
    private final int type;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<Desk.App> apps;
    private LinearLayout taskbar, runningBox;
    private View menu;
    private TextView time, date;
    private TrayIcon wifi, battery;
    private final Map<String, Slot> slots = new HashMap<>();
    private final List<String> pinnedPkgs = new ArrayList<>();
    private List<String> running = new ArrayList<>();
    private String active;
    private BroadcastReceiver batteryReceiver;
    private ControlCentre controlCentre;
    private LinearLayout tray;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateTray();
            handler.postDelayed(this, 15_000);
        }
    };

    /** windowContext must be a window context of this type on the TV display. */
    TaskbarHost(Context windowContext, int displayId, int type) {
        this.ctx = windowContext;
        this.wm = windowContext.getSystemService(WindowManager.class);
        this.desk = new Desk(windowContext, displayId);
        this.desk.overlayType = type;
        this.type = type;
    }

    boolean showing() { return taskbar != null; }

    // ------------------------------------------------------------------ taskbar

    /** An app icon on the taskbar with its "open" indicator underneath. */
    private final class Slot {
        final String pkg;
        final LinearLayout view;
        final ImageView icon;
        final View dot;

        Slot(Desk.App app, String pkg, Drawable d) {
            this.pkg = pkg;
            view = new LinearLayout(ctx);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setGravity(Gravity.CENTER_HORIZONTAL);
            icon = new ImageView(ctx);
            icon.setImageDrawable(d);
            icon.setPadding(desk.dp(5), desk.dp(5), desk.dp(5), desk.dp(3));
            icon.setBackground(desk.clickable(0x00000000, desk.dp(14)));
            CharSequence label = app != null ? app.label : pkg;
            icon.setContentDescription(label);
            icon.setTooltipText(label);
            Desk.hoverGrow(icon, 1.18f);
            icon.setOnClickListener(v -> {
                Desk.bounce(v);
                if (running.contains(pkg)) bringToFront(pkg);
                else if (app != null) desk.launch(app, v);
            });
            view.addView(icon, new LinearLayout.LayoutParams(desk.dp(46), desk.dp(44)));
            dot = new View(ctx);
            dot.setBackground(Desk.round(Desk.PRIMARY, desk.dp(2)));
            view.addView(dot, new LinearLayout.LayoutParams(desk.dp(5), desk.dp(4)));
            dot.setAlpha(0f);
        }

        void state(boolean open, boolean front) {
            float targetW = front ? desk.dp(16) : desk.dp(5);
            dot.animate().alpha(open ? 1f : 0f).scaleX(targetW / desk.dp(5)).setDuration(220).setInterpolator(Desk.EASE_OUT).start();
            dot.setBackground(Desk.round(front ? Desk.PRIMARY : (Desk.TEXT_DIM & 0x00FFFFFF) | 0xCC000000, desk.dp(2)));
        }
    }

    void show() {
        if (taskbar != null) return;
        apps = desk.loadApps();
        taskbar = new LinearLayout(ctx);
        taskbar.setOrientation(LinearLayout.HORIZONTAL);
        taskbar.setGravity(Gravity.CENTER_VERTICAL);
        taskbar.setPadding(desk.dp(8), desk.dp(5), desk.dp(14), desk.dp(5));
        taskbar.setBackground(desk.glass(desk.dp(30)));
        taskbar.setElevation(desk.dp(8));

        View start = desk.startButton(this::toggleMenu);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(desk.dp(44), desk.dp(44));
        sp.setMarginEnd(desk.dp(8));
        taskbar.addView(start, sp);

        slots.clear();
        pinnedPkgs.clear();
        for (Desk.App a : desk.pinned(apps)) {
            String pkg = a.component.getPackageName();
            Slot s = new Slot(a, pkg, a.icon);
            slots.put(pkg, s);
            pinnedPkgs.add(pkg);
            taskbar.addView(s.view);
        }
        runningBox = new LinearLayout(ctx);
        runningBox.setOrientation(LinearLayout.HORIZONTAL);
        runningBox.setGravity(Gravity.CENTER_VERTICAL);
        taskbar.addView(runningBox);

        taskbar.addView(separator());
        // the tray (Wi-Fi, battery, clock) is one button that opens the Control Centre
        tray = new LinearLayout(ctx);
        tray.setOrientation(LinearLayout.HORIZONTAL);
        tray.setGravity(Gravity.CENTER_VERTICAL);
        tray.setPadding(desk.dp(10), desk.dp(4), desk.dp(10), desk.dp(4));
        tray.setBackground(desk.clickable(0x00000000, desk.dp(20)));
        tray.setTooltipText("Control Centre");
        tray.setOnClickListener(v -> {
            Desk.bounce(v);
            closeMenu(true);
            if (controlCentre == null) controlCentre = new ControlCentre(ctx, desk, type);
            int[] loc = new int[2];
            taskbar.getLocationOnScreen(loc);
            controlCentre.toggle(loc[0] + taskbar.getWidth());
        });
        Desk.hoverGrow(tray, 1.04f);
        taskbar.addView(tray);
        wifi = new TrayIcon(false);
        battery = new TrayIcon(true);
        tray.addView(wifi, new LinearLayout.LayoutParams(desk.dp(22), desk.dp(22)));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(desk.dp(26), desk.dp(22));
        bl.leftMargin = desk.dp(8);
        tray.addView(battery, bl);
        LinearLayout clock = new LinearLayout(ctx);
        clock.setOrientation(LinearLayout.VERTICAL);
        clock.setGravity(Gravity.END);
        clock.setPadding(desk.dp(12), 0, 0, 0);
        time = desk.text("", 14, Desk.TEXT);
        date = desk.text("", 11, Desk.TEXT_DIM);
        time.setSingleLine(true);
        date.setSingleLine(true);
        clock.addView(time);
        clock.addView(date);
        tray.addView(clock);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = desk.dp(12);
        lp.setTitle("realDeX taskbar");
        lp.windowAnimations = 0;
        try { wm.addView(taskbar, lp); } catch (Exception e) { taskbar = null; return; }
        desk.riseIn(taskbar, 250);
        fitTaskbar();

        batteryReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { updateTray(); }
        };
        ctx.getApplicationContext().registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        handler.post(tick);
        setRunning(running, active);
    }

    private View separator() {
        View sep = new View(ctx);
        sep.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(desk.dp(1), desk.dp(26));
        lp.setMargins(desk.dp(10), 0, desk.dp(12), 0);
        sep.setLayoutParams(lp);
        return sep;
    }

    /** Which apps are open on the TV (top first) and which one is in front. */
    void setRunning(List<String> pkgs, String front) {
        running = pkgs != null ? new ArrayList<>(pkgs) : new ArrayList<>();
        active = front;
        if (taskbar == null) return;

        // open apps that aren't pinned get their own slot after the pinned ones
        List<String> wanted = new ArrayList<>();
        for (String p : running) if (!pinnedPkgs.contains(p) && !wanted.contains(p) && wanted.size() < 6) wanted.add(p);
        for (int i = runningBox.getChildCount() - 1; i >= 0; i--) {
            View v = runningBox.getChildAt(i);
            String pkg = (String) v.getTag();
            if (!wanted.contains(pkg)) {
                slots.remove(pkg);
                v.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(160)
                        .withEndAction(() -> runningBox.removeView(v)).start();
            }
        }
        if (runningBox.getChildCount() == 0 && !wanted.isEmpty()) runningBox.addView(separator());
        for (String pkg : wanted) {
            if (slots.containsKey(pkg)) continue;
            Desk.App app = find(pkg);
            Drawable d = app != null ? app.icon : iconFor(pkg);
            Slot s = new Slot(app, pkg, d);
            s.view.setTag(pkg);
            slots.put(pkg, s);
            runningBox.addView(s.view);
            s.view.setAlpha(0f);
            s.view.setScaleX(0.5f);
            s.view.setScaleY(0.5f);
            s.view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(Desk.EASE_OUT).start();
        }
        if (wanted.isEmpty() && runningBox.getChildCount() > 0 && runningBox.getChildAt(0).getTag() == null) {
            runningBox.removeViewAt(0);
        }
        for (Slot s : slots.values()) s.state(running.contains(s.pkg), s.pkg.equals(active));
        fitTaskbar();
    }

    /**
     * Give the taskbar window exactly the width its contents need. (Left to "wrap content", Android sizes small
     * floating windows like dialogs and squashes the clock once open apps are added.)
     */
    private void fitTaskbar() {
        if (taskbar == null) return;
        taskbar.post(() -> {
            if (taskbar == null || !taskbar.isAttachedToWindow()) return;
            int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            taskbar.measure(unspecified, unspecified);
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) taskbar.getLayoutParams();
            int w = taskbar.getMeasuredWidth();
            if (lp.width == w) return;
            lp.width = w;
            try { wm.updateViewLayout(taskbar, lp); } catch (Exception ignored) { }
        });
    }

    /** Where an app's icon is on screen (for the minimize animation), or the middle of the taskbar. */
    Rect iconRect(String pkg) {
        View v = null;
        Slot s = slots.get(pkg);
        if (s != null) v = s.icon;
        else if (taskbar != null) v = taskbar;
        if (v == null || !v.isAttachedToWindow()) return null;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        if (s == null) {
            int size = desk.dp(44);
            int cx = loc[0] + v.getWidth() / 2, cy = loc[1] + v.getHeight() / 2;
            return new Rect(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
        }
        return new Rect(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight());
    }

    private Desk.App find(String pkg) {
        if (apps == null) return null;
        for (Desk.App a : apps) if (a.component.getPackageName().equals(pkg)) return a;
        return null;
    }

    Drawable iconFor(String pkg) {
        Desk.App a = find(pkg);
        if (a != null) return a.icon;
        try { return Theme.icon(ctx, ctx.getPackageManager().getApplicationIcon(pkg)); }
        catch (Exception e) { return null; }
    }

    /** Back to the front, in whatever shape it had (floating or maximized). */
    private void bringToFront(String pkg) {
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLaunchDisplayId(desk.displayId);
        try { ctx.startActivity(i, o.toBundle()); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ tray

    private void updateTray() {
        if (time == null) return;
        Date now = new Date();
        time.setText(DateFormat.getTimeInstance(DateFormat.SHORT).format(now));
        date.setText(android.text.format.DateFormat.format("EEE d MMM", now));
        fitTaskbar();

        Intent b = ctx.getApplicationContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            battery.level = level >= 0 ? level / (float) scale : 0f;
            battery.charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            battery.setTooltipText("Battery " + Math.round(battery.level * 100) + "%" + (battery.charging ? ", charging" : ""));
            battery.invalidate();
        }
        NetworkCapabilities nc = null;
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            if (cm != null) nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        } catch (Exception ignored) { }
        boolean onWifi = nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        boolean online = nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        wifi.level = onWifi ? 1f : online ? 0.6f : 0f;
        wifi.setTooltipText(onWifi ? "Wi-Fi connected" : online ? "Mobile data" : "No internet");
        wifi.invalidate();
    }

    /** Little hand-drawn tray icons in the theme's text color. */
    private final class TrayIcon extends View {
        final boolean isBattery;
        float level = 1f;
        boolean charging;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        TrayIcon(boolean isBattery) {
            super(ctx);
            this.isBattery = isBattery;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = desk.dp(1);
            p.setColor(Desk.TEXT);
            if (isBattery) {
                RectF body = new RectF(s, h * 0.28f, w - 3.5f * s, h * 0.72f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f * s);
                c.drawRoundRect(body, 3 * s, 3 * s, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(w - 3f * s, h * 0.42f, w - s, h * 0.58f), s, s, p);
                p.setColor(level < 0.2f && !charging ? 0xFFFFB4AB : charging ? 0xFF9BE39B : Desk.TEXT);
                RectF fill = new RectF(body.left + 2.5f * s, body.top + 2.5f * s,
                        body.left + 2.5f * s + (body.width() - 5 * s) * Math.max(0.05f, level), body.bottom - 2.5f * s);
                c.drawRoundRect(fill, 1.5f * s, 1.5f * s, p);
            } else {
                // three Wi-Fi arcs and a dot; dimmed arcs when not on Wi-Fi
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f * s);
                p.setStrokeCap(Paint.Cap.ROUND);
                float cx = w / 2, cy = h * 0.85f;
                for (int i = 1; i <= 3; i++) {
                    float r = h * 0.24f * i;
                    p.setAlpha(level >= i / 3f - 0.01f ? 255 : 70);
                    c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), 225, 90, false, p);
                }
                p.setAlpha(level > 0 ? 255 : 70);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - s, 1.6f * s, p);
            }
        }
    }

    // ------------------------------------------------------------------ Start menu

    static String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night";
    }

    void toggleMenu() {
        if (menu != null) { closeMenu(true); return; }
        if (controlCentre != null) controlCentre.close(true);
        if (apps == null) apps = desk.loadApps();
        LinearLayout panel = (LinearLayout) desk.startMenu(apps, () -> closeMenu(true));
        // header: greeting on the left, Stop desktop on the right
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(desk.dp(6), 0, 0, desk.dp(12));
        TextView hello = desk.text(greeting(), 20, Desk.TEXT);
        head.addView(hello, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout stop = new LinearLayout(ctx);
        stop.setOrientation(LinearLayout.HORIZONTAL);
        stop.setGravity(Gravity.CENTER_VERTICAL);
        stop.addView(new Glyph(ctx, Glyph.Kind.POWER, Desk.TEXT), new LinearLayout.LayoutParams(desk.dp(16), desk.dp(16)));
        TextView stopText = desk.text("Stop desktop", 13, Desk.TEXT);
        stopText.setPadding(desk.dp(8), 0, 0, 0);
        stop.addView(stopText);
        stop.setPadding(desk.dp(14), desk.dp(8), desk.dp(14), desk.dp(8));
        stop.setBackground(desk.clickable(0x22FFFFFF, desk.dp(18)));
        stop.setOnClickListener(v -> {
            Desk.bounce(v);
            closeMenu(true);
            handler.postDelayed(() -> Session.stopDesktop(ctx), 180);
        });
        head.addView(stop);
        panel.addView(head, 0);
        menu = panel;

        // while an app is being dragged out, the menu fades almost away so you can see the desktop;
        // it closes when the drag ends
        panel.setOnDragListener((v, e) -> {
            switch (e.getAction()) {
                case android.view.DragEvent.ACTION_DRAG_STARTED:
                    v.animate().alpha(0.08f).scaleX(0.97f).scaleY(0.97f).setDuration(200).start();
                    return true;
                case android.view.DragEvent.ACTION_DRAG_ENDED:
                    handler.post(() -> closeMenu(false));
                    return true;
            }
            return true;
        });

        // a click anywhere else closes the menu
        menu.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { closeMenu(true); return true; }
            return false;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(desk.dp(760), desk.dp(580), type,
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = desk.dp(84);
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
        lp.setTitle("realDeX start menu");
        lp.windowAnimations = 0;
        try { wm.addView(menu, lp); } catch (Exception e) { menu = null; return; }
        desk.popIn(menu);
    }

    void closeMenu(boolean animate) {
        if (menu == null) return;
        final View v = menu;
        menu = null;
        if (animate) desk.popOut(v, () -> { try { wm.removeView(v); } catch (Exception ignored) { } });
        else try { wm.removeView(v); } catch (Exception ignored) { }
    }

    void destroy() {
        handler.removeCallbacksAndMessages(null);
        closeMenu(false);
        if (controlCentre != null) controlCentre.close(false);
        if (batteryReceiver != null) {
            try { ctx.getApplicationContext().unregisterReceiver(batteryReceiver); } catch (Exception ignored) { }
            batteryReceiver = null;
        }
        if (taskbar != null) {
            try { wm.removeView(taskbar); } catch (Exception ignored) { }
            taskbar = null;
        }
    }
}
