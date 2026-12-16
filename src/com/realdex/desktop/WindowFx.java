package com.realdex.desktop;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Window animations on the TV. Android doesn't let one app animate another app's window, so realDeX
 * draws a stand-in: a card in your theme colors with the app's icon, moving the way the window does,
 * in a click-through layer above everything.
 */
final class WindowFx {

    private final Context ctx;
    private final WindowManager wm;
    private final Desk desk;
    private final int type;

    WindowFx(Context windowContext, int displayId, int type) {
        this.ctx = windowContext;
        this.wm = windowContext.getSystemService(WindowManager.class);
        this.desk = new Desk(windowContext, displayId);
        this.type = type;
    }

    /** The window drops down into its taskbar icon. */
    void minimize(Drawable icon, Rect from, Rect to) {
        Stage s = stage(icon, from, to);
        if (s == null) return;
        s.card.setAlpha(1f);
        s.card.animate().translationX(to.left).translationY(to.top)
                .scaleX(to.width() / (float) s.w).scaleY(to.height() / (float) s.h).alpha(0.2f)
                .setDuration(340).setInterpolator(Desk.EASE_IN_OUT).start();
        s.icon.animate().translationX(to.left).translationY(to.top)
                .scaleX(to.width() / (float) s.iconSize).scaleY(to.height() / (float) s.iconSize)
                .setDuration(340).setInterpolator(Desk.EASE_IN_OUT)
                .withEndAction(() -> s.layer.animate().alpha(0f).setDuration(120).withEndAction(s.remove).start())
                .start();
    }

    /** The window stretches to fill the screen (maximize) or shrinks back into a window (restore). */
    void morph(Drawable icon, Rect from, Rect to) {
        Stage s = stage(icon, from, to);
        if (s == null) return;
        s.card.setAlpha(1f);
        s.card.animate().translationX(to.left).translationY(to.top)
                .scaleX(to.width() / (float) s.w).scaleY(to.height() / (float) s.h)
                .setDuration(300).setInterpolator(Desk.EASE_OUT).start();
        s.icon.animate().translationX(to.centerX() - s.iconSize / 2f).translationY(to.centerY() - s.iconSize / 2f)
                .setDuration(300).setInterpolator(Desk.EASE_OUT)
                .withEndAction(() -> s.layer.animate().alpha(0f).setStartDelay(60).setDuration(220).withEndAction(s.remove).start())
                .start();
    }

    /** The window shrinks a little and fades out where it was. */
    void close(Drawable icon, Rect from) {
        Rect to = new Rect(from);
        to.inset(from.width() / 10, from.height() / 10);
        Stage s = stage(icon, from, to);
        if (s == null) return;
        s.card.setAlpha(1f);
        s.card.animate().translationX(to.left).translationY(to.top)
                .scaleX(to.width() / (float) s.w).scaleY(to.height() / (float) s.h).alpha(0f)
                .setDuration(220).setInterpolator(Desk.EASE_IN).start();
        s.icon.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(220).setInterpolator(Desk.EASE_IN)
                .withEndAction(s.remove).start();
    }

    // ------------------------------------------------------------------ the stand-in

    private static final class Stage {
        FrameLayout layer;
        View card;
        ImageView icon;
        int w, h, iconSize;
        Runnable remove;
    }

    /** A full-screen layer with the card laid out at the bigger of the two rects, placed over "from". */
    private Stage stage(Drawable icon, Rect from, Rect to) {
        if (wm == null || from.isEmpty()) return null;
        Stage s = new Stage();
        s.w = Math.max(from.width(), to.width());
        s.h = Math.max(from.height(), to.height());
        s.iconSize = desk.dp(84);
        s.layer = new FrameLayout(ctx);

        s.card = new View(ctx);
        s.card.setBackground(Desk.round(Desk.SURFACE_HIGH | 0xFF000000, desk.dp(16)));
        s.card.setElevation(desk.dp(16));
        s.layer.addView(s.card, new FrameLayout.LayoutParams(s.w, s.h));
        s.card.setPivotX(0);
        s.card.setPivotY(0);
        s.card.setTranslationX(from.left);
        s.card.setTranslationY(from.top);
        s.card.setScaleX(from.width() / (float) s.w);
        s.card.setScaleY(from.height() / (float) s.h);

        s.icon = new ImageView(ctx);
        s.icon.setImageDrawable(icon);
        s.icon.setElevation(desk.dp(17));
        s.layer.addView(s.icon, new FrameLayout.LayoutParams(s.iconSize, s.iconSize));
        s.icon.setPivotX(0);
        s.icon.setPivotY(0);
        s.icon.setTranslationX(from.centerX() - s.iconSize / 2f);
        s.icon.setTranslationY(from.centerY() - s.iconSize / 2f);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.setFitInsetsTypes(0);
        lp.windowAnimations = 0;
        lp.setTitle("realDeX window fx");
        try { wm.addView(s.layer, lp); } catch (Exception e) { return null; }
        final FrameLayout layer = s.layer;
        s.remove = () -> { try { wm.removeView(layer); } catch (Exception ignored) { } };
        layer.postDelayed(s.remove, 2000);   // never leave it behind
        return s;
    }
}
