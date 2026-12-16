package com.realdex.desktop;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;

/**
 * The desktop on the TV: wallpaper and clock.
 *
 * The taskbar and Start menu normally belong to the always-on rounded-windows service ({@link CornerService}),
 * so they survive ColorOS killing this activity. If that service is off, this activity shows them itself.
 */
public class DesktopActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Desk desk;
    private TextView bigClock, date, hello;
    private FrameLayout root;
    private LiveWallpaper wall;
    private View icons;
    private GlanceCard glance;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener iconsChanged =
            (p, k) -> rebuildIcons();
    private android.widget.PopupWindow contextMenu;

    private TaskbarHost ownTaskbar;     // only when the service isn't running
    private View inlineBar, inlineMenu;  // only without the overlay permission either

    private static java.lang.ref.WeakReference<DesktopActivity> current = new java.lang.ref.WeakReference<>(null);

    /** The desktop is running (even if hidden behind apps). */
    static boolean alive() {
        DesktopActivity a = current.get();
        return a != null && !a.isDestroyed() && !a.isFinishing();
    }

    /** New colors: repaint the wallpaper and clock, rebuild our own taskbar if we have one. */
    static void themeChanged() {
        DesktopActivity a = current.get();
        if (a == null || a.isDestroyed()) return;
        a.handler.post(() -> {
            Desk.loadTheme(a);
            a.wall.themeChanged();
            a.bigClock.setTextColor(Desk.TEXT);
            a.date.setTextColor(Desk.TEXT_DIM);
            a.hello.setTextColor(Desk.PRIMARY);
            a.rebuildIcons();
            if (a.glance != null) {
                a.root.removeView(a.glance.view);
                a.glance.stop();
                FrameLayout.LayoutParams gl = (FrameLayout.LayoutParams) a.glance.view.getLayoutParams();
                a.glance = new GlanceCard(a.desk);
                a.root.addView(a.glance.view, gl);
            }
            if (a.ownTaskbar != null) { a.ownTaskbar.destroy(); a.ownTaskbar = null; a.ensureTaskbar(); }
        });
    }

    /**
     * While app windows are showing on the TV, the desktop doesn't take focus, so clicking the wallpaper or an
     * icon can't pull it in front of them (on a PC the desktop stays behind). When it's on its own it takes focus
     * normally; otherwise a key press with nothing to type into makes Android report "isn't responding".
     * The always-on service calls this whenever the windows on the TV change.
     */
    static void appsShowing(boolean showing) {
        DesktopActivity a = current.get();
        if (a == null || a.isDestroyed()) return;
        a.handler.post(() -> {
            boolean focusable = (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0;
            if (showing && focusable) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            else if (!showing && !focusable) a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        });
    }

    /** "Stop desktop": close it (the TV goes back to mirroring the phone). */
    static void finishIfAlive() {
        DesktopActivity a = current.get();
        if (a != null && !a.isDestroyed()) a.handler.post(() -> {
            a.root.animate().alpha(0f).setDuration(220).withEndAction(a::finishAndRemoveTask).start();
        });
    }

    /** The service just connected or went away: re-decide who draws the taskbar. */
    static void serviceChanged() {
        DesktopActivity a = current.get();
        if (a != null && !a.isDestroyed()) a.handler.post(a::ensureTaskbar);
    }

    private final Runnable shellChanged = () -> {
        if (getDisplay() != null) Shell.setUpDisplay(this, getDisplay().getDisplayId());
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Date now = new Date();
            bigClock.setText(DateFormat.getTimeInstance(DateFormat.SHORT).format(now));
            date.setText(DateFormat.getDateInstance(DateFormat.FULL).format(now));
            hello.setText(TaskbarHost.greeting());
            if (inlineBar != null) desk.tickClocks();
            handler.postDelayed(this, 15_000);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Session.off(this)) { finishAndRemoveTask(); return; }   // realDeX is switched off in the app
        Session.start(this);

        current = new java.lang.ref.WeakReference<>(this);
        Display display = getDisplay();
        desk = new Desk(this, display.getDisplayId());

        root = new FrameLayout(this);
        wall = new LiveWallpaper(this);
        root.addView(wall, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setOnClickListener(v -> closeMenus());
        // right-click (or long-press) on the desktop: a small menu
        root.setOnContextClickListener(v -> { showContextMenu(); return true; });
        root.setOnLongClickListener(v -> { showContextMenu(); return true; });
        // apps dragged out of the Start menu land here
        root.setOnDragListener(this::onDrag);

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.CENTER_HORIZONTAL);
        hello = desk.text(TaskbarHost.greeting(), 22, Desk.PRIMARY);
        bigClock = desk.text("", 92, Desk.TEXT);
        bigClock.setLetterSpacing(-0.02f);
        bigClock.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        date = desk.text("", 20, Desk.TEXT_DIM);
        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hello.setGravity(Gravity.CENTER_HORIZONTAL);
        date.setGravity(Gravity.CENTER_HORIZONTAL);
        bigClock.setGravity(Gravity.CENTER_HORIZONTAL);
        clockBox.addView(hello, full);
        clockBox.addView(bigClock, new LinearLayout.LayoutParams(full));
        clockBox.addView(date, new LinearLayout.LayoutParams(full));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        cl.topMargin = desk.dp(90);
        root.addView(clockBox, cl);

        // desktop icons, top-left
        rebuildIcons();
        DesktopIcons.prefs(this).registerOnSharedPreferenceChangeListener(iconsChanged);
        // at-a-glance card, top-right
        glance = new GlanceCard(desk);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(desk.dp(300), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        gl.topMargin = desk.dp(32);
        gl.rightMargin = desk.dp(32);
        root.addView(glance.view, gl);
        glance.view.setAlpha(0f);
        glance.view.setTranslationX(desk.dp(40));
        glance.view.animate().alpha(1f).translationX(0).setStartDelay(300).setDuration(600).setInterpolator(Desk.EASE_OUT).start();

        setContentView(root);
        clockBox.setAlpha(0f);
        clockBox.setTranslationY(-desk.dp(20));
        clockBox.animate().alpha(1f).translationY(0).setStartDelay(120).setDuration(600).setInterpolator(Desk.EASE_OUT).start();

        Shell.listen(shellChanged);
        handler.post(tick);
        // give the service a moment to connect before deciding who draws the taskbar
        handler.postDelayed(this::ensureTaskbar, 400);
    }

    private void rebuildIcons() {
        if (root == null) return;
        boolean first = icons == null;
        if (icons != null) {
            final View old = icons;
            if (DesktopIcons.hidden(this)) {
                // hide: icons drift off to the left
                icons = null;
                old.animate().alpha(0f).translationX(-desk.dp(30)).setDuration(260).setInterpolator(Desk.EASE_IN)
                        .withEndAction(() -> root.removeView(old)).start();
                return;
            }
            root.removeView(old);
        } else if (DesktopIcons.hidden(this)) {
            return;
        } else {
            first = true;
        }
        icons = DesktopIcons.build(desk, desk.loadApps());
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        il.topMargin = desk.dp(24);
        il.leftMargin = desk.dp(24);
        root.addView(icons, 1, il);   // above the wallpaper, below everything else
        if (first) {
            icons.setAlpha(0f);
            icons.setTranslationX(-desk.dp(30));
            icons.animate().alpha(1f).translationX(0).setStartDelay(250).setDuration(600).setInterpolator(Desk.EASE_OUT).start();
        }
    }

    // ------------------------------------------------------------------ drop target for apps

    private TextView dropHint;

    private boolean onDrag(View v, android.view.DragEvent e) {
        switch (e.getAction()) {
            case android.view.DragEvent.ACTION_DRAG_STARTED:
                if (e.getClipDescription() == null || !Desk.DRAG_LABEL.contentEquals(e.getClipDescription().getLabel())) return false;
                showDropHint(true);
                return true;
            case android.view.DragEvent.ACTION_DRAG_LOCATION:
                return true;
            case android.view.DragEvent.ACTION_DROP:
                if (e.getClipData() == null || e.getClipData().getItemCount() == 0) return false;
                String pkg = String.valueOf(e.getClipData().getItemAt(0).getText());
                DesktopIcons.addAt(this, pkg, dropIndex(e.getX(), e.getY()));
                return true;
            case android.view.DragEvent.ACTION_DRAG_ENDED:
                showDropHint(false);
                return true;
        }
        return true;
    }

    /** Which slot of the icon grid (columns of 5, top-left) a drop at x,y lands in. */
    private int dropIndex(float x, float y) {
        int cellW = desk.dp(96), cellH = desk.dp(107), left = desk.dp(24), top = desk.dp(24);
        int col = Math.max(0, (int) ((x - left) / cellW));
        int row = Math.max(0, Math.min(DesktopIcons.PER_COLUMN - 1, (int) ((y - top) / cellH)));
        return col * DesktopIcons.PER_COLUMN + row;
    }

    private void showDropHint(boolean show) {
        if (show) {
            if (dropHint == null) {
                dropHint = desk.text("Drop here to add to the desktop", 16, Desk.TEXT);
                dropHint.setPadding(desk.dp(22), desk.dp(12), desk.dp(22), desk.dp(12));
                dropHint.setBackground(desk.glass(desk.dp(24)));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
                root.addView(dropHint, lp);
            }
            dropHint.setAlpha(0f);
            dropHint.setScaleX(0.9f);
            dropHint.setScaleY(0.9f);
            dropHint.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Desk.EASE_OUT).start();
        } else if (dropHint != null) {
            final View h = dropHint;
            dropHint = null;
            h.animate().alpha(0f).setDuration(180).withEndAction(() -> root.removeView(h)).start();
        }
    }

    private int lastX = -1, lastY = -1;

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        lastX = (int) ev.getRawX();
        lastY = (int) ev.getRawY();
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent ev) {
        lastX = (int) ev.getRawX();
        lastY = (int) ev.getRawY();
        return super.dispatchGenericMotionEvent(ev);
    }

    /** Right-click menu: realDeX settings, colors from the phone on/off, stop desktop. */
    private void showContextMenu() {
        closeMenus();
        if (contextMenu != null) contextMenu.dismiss();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(desk.dp(6), desk.dp(6), desk.dp(6), desk.dp(6));
        list.setBackground(desk.glass(desk.dp(18)));
        list.setElevation(desk.dp(10));
        boolean match = Theme.matchPhone(this);
        addItem(list, Glyph.Kind.GEAR, "realDeX settings", () -> {
            Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            o.setLaunchDisplayId(getDisplay().getDisplayId());
            startActivity(i, o.toBundle());
        });
        addItem(list, Glyph.Kind.PALETTE, (match ? "Colors from my phone  ✓" : "Colors from my phone"), () ->
                Theme.prefs(this).edit().putBoolean(Theme.KEY_MATCH, !match).apply());
        final boolean hiddenNow = DesktopIcons.hidden(this);
        addItem(list, Glyph.Kind.GRID, hiddenNow ? "Show desktop icons" : "Hide desktop icons", () ->
                DesktopIcons.setHidden(this, !hiddenNow));
        addItem(list, Glyph.Kind.ROTATE, "Refresh apps", () -> { Desk.loadTheme(this); CornerService.refreshTaskbars(); });
        addItem(list, Glyph.Kind.POWER, "Stop desktop", () -> Session.stopDesktop(this));

        contextMenu = new android.widget.PopupWindow(list, desk.dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        contextMenu.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        contextMenu.setElevation(desk.dp(10));
        contextMenu.setAnimationStyle(0);
        int x = lastX >= 0 ? lastX : root.getWidth() / 2, y = lastY >= 0 ? lastY : root.getHeight() / 2;
        contextMenu.showAtLocation(root, Gravity.TOP | Gravity.START, x, y);
        list.setAlpha(0f);
        list.setScaleX(0.92f);
        list.setScaleY(0.92f);
        list.setPivotX(0);
        list.setPivotY(0);
        list.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(Desk.EASE_OUT).start();
    }

    private void addItem(LinearLayout list, Glyph.Kind icon, String label, Runnable action) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.HORIZONTAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.addView(new Glyph(this, icon, Desk.PRIMARY), new LinearLayout.LayoutParams(desk.dp(18), desk.dp(18)));
        TextView tv = desk.text(label, 15, Desk.TEXT);
        tv.setPadding(desk.dp(14), 0, 0, 0);
        t.addView(tv);
        t.setPadding(desk.dp(14), desk.dp(11), desk.dp(14), desk.dp(11));
        t.setBackground(desk.clickable(0x00000000, desk.dp(12)));
        t.setOnClickListener(v -> {
            if (contextMenu != null) contextMenu.dismiss();
            action.run();
        });
        list.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Draw our own taskbar only if the always-on service isn't there to do it. */
    private void ensureTaskbar() {
        if (CornerService.running()) {
            dropOwnTaskbar();
            CornerService.poke();
            return;
        }
        if (Settings.canDrawOverlays(this)) {
            if (ownTaskbar == null) {
                ownTaskbar = new TaskbarHost(
                        createWindowContext(getDisplay(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null),
                        getDisplay().getDisplayId(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                ownTaskbar.show();
            }
        } else if (inlineBar == null) {
            attachInline();
        }
    }

    private void dropOwnTaskbar() {
        if (ownTaskbar != null) { ownTaskbar.destroy(); ownTaskbar = null; }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // After the TV reconnects, Android can move this same desktop onto the new TV display instead of creating
        // a new one, so onCreate doesn't run again; the disconnect switched the session off, which would leave
        // the desktop with no taskbar. Showing on the TV means the desktop is in use: switch it back on.
        if (!Session.on(this) && !Session.off(this) && getDisplay() != null
                && getDisplay().getDisplayId() != android.view.Display.DEFAULT_DISPLAY) Session.start(this);
        // the desktop is singleInstance: reopening it from the phone doesn't run onCreate again
        if (getDisplay() != null) Shell.setUpDisplay(this, getDisplay().getDisplayId());
        ensureTaskbar();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (getWindow().getInsetsController() != null) {
            getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        }
    }

    private void closeMenus() {
        if (ownTaskbar != null) ownTaskbar.closeMenu(true);
        CornerService.closeMenus();
        if (inlineMenu != null) {
            final View v = inlineMenu;
            inlineMenu = null;
            desk.popOut(v, () -> root.removeView(v));
        }
    }

    // ------------------------------------------------------------------ inline mode (no permissions at all)

    private void attachInline() {
        inlineBar = desk.taskbar(desk.loadApps(), this::toggleInlineMenu);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = desk.dp(12);
        root.addView(inlineBar, lp);
        desk.riseIn(inlineBar, 250);

        TextView hint = desk.text("Tip: on the phone, open realDeX and allow \"Display over other apps\" so the taskbar stays on top of apps.",
                13, Desk.TEXT_DIM);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hl.topMargin = desk.dp(24);
        root.addView(hint, hl);
    }

    private void toggleInlineMenu() {
        if (inlineMenu != null) { closeMenus(); return; }
        inlineMenu = desk.startMenu(desk.loadApps(), this::closeMenus);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(desk.dp(760), desk.dp(540),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = desk.dp(84);
        root.addView(inlineMenu, lp);
        desk.popIn(inlineMenu);
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onBackPressed() {
        closeMenus();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (glance != null) glance.stop();
        DesktopIcons.prefs(this).unregisterOnSharedPreferenceChangeListener(iconsChanged);
        Shell.unlisten(shellChanged);
        dropOwnTaskbar();
        super.onDestroy();
    }
}
