package com.realdex.desktop;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Rounded corners for floating windows on the TV.
 *
 * Android draws freeform windows here with square corners and no way to change that. So this service
 * (an accessibility service, the only kind of app allowed to see where other apps' windows are) keeps a
 * see-through layer over the TV and paints the wallpaper into the four corners of each floating window.
 * Where another window sits under or over a corner we leave it alone, since we can't fake those pixels.
 */
public class CornerService extends AccessibilityService {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SparseArray<CornerView> views = new SparseArray<>();
    private final SparseArray<WindowBar> bars = new SparseArray<>();
    private final SparseArray<TaskbarHost> taskbars = new SparseArray<>();
    private final SparseArray<Long> lastRelaunch = new SparseArray<>();
    private final SparseArray<WindowFx> fxs = new SparseArray<>();
    private final SparseArray<java.util.Map<Integer, Tracked>> tracked = new SparseArray<>();
    private final java.util.Set<String> minimized = new java.util.HashSet<>();
    private final java.util.Map<Integer, String> pkgCache = new java.util.HashMap<>();

    /** What we last saw of an app window on the TV. */
    private static final class Tracked {
        final String pkg;
        final Rect bounds;
        final boolean full;
        Tracked(String pkg, Rect bounds, boolean full) { this.pkg = pkg; this.bounds = bounds; this.full = full; }
    }

    private static CornerService instance;

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener themeListener =
            (p, key) -> themeChanged();

    /** New look (settings changed, or the phone's wallpaper colors changed): rebuild what's on the TV. */
    private void themeChanged() {
        Desk.loadTheme(this);
        for (int i = 0; i < views.size(); i++) views.valueAt(i).themeChanged();
        for (int i = 0; i < taskbars.size(); i++) taskbars.valueAt(i).destroy();
        taskbars.clear();
        for (int i = 0; i < bars.size(); i++) bars.valueAt(i).hide();
        bars.clear();
        DesktopActivity.themeChanged();
        refresh();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        handler.post(this::themeChanged);   // Material You colors come with a configuration change
    }

    /** The service is connected (so it owns the taskbar). */
    static boolean running() { return instance != null; }

    /** Look at the TV again now (e.g. the desktop just opened). */
    static void poke() {
        CornerService s = instance;
        if (s != null) s.handler.post(s.refresh);
    }

    /** Rebuild the taskbar (e.g. after installing apps). */
    static void refreshTaskbars() {
        CornerService s = instance;
        if (s != null) s.handler.post(s::themeChanged);
    }

    /** Lock the phone (Control Centre). */
    static void lockPhone() {
        CornerService s = instance;
        if (s != null) s.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    static void closeMenus() {
        CornerService s = instance;
        if (s == null) return;
        for (int i = 0; i < s.taskbars.size(); i++) s.taskbars.valueAt(i).closeMenu(true);
    }
    private DisplayManager.DisplayListener displayListener;
    private final Runnable refresh = this::refresh;

    @Override
    protected void onServiceConnected() {
        instance = this;
        Desk.loadTheme(this);
        Theme.prefs(this).registerOnSharedPreferenceChangeListener(themeListener);
        DisplayManager dm = getSystemService(DisplayManager.class);
        displayListener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayChanged(int id) { }
            @Override public void onDisplayRemoved(int id) {
                // casting stopped: don't leave the mouse and keyboard stuck on a TV that's gone
                Shell.inputBackToPhone(CornerService.this);
                Session.stop(CornerService.this);
                TaskbarHost t = taskbars.get(id);
                if (t != null) { t.destroy(); taskbars.remove(id); }
            }
        };
        dm.registerDisplayListener(displayListener, handler);
        refresh();
        DesktopActivity.serviceChanged();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        handler.removeCallbacks(refresh);
        handler.postDelayed(refresh, 16);
    }

    @Override
    public void onInterrupt() { }

    // ------------------------------------------------------------------ Win / Meta key alone = Start menu

    private boolean metaAlone, metaHeldFired;
    private final Runnable metaHold = () -> {
        // Win held on its own: the assistant (Gemini), like holding the power/home button on the phone
        if (!metaAlone) return;
        metaHeldFired = true;
        openAssistant();
    };

    /**
     * Sees hardware keys before apps and the system do. The Win/Meta key itself is kept away from Android
     * (otherwise ColorOS opens the assistant on every press): a tap opens/closes the Start menu, a hold opens
     * the assistant. Win+something still reaches apps as a shortcut (the Meta state rides on the other key).
     */
    @Override
    protected boolean onKeyEvent(android.view.KeyEvent e) {
        if (!Session.on(this) || taskbars.size() == 0) return false;   // desktop not in use: leave keys alone
        int code = e.getKeyCode();
        boolean meta = code == android.view.KeyEvent.KEYCODE_META_LEFT || code == android.view.KeyEvent.KEYCODE_META_RIGHT;
        if (meta) {
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) {
                    metaAlone = true;
                    metaHeldFired = false;
                    handler.removeCallbacks(metaHold);
                    handler.postDelayed(metaHold, 500);
                }
            } else if (e.getAction() == android.view.KeyEvent.ACTION_UP) {
                handler.removeCallbacks(metaHold);
                if (metaAlone && !metaHeldFired) {
                    final TaskbarHost tb = taskbars.valueAt(0);
                    handler.post(tb::toggleMenu);
                }
                metaAlone = false;
            }
            return true;   // Android never sees the Win key itself
        }
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && metaAlone) {
            metaAlone = false;   // Win+key: a shortcut, not Start or the assistant
            handler.removeCallbacks(metaHold);
        }
        return false;
    }

    private void openAssistant() {
        closeMenus();
        int display = taskbars.size() > 0 ? taskbars.keyAt(0) : Display.DEFAULT_DISPLAY;
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_ASSIST)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
        o.setLaunchDisplayId(display);
        try {
            startActivity(i, o.toBundle());
        } catch (Exception e) {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK), o.toBundle());
            } catch (Exception ignored) { }
        }
    }

    /** realDeX switched off: take everything off the TV. */
    private void clearAll() {
        for (int i = 0; i < taskbars.size(); i++) taskbars.valueAt(i).destroy();
        taskbars.clear();
        for (int i = 0; i < bars.size(); i++) bars.valueAt(i).hide();
        bars.clear();
        for (int i = 0; i < views.size(); i++) detach(views.valueAt(i));
        views.clear();
        tracked.clear();
        minimized.clear();
    }

    private void refresh() {
        if (Session.off(this)) { clearAll(); return; }
        SparseArray<List<AccessibilityWindowInfo>> all;
        try {
            all = getWindowsOnAllDisplays();
        } catch (Exception e) {
            return;
        }
        DisplayManager dm = getSystemService(DisplayManager.class);
        List<Integer> seen = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            int displayId = all.keyAt(i);
            if (displayId == Display.DEFAULT_DISPLAY) continue;   // only the TV
            Display d = dm.getDisplay(displayId);
            if (d == null) continue;
            seen.add(displayId);
            CornerView v = views.get(displayId);
            if (v == null) {
                v = attach(d);
                if (v == null) continue;
                views.put(displayId, v);
            }
            v.update(all.valueAt(i));
            if (fxs.get(displayId) == null) {
                fxs.put(displayId, new WindowFx(v.getContext(), displayId, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY));
            }
            trackWindows(displayId, all.valueAt(i), d);

            // taskbar + Start menu live here, so they survive the desktop activity being killed
            TaskbarHost tb = taskbars.get(displayId);
            if (Session.on(this)) {
                if (tb == null) {
                    tb = new TaskbarHost(v.getContext(), displayId, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
                    taskbars.put(displayId, tb);
                }
                tb.show();
                relaunchDesktopIfGone(all.valueAt(i), displayId);
                scheduleRunningUpdate(displayId);
            } else if (tb != null) {
                tb.destroy();
                taskbars.remove(displayId);
            }

            WindowBar bar = bars.get(displayId);
            if (bar == null) {
                bar = new WindowBar(v.getContext(), displayId);
                bars.put(displayId, bar);
            }
            AccessibilityWindowInfo max = maximizedApp(all.valueAt(i), d);
            String pkg = null;
            if (max != null) {
                android.view.accessibility.AccessibilityNodeInfo root = max.getRoot();
                if (root != null && root.getPackageName() != null) pkg = root.getPackageName().toString();
                if (getPackageName().equals(pkg)) pkg = null;
            }
            bar.show(pkg, max != null ? max.getTitle() : null);
        }
        for (int i = taskbars.size() - 1; i >= 0; i--) {
            if (!seen.contains(taskbars.keyAt(i))) {
                taskbars.valueAt(i).destroy();
                taskbars.removeAt(i);
            }
        }
        for (int i = bars.size() - 1; i >= 0; i--) {
            if (!seen.contains(bars.keyAt(i))) {
                bars.valueAt(i).hide();
                bars.removeAt(i);
            }
        }
        for (int i = views.size() - 1; i >= 0; i--) {
            if (!seen.contains(views.keyAt(i))) {
                detach(views.valueAt(i));
                views.removeAt(i);
            }
        }
    }

    // ------------------------------------------------------------------ window animations

    private static boolean nearlyFull(Rect r, Rect screen) {
        Rect hit = new Rect(r);
        if (!hit.intersect(screen)) return false;
        return hit.width() >= screen.width() * 0.95f && hit.height() >= screen.height() * 0.9f;
    }

    private String packageOf(AccessibilityWindowInfo wi) {
        String cached = pkgCache.get(wi.getId());
        if (cached != null) return cached;
        android.view.accessibility.AccessibilityNodeInfo root = wi.getRoot();
        String pkg = root != null && root.getPackageName() != null ? root.getPackageName().toString() : null;
        if (pkg != null) pkgCache.put(wi.getId(), pkg);
        return pkg;
    }

    private android.graphics.drawable.Drawable iconOf(int displayId, String pkg) {
        TaskbarHost tb = taskbars.get(displayId);
        if (tb != null) return tb.iconFor(pkg);
        try { return Theme.icon(this, getPackageManager().getApplicationIcon(pkg)); } catch (Exception e) { return null; }
    }

    private Rect taskbarTarget(int displayId, String pkg, Rect screen) {
        TaskbarHost tb = taskbars.get(displayId);
        Rect r = tb != null ? tb.iconRect(pkg) : null;
        if (r != null) return r;
        int s = (int) (screen.width() * 0.025f);
        return new Rect(screen.centerX() - s, screen.bottom - 3 * s, screen.centerX() + s, screen.bottom - s);
    }

    /**
     * Compares the app windows on the TV with last time and animates what changed:
     * maximize / restore (a window flips between floating and full screen), minimize / close (a window
     * disappears), and coming back from the taskbar (a minimized app reappears).
     */
    private void trackWindows(int displayId, List<AccessibilityWindowInfo> windows, Display d) {
        android.graphics.Point size = new android.graphics.Point();
        d.getRealSize(size);
        Rect screen = new Rect(0, 0, size.x, size.y);
        java.util.Map<Integer, Tracked> prev = tracked.get(displayId);
        if (prev == null) prev = new java.util.HashMap<>();
        java.util.Map<Integer, Tracked> now = new java.util.HashMap<>();
        WindowFx fx = fxs.get(displayId);
        boolean animate = Session.on(this) && fx != null;

        for (AccessibilityWindowInfo wi : windows) {
            if (wi.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            String pkg = packageOf(wi);
            if (pkg == null || pkg.equals(getPackageName())) continue;
            Rect r = new Rect();
            wi.getBoundsInScreen(r);
            if (r.isEmpty()) continue;
            Tracked t = new Tracked(pkg, r, nearlyFull(r, screen));
            now.put(wi.getId(), t);
            Tracked old = prev.get(wi.getId());
            if (old != null && old.full != t.full && animate) {
                fx.morph(iconOf(displayId, pkg), old.full ? screen : old.bounds, t.full ? screen : t.bounds);
            } else if (old == null && minimized.remove(pkg) && animate && !hasPkg(prev, pkg)) {
                // back from the taskbar: grow out of its icon
                fx.morph(iconOf(displayId, pkg), taskbarTarget(displayId, pkg, screen), t.full ? screen : t.bounds);
            }
        }
        for (java.util.Map.Entry<Integer, Tracked> e : prev.entrySet()) {
            if (now.containsKey(e.getKey())) continue;
            pkgCache.remove(e.getKey());
            final Tracked gone = e.getValue();
            if (hasPkg(now, gone.pkg) || !animate) continue;   // same app, new screen inside it: not a minimize
            handler.postDelayed(() -> vanished(displayId, gone, screen), 150);
        }
        tracked.put(displayId, now);
    }

    private static boolean hasPkg(java.util.Map<Integer, Tracked> m, String pkg) {
        for (Tracked t : m.values()) if (t.pkg.equals(pkg)) return true;
        return false;
    }

    /** A window disappeared: minimized (its task is still there) or closed (gone). */
    private void vanished(int displayId, Tracked gone, Rect screen) {
        java.util.Map<Integer, Tracked> cur = tracked.get(displayId);
        if (cur != null && hasPkg(cur, gone.pkg)) return;   // it came right back (switching screens)
        final WindowFx fx = fxs.get(displayId);
        if (fx == null) return;
        final android.graphics.drawable.Drawable icon = iconOf(displayId, gone.pkg);
        final Rect from = gone.full ? screen : gone.bounds;
        if (Shell.ready(this)) {
            Shell.hasTaskAsync(gone.pkg, displayId, has -> {
                if (has) {
                    minimized.add(gone.pkg);
                    fx.minimize(icon, from, taskbarTarget(displayId, gone.pkg, screen));
                } else {
                    fx.close(icon, from);
                }
            });
        } else {
            minimized.add(gone.pkg);
            fx.minimize(icon, from, taskbarTarget(displayId, gone.pkg, screen));
        }
    }

    // ------------------------------------------------------------------ running apps on the taskbar

    private final SparseArray<Runnable> runningJobs = new SparseArray<>();

    private void scheduleRunningUpdate(final int displayId) {
        Runnable old = runningJobs.get(displayId);
        if (old != null) handler.removeCallbacks(old);
        Runnable job = () -> updateRunning(displayId);
        runningJobs.put(displayId, job);
        handler.postDelayed(job, 400);
    }

    private void updateRunning(final int displayId) {
        final TaskbarHost tb = taskbars.get(displayId);
        if (tb == null) return;
        java.util.Map<Integer, Tracked> cur = tracked.get(displayId);
        // the window in front: the top app window we can see
        String front = null;
        List<AccessibilityWindowInfo> ws = null;
        try { ws = getWindowsOnAllDisplays().get(displayId); } catch (Exception ignored) { }
        int top = -1;
        if (ws != null) for (AccessibilityWindowInfo wi : ws) {
            if (wi.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || wi.getLayer() < top) continue;
            String p = packageOf(wi);
            if (p == null || p.equals(getPackageName())) continue;
            top = wi.getLayer();
            front = p;
        }
        final String active = front;
        if (Shell.ready(this)) {
            Shell.listAppsAsync(displayId, list -> {
                if (list == null) return;
                list.remove(getPackageName());
                tb.setRunning(list, active);
            });
        } else {
            List<String> list = new ArrayList<>();
            if (cur != null) for (Tracked t : cur.values()) if (!list.contains(t.pkg)) list.add(t.pkg);
            for (String m : minimized) if (!list.contains(m)) list.add(m);
            tb.setRunning(list, active);
        }
    }

    /**
     * The app filling the whole TV (a maximized window), if any. The desktop hidden behind it isn't listed
     * (Android only reports visible windows), so just take the top app window; the caller skips realDeX itself.
     */
    private static AccessibilityWindowInfo maximizedApp(List<AccessibilityWindowInfo> windows, Display d) {
        android.graphics.Point size = new android.graphics.Point();
        d.getRealSize(size);
        Rect screen = new Rect(0, 0, size.x, size.y);
        AccessibilityWindowInfo top = null;
        for (AccessibilityWindowInfo wi : windows) {
            if (wi.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            if (top == null || wi.getLayer() > top.getLayer()) top = wi;
        }
        if (top == null) return null;
        Rect r = new Rect();
        top.getBoundsInScreen(r);
        // maximized windows sometimes sit a few pixels short of (or past) the screen edges
        Rect hit = new Rect(r);
        if (!hit.intersect(screen)) return null;
        boolean nearlyAll = hit.width() >= screen.width() * 0.95f && hit.height() >= screen.height() * 0.9f;
        return nearlyAll ? top : null;
    }

    /**
     * If ColorOS killed the desktop (no app windows left on the TV, so it just mirrors the phone),
     * open it again. At most every few seconds, and only while you're using the desktop.
     */
    private void relaunchDesktopIfGone(List<AccessibilityWindowInfo> windows, int displayId) {
        // still alive (just hidden behind apps, or an app is mid-launch): leave it alone
        if (DesktopActivity.alive()) return;
        if (!noAppWindows(windows)) return;
        // an app that's opening can leave the screen empty for a moment: only act if it stays empty
        handler.postDelayed(() -> confirmRelaunch(displayId), 1500);
    }

    private static boolean noAppWindows(List<AccessibilityWindowInfo> windows) {
        for (AccessibilityWindowInfo wi : windows) {
            if (wi.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) return false;
        }
        return true;
    }

    private void confirmRelaunch(int displayId) {
        if (DesktopActivity.alive() || !Session.on(this)) return;
        List<AccessibilityWindowInfo> now;
        try { now = getWindowsOnAllDisplays().get(displayId); } catch (Exception e) { return; }
        if (now == null || !noAppWindows(now)) return;
        reallyRelaunch(displayId);
    }

    private void reallyRelaunch(int displayId) {
        long now = android.os.SystemClock.uptimeMillis();
        Long last = lastRelaunch.get(displayId);
        if (last != null && now - last < 4000) return;
        lastRelaunch.put(displayId, now);
        android.content.Intent i = new android.content.Intent(this, DesktopActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
        o.setLaunchDisplayId(displayId);
        try { startActivity(i, o.toBundle()); } catch (Exception ignored) { }
    }

    private CornerView attach(Display d) {
        try {
            Context wc = createDisplayContext(d)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null);
            CornerView v = new CornerView(wc);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.setFitInsetsTypes(0);
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setTitle("realDeX corners");
            wc.getSystemService(WindowManager.class).addView(v, lp);
            return v;
        } catch (Exception e) {
            return null;
        }
    }

    private void detach(CornerView v) {
        try { v.getContext().getSystemService(WindowManager.class).removeView(v); } catch (Exception ignored) { }
    }

    @Override
    public void onDestroy() {
        instance = null;
        Theme.prefs(this).unregisterOnSharedPreferenceChangeListener(themeListener);
        DesktopActivity.serviceChanged();
        for (int i = 0; i < taskbars.size(); i++) taskbars.valueAt(i).destroy();
        taskbars.clear();
        if (displayListener != null) getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener);
        for (int i = 0; i < bars.size(); i++) bars.valueAt(i).hide();
        bars.clear();
        for (int i = 0; i < views.size(); i++) detach(views.valueAt(i));
        views.clear();
        super.onDestroy();
    }

    /** Full-screen, click-through layer that paints wallpaper into window corners. */
    static final class CornerView extends View {
        private GradientDrawable wallpaper = Desk.wallpaper();

        void themeChanged() {
            wallpaper = Desk.wallpaper();
            invalidate();
        }
        private final Path mask = new Path();
        private final float radius;

        CornerView(Context c) {
            super(c);
            radius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14, c.getResources().getDisplayMetrics());
        }

        void update(List<AccessibilityWindowInfo> windows) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) { post(() -> invalidate()); }
            Rect screen = new Rect(0, 0, Math.max(w, 1), Math.max(h, 1));

            // The desktop is the lowest full-screen app window: it *is* the wallpaper, so it hides nothing.
            AccessibilityWindowInfo desktop = null;
            for (AccessibilityWindowInfo wi : windows) {
                if (wi.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                Rect r = new Rect();
                wi.getBoundsInScreen(r);
                if (r.contains(screen) && (desktop == null || wi.getLayer() < desktop.getLayer())) desktop = wi;
            }

            List<Rect> floating = new ArrayList<>();
            List<Rect> others = new ArrayList<>();
            for (AccessibilityWindowInfo wi : windows) {
                if (wi == desktop || wi.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                Rect r = new Rect();
                wi.getBoundsInScreen(r);
                if (r.isEmpty()) continue;
                others.add(r);
                if (wi.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && !r.contains(screen)) floating.add(r);
            }

            mask.reset();
            for (Rect r : floating) {
                Path corners = new Path();
                corners.addRect(new RectF(r), Path.Direction.CW);
                Path rounded = new Path();
                rounded.addRoundRect(new RectF(r), radius, radius, Path.Direction.CW);
                corners.op(rounded, Path.Op.DIFFERENCE);
                for (Rect o : others) {
                    // skip the window itself and anything inside it, like its own title bar
                    // (Android puts the caption in a separate little window on top)
                    if (o == r || r.contains(o)) continue;
                    Path p = new Path();
                    p.addRect(new RectF(o), Path.Direction.CW);
                    corners.op(p, Path.Op.DIFFERENCE);
                }
                mask.op(corners, Path.Op.UNION);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (mask.isEmpty()) return;
            c.save();
            c.clipPath(mask);
            // same frame of the live wallpaper as the desktop behind
            Theme.paintWallpaper(c, getWidth(), getHeight(), android.os.SystemClock.uptimeMillis(), wallpaper);
            c.restore();
            postInvalidateDelayed(Theme.WALLPAPER_FRAME_MS);
        }
    }
}
