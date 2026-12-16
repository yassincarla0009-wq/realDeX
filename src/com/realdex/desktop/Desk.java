package com.realdex.desktop;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The desktop's building blocks: app list, taskbar, Start menu, and launching apps onto the TV. */
final class Desk {

    // Material You colours: the phone's palette or the built-in purple (see Theme). Updated by Theme.apply().
    static int SURFACE, SURFACE_HIGH, PRIMARY, ON_PRIMARY, TEXT, TEXT_DIM;

    static void loadTheme(Context c) {
        Theme.apply(c);
        SURFACE = Theme.surface;
        SURFACE_HIGH = Theme.surfaceHigh;
        PRIMARY = Theme.primary;
        ON_PRIMARY = Theme.onPrimary;
        TEXT = Theme.text;
        TEXT_DIM = Theme.textDim;
    }

    static final class App {
        String label;
        ComponentName component;
        Drawable icon;
    }

    final Context ctx;
    final int displayId;

    Desk(Context ctx, int displayId) {
        this.ctx = ctx;
        this.displayId = displayId;
        loadTheme(ctx);
    }

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    // ------------------------------------------------------------------ apps

    List<App> loadApps() {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = pm.queryIntentActivities(main, 0);
        List<App> apps = new ArrayList<>();
        for (ResolveInfo ri : found) {
            if (ri.activityInfo == null || ctx.getPackageName().equals(ri.activityInfo.packageName)) continue;
            App a = new App();
            a.label = String.valueOf(ri.loadLabel(pm));
            a.component = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
            a.icon = Theme.icon(ctx, ri.loadIcon(pm));
            apps.add(a);
        }
        final Collator c = Collator.getInstance(Locale.getDefault());
        Collections.sort(apps, (x, y) -> c.compare(x.label, y.label));
        return apps;
    }

    /** A few favourites for the taskbar: these if installed, then the first apps alphabetically. */
    List<App> pinned(List<App> all) {
        String[] want = {
                "com.android.chrome", "com.google.android.youtube", "com.whatsapp", "com.spotify.music",
                "com.coloros.filemanager", "com.google.android.documentsui", "com.android.settings"
        };
        List<App> out = new ArrayList<>();
        for (String pkg : want) {
            for (App a : all) {
                if (a.component.getPackageName().equals(pkg)) { out.add(a); break; }
            }
            if (out.size() == 6) return out;
        }
        for (App a : all) {
            if (out.size() == 6) break;
            if (!out.contains(a)) out.add(a);
        }
        return out;
    }

    /** Opens an app on the TV, in a window in the middle of the screen. */
    void launch(App a) { launch(a, null); }

