package com.realdex.desktop;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * When an app is maximized on the TV, Android hides its title bar, so there's no way back.
 * This puts a small handle at the top of the screen; hover or click it and it opens into a bar with
 * Restore (floating again), Minimize (back to the desktop) and Close.
 */
final class WindowBar {

    private final Context ctx;          // window context on the TV display
    private final WindowManager wm;
    private final Desk desk;
    private final int displayId;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout bar;
    private View handle;
    private TextView title;
    private LinearLayout buttons;
    private String pkg;
    private boolean expanded;

    WindowBar(Context windowContext, int displayId) {
        this.ctx = windowContext;
        this.wm = windowContext.getSystemService(WindowManager.class);
        this.desk = new Desk(windowContext, displayId);
        this.displayId = displayId;
    }

    /** Shows the bar for this app, or hides it when pkg is null (nothing maximized). */
    void show(String pkg, CharSequence label) {
        if (pkg == null) { hide(); return; }
        boolean same = pkg.equals(this.pkg) && bar != null;
        this.pkg = pkg;
        if (same) return;
        hide();
        build();
        title.setText(label != null ? label : pkg);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = desk.dp(6);
        lp.setFitInsetsTypes(0);
        lp.setTitle("realDeX window bar");
        try { wm.addView(bar, lp); } catch (Exception e) { bar = null; return; }
        // drop in from the top, stay open for a moment so you notice it, then tuck away
        bar.setTranslationY(-desk.dp(60));
        bar.setAlpha(0f);
        bar.animate().translationY(0).alpha(1f).setDuration(260).setInterpolator(new DecelerateInterpolator(2f)).start();
        setExpanded(true);
        handler.postDelayed(this::collapseLater, 2500);
    }

    void hide() {
        handler.removeCallbacksAndMessages(null);
        if (bar == null) return;
        final View v = bar;
        bar = null;
        v.animate().translationY(-desk.dp(60)).alpha(0f).setDuration(160)
                .withEndAction(() -> { try { wm.removeView(v); } catch (Exception ignored) { } }).start();
    }

    private void collapseLater() {
        if (bar != null && expanded && !bar.isHovered()) setExpanded(false);
    }

    private void build() {
        bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        bar.setPadding(desk.dp(6), desk.dp(4), desk.dp(6), desk.dp(6));

        // the open bar
        buttons = new LinearLayout(ctx);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(desk.dp(16), desk.dp(4), desk.dp(6), desk.dp(4));
        buttons.setBackground(desk.glass(desk.dp(22)));
        buttons.setElevation(desk.dp(6));
        title = desk.text("", 14, Desk.TEXT);
        title.setSingleLine(true);
        title.setMaxWidth(desk.dp(260));
        title.setPadding(0, 0, desk.dp(10), 0);
        buttons.addView(title);
        buttons.addView(button("—", "Minimize", this::minimize, 0x00000000));
        buttons.addView(button("❐", "Restore", this::restore, 0x00000000));
        buttons.addView(button("✕", "Close", this::close, 0xFFB3261E));
        bar.addView(buttons);

        // the tucked-away handle
        handle = new View(ctx);
        handle.setBackground(Desk.round((Desk.TEXT & 0x00FFFFFF) | 0xCC000000, desk.dp(3)));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(desk.dp(72), desk.dp(6));
        hl.topMargin = desk.dp(2);
        bar.addView(handle, hl);

        bar.setOnHoverListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_HOVER_ENTER) {
                handler.removeCallbacksAndMessages(null);
                setExpanded(true);
            } else if (ev.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT) {
                handler.postDelayed(this::collapseLater, 900);
            }
            return false;
        });
        handle.setOnClickListener(v -> setExpanded(true));
    }

    private void setExpanded(boolean open) {
        expanded = open;
        if (buttons == null) return;
        if (open) {
            buttons.setVisibility(View.VISIBLE);
            buttons.setScaleX(0.85f);
            buttons.setScaleY(0.85f);
            buttons.setAlpha(0f);
            buttons.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
            handle.setVisibility(View.GONE);
        } else {
            buttons.animate().scaleX(0.85f).scaleY(0.85f).alpha(0f).setDuration(140).withEndAction(() -> {
                if (!expanded) {
                    buttons.setVisibility(View.GONE);
                    handle.setVisibility(View.VISIBLE);
                    handle.setAlpha(0f);
                    handle.animate().alpha(1f).setDuration(150).start();
                }
            }).start();
        }
    }

    private TextView button(String glyph, String what, Runnable action, int hoverTint) {
        TextView b = desk.text(glyph, 16, Desk.TEXT);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(what);
        b.setTooltipText(what);
        b.setBackground(desk.clickable(hoverTint, desk.dp(18)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(desk.dp(40), desk.dp(36));
        lp.leftMargin = desk.dp(2);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> { Desk.bounce(v); action.run(); });
        return b;
    }

    // ------------------------------------------------------------------ actions

    /** Floating again: reopening the app as a freeform window restores it, then give it a desktop size. */
    private void restore() {
        final String p = pkg;
        if (p == null) return;
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(p);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        final Rect r = desk.windowBounds();
        try {
            ctx.startActivity(i, desk.freeformOptions(r));
        } catch (Exception e) {
            Toast.makeText(ctx, "Couldn't restore: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }
        hide();
        Shell.resizeLater(p, displayId, r);
    }

    /** Back to the desktop: bring realDeX's desktop in front of the app. */
    private void minimize() {
        Intent i = new Intent(ctx, DesktopActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLaunchDisplayId(displayId);
        try { ctx.startActivity(i, o.toBundle()); } catch (Exception ignored) { }
        hide();
    }

    /** Close needs Stellar (shell). Without it, restore the window so its own ✕ is there. */
    private void close() {
        final String p = pkg;
        if (p == null) return;
        if (Shell.ready(ctx)) {
            Shell.closeTask(p, displayId);
            hide();
        } else {
            Toast.makeText(ctx, "Turn on Stellar in realDeX to close from here. Use the window's ✕ for now.",
                    Toast.LENGTH_LONG).show();
            restore();
        }
    }
}
