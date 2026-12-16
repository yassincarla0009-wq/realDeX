package com.realdex.desktop;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;

/**
 * Control Centre, opened from the taskbar tray: quick settings for the phone, Material You style.
 * Toggles and brightness go through Stellar (shell); volume and flashlight work without it.
 */
final class ControlCentre {

    private final Context ctx;
    private final WindowManager wm;
    private final Desk desk;
    private final int type;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private final Map<String, Tile> tiles = new HashMap<>();
    private Map<String, String> state = new HashMap<>();
    private PillSlider brightness, volume;
    private TextView batteryText, batterySub, mediaTitle, mediaSub;
    private Glyph playGlyph;
    private boolean torchOn;
    private String torchId;
    private CameraManager.TorchCallback torchCallback;

    ControlCentre(Context windowContext, Desk desk, int type) {
        this.ctx = windowContext;
        this.wm = windowContext.getSystemService(WindowManager.class);
        this.desk = desk;
        this.type = type;
    }

    boolean showing() { return panel != null; }

    void toggle(int rightEdgeOnScreen) {
        if (panel != null) close(true);
        else open(rightEdgeOnScreen);
    }

    // ------------------------------------------------------------------ building

    private void open(int rightEdge) {
        Desk.loadTheme(ctx);
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(desk.dp(18), desk.dp(18), desk.dp(18), desk.dp(18));
        panel.setBackground(desk.glass(desk.dp(30)));
        panel.setElevation(desk.dp(14));

        panel.addView(header());
        panel.addView(gap(14));

        brightness = new PillSlider(Glyph.Kind.SUN);
        brightness.onChange = v -> Shell.runAsync("settings put system screen_brightness_mode 0; cmd display set-brightness "
                + String.format(java.util.Locale.US, "%.3f", Math.max(0.01f, v)));
        panel.addView(brightness, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, desk.dp(48)));
        panel.addView(gap(10));
        volume = new PillSlider(Glyph.Kind.SPEAKER);
        final AudioManager am = ctx.getSystemService(AudioManager.class);
        final int maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        volume.value = am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) maxVol;
        volume.onChange = v -> {
            try { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * maxVol), 0); } catch (Exception ignored) { }
        };
        panel.addView(volume, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, desk.dp(48)));
        panel.addView(gap(16));

        // toggle tiles, two per row
        String[][] defs = {
                {"wifi", "Wi-Fi"}, {"bt", "Bluetooth"},
                {"data", "Mobile data"}, {"plane", "Airplane mode"},
                {"dnd", "Do Not Disturb"}, {"torch", "Flashlight"},
                {"saver", "Battery saver"}, {"loc", "Location"},
                {"night", "Dark theme"}, {"rot", "Auto-rotate"}};
        Glyph.Kind[] kinds = {Glyph.Kind.WIFI, Glyph.Kind.BLUETOOTH, Glyph.Kind.DATA, Glyph.Kind.PLANE, Glyph.Kind.DND,
                Glyph.Kind.TORCH, Glyph.Kind.SAVER, Glyph.Kind.LOCATION, Glyph.Kind.MOON, Glyph.Kind.ROTATE};
        tiles.clear();
        for (int i = 0; i < defs.length; i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < 2; j++) {
                Tile t = new Tile(defs[i + j][0], defs[i + j][1], kinds[i + j]);
                tiles.put(t.key, t);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, desk.dp(64), 1f);
                if (j == 1) lp.leftMargin = desk.dp(10);
                row.addView(t.view, lp);
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.bottomMargin = desk.dp(10);
            panel.addView(row, rl);
        }
        panel.addView(media());

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(desk.dp(430), WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        lp.x = Math.max(desk.dp(12), Math.min(screenW - desk.dp(442), rightEdge - desk.dp(430)));
        lp.y = desk.dp(84);
        lp.windowAnimations = 0;
        lp.setTitle("realDeX control centre");
        panel.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { close(true); return true; }
            return false;
        });
        try { wm.addView(panel, lp); } catch (Exception e) { panel = null; return; }

        // grow up out of the tray
        panel.setAlpha(0f);
        panel.setScaleX(0.9f);
        panel.setScaleY(0.9f);
        panel.setTranslationY(desk.dp(24));
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                v.setPivotX(r - l);
                v.setPivotY(b - t);
                v.removeOnLayoutChangeListener(this);
            }
        });
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setDuration(300).setInterpolator(Desk.EASE_OUT).start();
        // tiles ripple in one after another
        for (int i = 0; i < panel.getChildCount(); i++) {
            View c = panel.getChildAt(i);
            c.setAlpha(0f);
            c.setTranslationY(desk.dp(10));
            c.animate().alpha(1f).translationY(0).setStartDelay(60 + i * 25L).setDuration(260).setInterpolator(Desk.EASE_OUT).start();
        }

        setUpTorch();
        updateBattery();
        refreshState();
    }

    void close(boolean animate) {
        if (panel == null) return;
        handler.removeCallbacksAndMessages(null);
        if (torchCallback != null) {
            try { ctx.getSystemService(CameraManager.class).unregisterTorchCallback(torchCallback); } catch (Exception ignored) { }
            torchCallback = null;
        }
        final View v = panel;
        panel = null;
        Runnable remove = () -> { try { wm.removeView(v); } catch (Exception ignored) { } };
        if (animate) v.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(desk.dp(16)).setDuration(170)
                .setInterpolator(Desk.EASE_IN).withEndAction(remove).start();
        else remove.run();
    }

    private View gap(int dp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, desk.dp(dp)));
        return v;
    }

    private View header() {
        LinearLayout h = new LinearLayout(ctx);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout bat = new LinearLayout(ctx);
        bat.setOrientation(LinearLayout.VERTICAL);
        batteryText = desk.text("", 24, Desk.TEXT);
        batterySub = desk.text("", 12, Desk.TEXT_DIM);
        bat.addView(batteryText);
        bat.addView(batterySub);
        h.addView(bat, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        h.addView(roundButton(Glyph.Kind.CAMERA, "Screenshot of the TV", this::screenshot));
        h.addView(roundButton(Glyph.Kind.LOCK, "Lock phone", () -> { close(true); CornerService.lockPhone(); }));
        h.addView(roundButton(Glyph.Kind.GEAR, "realDeX settings", () -> {
            close(true);
            Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            o.setLaunchDisplayId(desk.displayId);
            try { ctx.startActivity(i, o.toBundle()); } catch (Exception ignored) { }
        }));
        h.addView(roundButton(Glyph.Kind.POWER, "Stop desktop", () -> {
            close(true);
            handler.postDelayed(() -> Session.stopDesktop(ctx), 200);
        }));
        return h;
    }

    private View roundButton(Glyph.Kind kind, String what, Runnable action) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(ctx);
        Glyph g = new Glyph(ctx, kind, Desk.TEXT);
        f.addView(g, new android.widget.FrameLayout.LayoutParams(desk.dp(20), desk.dp(20), Gravity.CENTER));
        f.setBackground(desk.clickable(Desk.SURFACE_HIGH | 0xFF000000, desk.dp(22)));
        f.setContentDescription(what);
        f.setTooltipText(what);
        f.setOnClickListener(v -> { Desk.bounce(v); action.run(); });
        Desk.hoverGrow(f, 1.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(desk.dp(44), desk.dp(44));
        lp.leftMargin = desk.dp(8);
        f.setLayoutParams(lp);
        return f;
    }

    private View media() {
        LinearLayout m = new LinearLayout(ctx);
        m.setOrientation(LinearLayout.HORIZONTAL);
        m.setGravity(Gravity.CENTER_VERTICAL);
        m.setPadding(desk.dp(14), desk.dp(10), desk.dp(8), desk.dp(10));
        m.setBackground(Desk.round(Desk.SURFACE_HIGH | 0xFF000000, desk.dp(24)));
        Glyph note = new Glyph(ctx, Glyph.Kind.MUSIC, Desk.PRIMARY);
        m.addView(note, new LinearLayout.LayoutParams(desk.dp(26), desk.dp(26)));
        LinearLayout text = new LinearLayout(ctx);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(desk.dp(12), 0, desk.dp(6), 0);
        mediaTitle = desk.text("Nothing playing", 14, Desk.TEXT);
        mediaTitle.setSingleLine(true);
        mediaTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mediaSub = desk.text("Media", 12, Desk.TEXT_DIM);
        mediaSub.setSingleLine(true);
        mediaSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(mediaTitle);
        text.addView(mediaSub);
        m.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        m.addView(mediaButton(Glyph.Kind.PREV, "previous"));
        View play = mediaButton(Glyph.Kind.PLAY, "play-pause");
        playGlyph = (Glyph) ((ViewGroup) play).getChildAt(0);
        m.addView(play);
        m.addView(mediaButton(Glyph.Kind.NEXT, "next"));
        return m;
    }

    private View mediaButton(Glyph.Kind k, final String key) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(ctx);
        Glyph g = new Glyph(ctx, k, Desk.TEXT);
        f.addView(g, new android.widget.FrameLayout.LayoutParams(desk.dp(20), desk.dp(20), Gravity.CENTER));
        f.setBackground(desk.clickable(0x00000000, desk.dp(20)));
        f.setLayoutParams(new LinearLayout.LayoutParams(desk.dp(40), desk.dp(40)));
        f.setOnClickListener(v -> {
            Desk.bounce(v);
            if (!Shell.ready(ctx)) { needStellar(); return; }
            Shell.runAsync("cmd media_session dispatch " + key);
            handler.postDelayed(this::refreshState, 700);
        });
        return f;
    }

    // ------------------------------------------------------------------ tiles

    private final class Tile {
        final String key;
        final LinearLayout view;
        final Glyph glyph;
        final TextView label, sub;
        boolean on;

        Tile(String key, String name, Glyph.Kind kind) {
            this.key = key;
            view = new LinearLayout(ctx);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(desk.dp(14), 0, desk.dp(10), 0);
            glyph = new Glyph(ctx, kind, Desk.TEXT);
            view.addView(glyph, new LinearLayout.LayoutParams(desk.dp(22), desk.dp(22)));
            LinearLayout t = new LinearLayout(ctx);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(desk.dp(12), 0, 0, 0);
            label = desk.text(name, 14, Desk.TEXT);
            label.setSingleLine(true);
            sub = desk.text("", 11, Desk.TEXT_DIM);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(label);
            t.addView(sub);
            view.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            view.setOnClickListener(v -> { Desk.bounce(v); toggleTile(this); });
            Desk.hoverGrow(view, 1.03f);
            paint(false, "");
        }

        void paint(boolean isOn, String subtitle) {
            on = isOn;
            int bg = isOn ? Desk.PRIMARY : (Desk.SURFACE_HIGH | 0xFF000000);
            int fg = isOn ? Desk.ON_PRIMARY : Desk.TEXT;
            view.setBackground(desk.clickable(bg, desk.dp(22)));
            glyph.color(fg);
            label.setTextColor(fg);
            sub.setTextColor(isOn ? (Desk.ON_PRIMARY & 0x00FFFFFF) | 0xC0000000 : Desk.TEXT_DIM);
            sub.setText(subtitle);
        }
    }

    private void toggleTile(Tile t) {
        boolean next = !t.on;
        if (t.key.equals("torch")) { setTorch(next); return; }
        if (!Shell.ready(ctx)) { needStellar(); return; }
        String cmd;
        switch (t.key) {
            case "wifi":  cmd = "cmd wifi set-wifi-enabled " + (next ? "enabled" : "disabled"); break;
            case "bt":    cmd = "cmd bluetooth_manager " + (next ? "enable" : "disable"); break;
            case "data":  cmd = "svc data " + (next ? "enable" : "disable"); break;
            case "plane": cmd = "cmd connectivity airplane-mode " + (next ? "enable" : "disable"); break;
            case "dnd":   cmd = "cmd notification set_dnd " + (next ? "priority" : "off"); break;
            case "saver": cmd = "cmd power set-mode " + (next ? "1" : "0"); break;
            case "loc":   cmd = "cmd location set-location-enabled " + next; break;
            case "night": cmd = "cmd uimode night " + (next ? "yes" : "no"); break;
            case "rot":   cmd = "settings put system accelerometer_rotation " + (next ? "1" : "0"); break;
            default: return;
        }
        // answer right away, then check what the phone really did
        t.paint(next, next ? "Turning on…" : "Turning off…");
        Shell.runAsync(cmd);
        handler.postDelayed(this::refreshState, 1200);
        handler.postDelayed(this::refreshState, 3500);
    }

    private void needStellar() {
        Toast.makeText(ctx, "Start Stellar and allow realDeX to control the phone", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ reading the phone's state

    private static final String STATE_SCRIPT =
            "echo wifi=$(settings get global wifi_on); echo bt=$(settings get global bluetooth_on); "
            + "echo data=$(settings get global mobile_data); echo plane=$(settings get global airplane_mode_on); "
            + "echo zen=$(settings get global zen_mode); echo saver=$(settings get global low_power); "
            + "echo loc=$(settings get secure location_mode); echo rot=$(settings get system accelerometer_rotation); "
            + "echo night=$(cmd uimode night); echo bri=$(cmd display get-brightness); "
            + "echo ssid=$(cmd wifi status | grep -o 'connected to \"[^\"]*\"' | head -1 | cut -d'\"' -f2); "
            + "echo media=$(dumpsys media_session | grep -m1 'description=' | sed 's/.*description=//'); "
            + "echo playing=$(dumpsys media_session | grep -m1 'state=PlaybackState' | grep -o 'state=[0-9]*' | head -1)";

    private void refreshState() {
        if (panel == null) return;
        if (!Shell.ready(ctx)) {
            for (Tile t : tiles.values()) if (!t.key.equals("torch")) t.paint(false, "Needs Stellar");
            brightness.setEnabled(false);
            return;
        }
        new Thread(() -> {
            String out = Shell.run(STATE_SCRIPT);
            final Map<String, String> m = new HashMap<>();
            if (out != null) for (String line : out.split("\n")) {
                int i = line.indexOf('=');
                if (i > 0) m.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
            }
            handler.post(() -> apply(m));
        }).start();
    }

    private void apply(Map<String, String> m) {
        if (panel == null) return;
        state = m;
        String ssid = m.get("ssid");
        boolean wifi = !"0".equals(m.get("wifi"));
        paint("wifi", wifi, wifi ? (ssid != null && !ssid.isEmpty() ? ssid : "On") : "Off");
        paint("bt", "1".equals(m.get("bt")), "1".equals(m.get("bt")) ? "On" : "Off");
        paint("data", "1".equals(m.get("data")), "1".equals(m.get("data")) ? "On" : "Off");
        paint("plane", "1".equals(m.get("plane")), "1".equals(m.get("plane")) ? "On" : "Off");
        boolean zen = m.get("zen") != null && !"0".equals(m.get("zen"));
        paint("dnd", zen, zen ? "On" : "Off");
        paint("saver", "1".equals(m.get("saver")), "1".equals(m.get("saver")) ? "On" : "Off");
        boolean loc = m.get("loc") != null && !"0".equals(m.get("loc"));
        paint("loc", loc, loc ? "On" : "Off");
        boolean night = m.get("night") != null && m.get("night").contains("yes");
        paint("night", night, night ? "On" : "Off");
        paint("rot", "1".equals(m.get("rot")), "1".equals(m.get("rot")) ? "On" : "Off");
        try {
            float b = Float.parseFloat(m.get("bri"));
            if (!brightness.dragging) { brightness.value = b; brightness.invalidate(); }
        } catch (Exception ignored) { }
        String media = m.get("media");
        if (media != null && !media.isEmpty() && !"null".equals(media)) {
            String[] parts = media.split(",\\s*");
            mediaTitle.setText(parts[0]);
            mediaSub.setText(parts.length > 1 ? parts[1] : "");
        }
        boolean playing = "state=3".equals(m.get("playing"));
        playGlyph.set(playing ? Glyph.Kind.PAUSE : Glyph.Kind.PLAY, Desk.TEXT);
    }

    private void paint(String key, boolean on, String sub) {
        Tile t = tiles.get(key);
        if (t != null) t.paint(on, sub);
    }

    private void updateBattery() {
        Intent b = ctx.getApplicationContext().registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return;
        int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        batteryText.setText(Math.round(level * 100f / scale) + "%");
        batterySub.setText(charging ? "Charging" : "Phone battery");
    }

    // ------------------------------------------------------------------ flashlight (no Stellar needed)

    private void setUpTorch() {
        CameraManager cm = ctx.getSystemService(CameraManager.class);
        try {
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) { torchId = id; break; }
            }
        } catch (Exception ignored) { }
        if (torchId == null) { paint("torch", false, "Not available"); return; }
        torchCallback = new CameraManager.TorchCallback() {
            @Override public void onTorchModeChanged(String id, boolean enabled) {
                if (!id.equals(torchId)) return;
                torchOn = enabled;
                paint("torch", enabled, enabled ? "On" : "Off");
            }
        };
        cm.registerTorchCallback(torchCallback, handler);
    }

    private void setTorch(boolean on) {
        if (torchId == null) return;
        try { ctx.getSystemService(CameraManager.class).setTorchMode(torchId, on); }
        catch (Exception e) { Toast.makeText(ctx, "Flashlight is busy", Toast.LENGTH_SHORT).show(); }
    }

    // ------------------------------------------------------------------ screenshot of the TV

    private void screenshot() {
        if (!Shell.ready(ctx)) { needStellar(); return; }
        close(true);
        final String name = android.view.Display.DEFAULT_DISPLAY == desk.displayId ? "" :
                ctx.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(desk.displayId).getName();
        handler.postDelayed(() -> new Thread(() -> {
            String file = "/sdcard/Pictures/Screenshots/realDeX_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",
                    java.util.Locale.US).format(new java.util.Date()) + ".png";
            String out = Shell.run("mkdir -p /sdcard/Pictures/Screenshots; "
                    + "ID=$(dumpsys SurfaceFlinger --display-id | grep 'displayName=\"" + name.replace("'", "") + "\"' | head -1 | cut -d' ' -f2); "
                    + "screencap -p ${ID:+-d $ID} " + file + " && "
                    + "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://" + file + " >/dev/null; echo done");
            final boolean ok = out != null && out.contains("done");
            handler.post(() -> {
                Toast.makeText(ctx, ok ? "Screenshot saved in Pictures/Screenshots" : "Couldn't take the screenshot",
                        Toast.LENGTH_SHORT).show();
                if (ok) flash();
            });
        }).start(), 350);
    }

    /** A quick white flash over the TV, like a camera. */
    private void flash() {
        final View white = new View(ctx);
        white.setBackgroundColor(0xFFFFFFFF);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.windowAnimations = 0;
        try { wm.addView(white, lp); } catch (Exception e) { return; }
        white.setAlpha(0.7f);
        white.animate().alpha(0f).setDuration(350).withEndAction(() -> { try { wm.removeView(white); } catch (Exception ignored) { } }).start();
    }

    // ------------------------------------------------------------------ the big Material 3 sliders

    private final class PillSlider extends View {
        float value = 0.5f;
        boolean dragging;
        java.util.function.Consumer<Float> onChange;
        final Glyph.Kind kind;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Glyph icon;
        long lastSent;

        PillSlider(Glyph.Kind kind) {
            super(ctx);
            this.kind = kind;
            icon = new Glyph(ctx, kind, Desk.ON_PRIMARY);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            p.setColor(Desk.SURFACE_HIGH | 0xFF000000);
            c.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
            float fw = Math.max(h, w * value);
            p.setColor(isEnabled() ? Desk.PRIMARY : (Desk.TEXT_DIM & 0x00FFFFFF) | 0x55000000);
            c.drawRoundRect(new RectF(0, 0, fw, h), r, r, p);
            // the icon sits in the filled part, at the left
            int s = (int) (h * 0.46f);
            icon.layout(0, 0, s, s);
            c.save();
            c.translate(r - s / 2f, (h - s) / 2f);
            icon.draw(c);
            c.restore();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) needStellar();
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                case MotionEvent.ACTION_MOVE:
                    value = Math.max(0f, Math.min(1f, e.getX() / getWidth()));
                    invalidate();
                    long now = android.os.SystemClock.uptimeMillis();
                    if (onChange != null && now - lastSent > 120) { lastSent = now; onChange.accept(value); }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (onChange != null) onChange.accept(value);
                    return true;
            }
            return true;
        }

        @Override public boolean onGenericMotionEvent(MotionEvent e) {
            // mouse wheel nudges the slider
            if (isEnabled() && e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                value = Math.max(0f, Math.min(1f, value + e.getAxisValue(MotionEvent.AXIS_VSCROLL) * 0.05f));
                invalidate();
                if (onChange != null) onChange.accept(value);
                return true;
            }
            return super.onGenericMotionEvent(e);
        }
    }
}