    /** Opens an app on the TV in a floating window, animating out of the icon you clicked (from may be null). */
    void launch(App a, View from) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(a.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        Rect r = windowBounds();
        launchAnimation(a, from, r);
        try {
            ctx.startActivity(i, freeformOptions(r, from));
        } catch (Exception e) {
            Toast.makeText(ctx, "Couldn't open " + a.label + " on the TV: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        // An app that was already open keeps its old (often phone-shaped) window. With Stellar, fix that.
        Shell.resizeIfPhoneShaped(a.component.getPackageName(), displayId, r);
    }

    /** Launch options for a floating window on the TV with these bounds. */
    android.os.Bundle freeformOptions(Rect bounds) { return freeformOptions(bounds, null); }

    android.os.Bundle freeformOptions(Rect bounds, View from) {
        // Android's own "grow out of the icon" window animation, where the phone honors it
        ActivityOptions o = from != null && from.isAttachedToWindow()
                ? ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight())
                : ActivityOptions.makeBasic();
        o.setLaunchDisplayId(displayId);
        o.setLaunchBounds(bounds);
        android.os.Bundle b = o.toBundle();
        // Ask for a floating (freeform) window. There's no public API for it, but the option is just a
        // bundle key next to launchDisplayId, so take that key's prefix and add "windowingMode" = 5.
        String prefix = "android.activity.";
        for (String k : b.keySet()) {
            if (k.endsWith("launchDisplayId")) prefix = k.substring(0, k.length() - "launchDisplayId".length());
        }
        b.putInt(prefix + "windowingMode", 5 /* WINDOWING_MODE_FREEFORM */);
        return b;
    }

    // ------------------------------------------------------------------ dragging apps onto the desktop

    static final String DRAG_LABEL = "realdex-app";

    /** Pick up an app (it stays in the Start menu); the desktop accepts the drop. */
    void startAppDrag(View from, App a) {
        android.content.ClipData data = new android.content.ClipData(DRAG_LABEL, new String[]{"text/plain"},
                new android.content.ClipData.Item(a.component.getPackageName()));
        final Drawable icon = a.icon;
        final int size = dp(64);
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(from) {
            @Override public void onProvideShadowMetrics(android.graphics.Point s, android.graphics.Point touch) {
                s.set(size, size);
                touch.set(size / 2, size / 2);
            }
            @Override public void onDrawShadow(Canvas c) {
                Drawable d = icon.getConstantState() != null ? icon.getConstantState().newDrawable().mutate() : icon;
                d.setBounds(0, 0, size, size);
                d.setAlpha(235);
                d.draw(c);
            }
        };
        from.startDragAndDrop(data, shadow, null, View.DRAG_FLAG_GLOBAL);
    }

    /** Right-click on an app in the Start menu. */
    void desktopMenu(View anchor, final App a) {
        final String pkg = a.component.getPackageName();
        final boolean on = DesktopIcons.list(ctx).contains(pkg);
        TextView item = text(on ? "Remove from desktop" : "Add to desktop", 14, TEXT);
        item.setPadding(dp(16), dp(11), dp(16), dp(11));
        item.setBackground(glass(dp(16)));
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(item,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        pw.setElevation(dp(10));
        pw.setAnimationStyle(0);
        item.setOnClickListener(v -> {
            pw.dismiss();
            if (on) DesktopIcons.toggle(ctx, pkg); else DesktopIcons.addAt(ctx, pkg, -1);
            Toast.makeText(ctx, (on ? "Removed from desktop: " : "Added to desktop: ") + a.label, Toast.LENGTH_SHORT).show();
        });
        pw.showAsDropDown(anchor, dp(24), -dp(40));
    }

    // ------------------------------------------------------------------ app launch animation

    /** Window type for realDeX's own overlay windows on the TV (the owner sets it). */
    int overlayType = android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

    /**
     * The app's icon lifts out of the taskbar / Start menu, becomes a window-shaped card in your colors and
     * flies to where the app's window will appear, then fades as the real window shows up. Drawn by realDeX
     * in a click-through layer on the TV, so it works whatever Android does with the window itself.
     */
    void launchAnimation(App a, View from, Rect to) {
        final android.view.WindowManager wm = ctx.getSystemService(android.view.WindowManager.class);
        if (wm == null) return;

        // where it starts: the clicked icon, or the middle of the taskbar
        DisplayMetrics m = ctx.getResources().getDisplayMetrics();
        Rect start;
        if (from != null && from.isAttachedToWindow()) {
            int[] loc = new int[2];
            from.getLocationOnScreen(loc);
            start = new Rect(loc[0], loc[1], loc[0] + from.getWidth(), loc[1] + from.getHeight());
        } else {
            int s = dp(46);
            start = new Rect(m.widthPixels / 2 - s / 2, m.heightPixels - dp(60), m.widthPixels / 2 + s / 2, m.heightPixels - dp(14));
        }

        final android.widget.FrameLayout layer = new android.widget.FrameLayout(ctx);
        // the card that becomes the window
        final View card = new View(ctx);
        card.setBackground(round(SURFACE_HIGH | 0xFF000000, dp(16)));
        card.setElevation(dp(16));
        layer.addView(card, new android.widget.FrameLayout.LayoutParams(to.width(), to.height()));
        card.setPivotX(0);
        card.setPivotY(0);
        card.setTranslationX(start.left);
        card.setTranslationY(start.top);
        card.setScaleX(start.width() / (float) to.width());
        card.setScaleY(start.height() / (float) to.height());
        card.setAlpha(0.6f);
        // the icon riding along to the middle of the window
        final int iconSize = dp(84);
        final ImageView icon = new ImageView(ctx);
        icon.setImageDrawable(a.icon != null && a.icon.getConstantState() != null
                ? a.icon.getConstantState().newDrawable(ctx.getResources()) : a.icon);
        icon.setElevation(dp(17));
        layer.addView(icon, new android.widget.FrameLayout.LayoutParams(iconSize, iconSize));
        icon.setPivotX(0);
        icon.setPivotY(0);
        icon.setTranslationX(start.left);
        icon.setTranslationY(start.top);
        icon.setScaleX(start.width() / (float) iconSize);
        icon.setScaleY(start.height() / (float) iconSize);

        android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.setFitInsetsTypes(0);
        lp.windowAnimations = 0;
        lp.setTitle("realDeX launch");
        try { wm.addView(layer, lp); } catch (Exception e) { return; }

        final Runnable remove = () -> { try { wm.removeView(layer); } catch (Exception ignored) { } };
        // 1) a little hop out of the taskbar, 2) grow into the window, 3) fade away under the real window
        icon.animate().translationY(start.top - dp(18)).setDuration(110).setInterpolator(EASE_OUT).withEndAction(() -> {
            icon.animate().translationX(to.centerX() - iconSize / 2f).translationY(to.centerY() - iconSize / 2f)
                    .scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(EASE_OUT).start();
            card.animate().translationX(to.left).translationY(to.top).scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(380).setInterpolator(EASE_OUT).withEndAction(() ->
                            layer.animate().alpha(0f).setStartDelay(260).setDuration(240).withEndAction(remove).start()
                    ).start();
        }).start();
        // safety net: never leave the layer behind
        layer.postDelayed(remove, 2500);
    }

    // ------------------------------------------------------------------ animations

    static final android.view.animation.Interpolator EASE_OUT = new android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    static final android.view.animation.Interpolator EASE_IN = new android.view.animation.PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
    static final android.view.animation.Interpolator EASE_IN_OUT = new android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f);

    /** Grow and fade in from the bottom edge (Start menu). */
    void popIn(final View v) {
        v.setAlpha(0f);
        v.setScaleX(0.92f);
        v.setScaleY(0.92f);
        v.setTranslationY(dp(28));
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                view.setPivotX((r - l) / 2f);
                view.setPivotY(b - t);
                view.removeOnLayoutChangeListener(this);
            }
        });
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setDuration(280).setInterpolator(EASE_OUT).start();
    }

    /** Shrink and fade out, then run end (remove the window). */
    void popOut(View v, Runnable end) {
        v.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(dp(20)).setDuration(160)
                .setInterpolator(EASE_IN).withEndAction(end).start();
    }

    /** Slide up from below the screen (taskbar when the desktop opens). */
    void riseIn(View v, long delay) {
        v.setAlpha(0f);
        v.setTranslationY(dp(90));
        v.animate().alpha(1f).translationY(0).setStartDelay(delay).setDuration(420).setInterpolator(EASE_OUT).start();
    }

    /** Quick squish when you click something. */
    static void bounce(View v) {
        v.animate().cancel();
        v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(70).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start()
        ).start();
    }

    /** Icons grow a little under the mouse. */
    static void hoverGrow(View v, final float scale) {
        v.setOnHoverListener((view, ev) -> {
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_HOVER_ENTER) {
                view.animate().scaleX(scale).scaleY(scale).translationY(-view.getHeight() * 0.06f).setDuration(160).setInterpolator(EASE_OUT).start();
            } else if (a == android.view.MotionEvent.ACTION_HOVER_EXIT) {
                view.animate().scaleX(1f).scaleY(1f).translationY(0).setDuration(200).setInterpolator(EASE_OUT).start();
            }
            return false;
        });
    }

    private static int cascade = 0;

    /** Each new window opens a bit lower and to the right of the last one, like on a PC. */
    Rect windowBounds() {
        DisplayMetrics m = ctx.getResources().getDisplayMetrics();
        int w = m.widthPixels * 62 / 100, h = m.heightPixels * 72 / 100;
        int step = dp(28) * (cascade++ % 5);
        int left = (m.widthPixels - w) / 2 - dp(56) + step, top = dp(40) + step;
        return new Rect(left, top, left + w, top + h);
    }

    /** The desktop wallpaper. The corner rounding paints the same gradient, so it must match. */
    static GradientDrawable wallpaper() {
        return Theme.wallpaperDrawable();
    }

    // ------------------------------------------------------------------ pieces of UI

    /**
     * The "glass" panel look: translucent, a little lighter at the top like light catching it, with a thin
     * bright edge. (This phone has real background blur switched off, so this fakes the feel without it.)
     */
    GradientDrawable glass(float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                (mix(SURFACE_HIGH, TEXT, 0.06f) & 0x00FFFFFF) | 0xE8000000,
                (SURFACE & 0x00FFFFFF) | 0xE0000000});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.max(1, dp(1)), (TEXT & 0x00FFFFFF) | 0x24000000);
        return g;
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** A button background with a hover/press ripple, like Material 3. */
    Drawable clickable(int color, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(color, radiusPx), round(0xFFFFFFFF, radiusPx));
    }

    TextView text(String s, float sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    /** The Start button: a lavender circle with 3 x 3 dots. */
    View startButton(final Runnable onClick) {
        View v = new View(ctx) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
                p.setColor(PRIMARY);
                c.drawCircle(w / 2f, h / 2f, r, p);
                p.setColor(ON_PRIMARY);
                float gap = r * 0.36f, dot = r * 0.11f;
                for (int i = -1; i <= 1; i++)
                    for (int j = -1; j <= 1; j++)
                        c.drawCircle(w / 2f + i * gap, h / 2f + j * gap, dot, p);
            }
        };
        v.setContentDescription("Start");
        v.setOnClickListener(x -> { bounce(x); onClick.run(); });
        hoverGrow(v, 1.1f);
        return v;
    }

    View appButton(final App a, int sizeDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(a.icon);
        iv.setPadding(dp(5), dp(5), dp(5), dp(5));
        iv.setBackground(clickable(0x00000000, dp(14)));
        iv.setContentDescription(a.label);
        iv.setTooltipText(a.label);
        iv.setOnClickListener(x -> { bounce(x); launch(a, x); });
        hoverGrow(iv, 1.18f);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    final List<TextView> clocks = new ArrayList<>();

    void tickClocks() {
        String t = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date());
        for (TextView c : clocks) c.setText(t);
    }

    /** The floating taskbar: Start, pinned apps, clock. */
    View taskbar(List<App> all, Runnable toggleMenu) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(6), dp(16), dp(6));
        bar.setBackground(round(SURFACE, dp(30)));
        bar.setElevation(dp(8));

        View start = startButton(toggleMenu);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(44), dp(44));
        sp.setMarginEnd(dp(8));
        bar.addView(start, sp);

        for (App a : pinned(all)) bar.addView(appButton(a, 46));

        View sep = new View(ctx);
        sep.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(dp(1), dp(26));
        sepLp.setMargins(dp(10), 0, dp(12), 0);
        bar.addView(sep, sepLp);

        TextView clock = text("", 15, TEXT);
        clocks.add(clock);
        bar.addView(clock);
        tickClocks();
        return bar;
    }

    /** The Start menu: search box and every app in a grid. */
    View startMenu(final List<App> all, final Runnable close) {
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(12));
        panel.setBackground(glass(dp(28)));
        panel.setElevation(dp(12));

        final EditText search = new EditText(ctx);
        search.setHint("Search apps");
        search.setHintTextColor(TEXT_DIM);
        search.setTextColor(TEXT);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        search.setPadding(dp(20), dp(12), dp(20), dp(12));
        search.setBackground(round(SURFACE_HIGH, dp(24)));
        panel.addView(search, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("All apps", 13, TEXT_DIM);
        title.setPadding(dp(6), dp(14), 0, dp(6));
        panel.addView(title);

        final List<App> shown = new ArrayList<>(all);
        final GridView grid = new GridView(ctx);
        grid.setNumColumns(6);
        grid.setVerticalSpacing(dp(4));
        grid.setSelector(round(0x22FFFFFF, dp(18)));
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) {
                App a = shown.get(i);
                LinearLayout cell = new LinearLayout(ctx);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(4), dp(8), dp(4), dp(8));
                ImageView iv = new ImageView(ctx);
                iv.setImageDrawable(a.icon);
                cell.addView(iv, new LinearLayout.LayoutParams(dp(48), dp(48)));
                TextView t = text(a.label, 12, TEXT);
                t.setGravity(Gravity.CENTER);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setPadding(0, dp(6), 0, 0);
                cell.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                // mouse: press and drag the app out onto the desktop
                final float[] down = new float[2];
                cell.setOnTouchListener((v, ev) -> {
                    if (!ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) return false;
                    // right-click: add to / remove from the desktop
                    // (handled here, not with a context-click listener: that would make the tile swallow normal
                    //  clicks, so the grid never saw them and apps didn't open)
                    if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                            && (ev.getButtonState() & android.view.MotionEvent.BUTTON_SECONDARY) != 0) {
                        desktopMenu(v, a);
                        return true;
                    }
                    if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { down[0] = ev.getRawX(); down[1] = ev.getRawY(); }
                    else if (ev.getActionMasked() == android.view.MotionEvent.ACTION_MOVE
                            && Math.hypot(ev.getRawX() - down[0], ev.getRawY() - down[1]) > dp(10)) {
                        startAppDrag(iv, a);
                        return true;
                    }
                    return false;
                });
                return cell;
            }
        };
        grid.setAdapter(adapter);
        // icons drift in one after another when the menu opens
        android.view.animation.AnimationSet cellIn = new android.view.animation.AnimationSet(true);
        cellIn.addAnimation(new android.view.animation.AlphaAnimation(0f, 1f));
        cellIn.addAnimation(new android.view.animation.TranslateAnimation(0, 0, dp(18), 0));
        cellIn.setDuration(260);
        cellIn.setInterpolator(EASE_OUT);
        android.view.animation.GridLayoutAnimationController lac =
                new android.view.animation.GridLayoutAnimationController(cellIn, 0.12f, 0.18f);
        lac.setDirection(android.view.animation.GridLayoutAnimationController.DIRECTION_TOP_TO_BOTTOM);
        grid.setLayoutAnimation(lac);
        // touch: long-press, then drag onto the desktop
        grid.setOnItemLongClickListener((p, v, i, id) -> {
            View icon = v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0 ? ((ViewGroup) v).getChildAt(0) : v;
            startAppDrag(icon, shown.get(i));
            return true;
        });
        grid.setOnItemClickListener((p, v, i, id) -> {
            // fly out of the icon itself, not the whole cell
            View icon = v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0 ? ((ViewGroup) v).getChildAt(0) : v;
            launch(shown.get(i), icon);
            close.run();
        });
        panel.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                String q = s.toString().trim().toLowerCase(Locale.getDefault());
                shown.clear();
                for (App a : all) if (q.isEmpty() || a.label.toLowerCase(Locale.getDefault()).contains(q)) shown.add(a);
                adapter.notifyDataSetChanged();
            }
        });
        // Enter opens the first result
        search.setOnEditorActionListener((v, actionId, ev) -> {
            if (!shown.isEmpty()) { launch(shown.get(0)); close.run(); }
            return true;
        });
        return panel;
    }
}
