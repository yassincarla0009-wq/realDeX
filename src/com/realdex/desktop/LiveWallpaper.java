package com.realdex.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.View;

/** The desktop background: the theme gradient with slowly drifting color blobs. */
final class LiveWallpaper extends View {

    private GradientDrawable base = Desk.wallpaper();
    private boolean running;

    LiveWallpaper(Context c) {
        super(c);
    }

    void themeChanged() {
        base = Desk.wallpaper();
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        Theme.paintWallpaper(c, getWidth(), getHeight(), SystemClock.uptimeMillis(), base);
        // hidden behind apps? Android skips drawing anyway; this just keeps the next frame scheduled
        if (running) postInvalidateDelayed(Theme.WALLPAPER_FRAME_MS);
    }
}
