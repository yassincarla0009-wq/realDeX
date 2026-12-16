package com.realdex.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Small line icons for the Control Centre, drawn in code so they follow the theme color. */
final class Glyph extends View {

    enum Kind { WIFI, BLUETOOTH, DATA, PLANE, DND, TORCH, SAVER, LOCATION, MOON, ROTATE, SUN, SPEAKER,
        CAMERA, LOCK, GEAR, POWER, PLAY, PAUSE, NEXT, PREV, MUSIC, ALARM, BATTERY, GRID, PALETTE }

    private Kind kind;
    /** Battery fill, 0..1 (BATTERY only). */
    float level = 1f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    Glyph(Context c, Kind kind, int color) {
        super(c);
        this.kind = kind;
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    void set(Kind k, int color) {
        kind = k;
        p.setColor(color);
        invalidate();
    }

    void color(int color) {
        p.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), s = Math.min(w, h);
        c.save();
        c.translate((w - s) / 2f, (h - s) / 2f);
        float u = s / 24f;                       // draw on a 24 x 24 grid like Material Symbols
        p.setStrokeWidth(2f * u);
        p.setStyle(Paint.Style.STROKE);
        Path path = new Path();
        switch (kind) {
            case WIFI:
                for (int i = 1; i <= 3; i++) {
                    float r = 5.5f * i * u;
                    c.drawArc(new RectF(12 * u - r, 19 * u - r, 12 * u + r, 19 * u + r), 225, 90, false, p);
                }
                fill(); c.drawCircle(12 * u, 19 * u, 1.6f * u, p);
                break;
            case BLUETOOTH:
                path.moveTo(7 * u, 7.5f * u); path.lineTo(17 * u, 16.5f * u); path.lineTo(12 * u, 21 * u);
                path.lineTo(12 * u, 3 * u); path.lineTo(17 * u, 7.5f * u); path.lineTo(7 * u, 16.5f * u);
                c.drawPath(path, p);
                break;
            case DATA:
                c.drawLine(8 * u, 4 * u, 8 * u, 20 * u, p);
                c.drawLine(4 * u, 8 * u, 8 * u, 4 * u, p); c.drawLine(12 * u, 8 * u, 8 * u, 4 * u, p);
                c.drawLine(16 * u, 4 * u, 16 * u, 20 * u, p);
                c.drawLine(12 * u, 16 * u, 16 * u, 20 * u, p); c.drawLine(20 * u, 16 * u, 16 * u, 20 * u, p);
                break;
            case PLANE:
                fill();
                path.moveTo(12 * u, 2 * u); path.cubicTo(13.2f * u, 2 * u, 13.5f * u, 3.5f * u, 13.5f * u, 4.5f * u);
                path.lineTo(13.5f * u, 9.5f * u); path.lineTo(21 * u, 14 * u); path.lineTo(21 * u, 16 * u);
                path.lineTo(13.5f * u, 13.5f * u); path.lineTo(13.5f * u, 18.5f * u); path.lineTo(16 * u, 20.5f * u);
                path.lineTo(16 * u, 22 * u); path.lineTo(12 * u, 21 * u); path.lineTo(8 * u, 22 * u);
                path.lineTo(8 * u, 20.5f * u); path.lineTo(10.5f * u, 18.5f * u); path.lineTo(10.5f * u, 13.5f * u);
                path.lineTo(3 * u, 16 * u); path.lineTo(3 * u, 14 * u); path.lineTo(10.5f * u, 9.5f * u);
                path.lineTo(10.5f * u, 4.5f * u); path.cubicTo(10.5f * u, 3.5f * u, 10.8f * u, 2 * u, 12 * u, 2 * u);
                c.drawPath(path, p);
                break;
            case DND:
                c.drawCircle(12 * u, 12 * u, 9 * u, p);
                c.drawLine(7.5f * u, 12 * u, 16.5f * u, 12 * u, p);
                break;
            case TORCH:
                path.moveTo(7 * u, 3 * u); path.lineTo(17 * u, 3 * u); path.lineTo(17 * u, 7 * u);
                path.lineTo(14.5f * u, 11 * u); path.lineTo(14.5f * u, 21 * u); path.lineTo(9.5f * u, 21 * u);
                path.lineTo(9.5f * u, 11 * u); path.lineTo(7 * u, 7 * u); path.close();
                c.drawPath(path, p);
                c.drawLine(12 * u, 13 * u, 12 * u, 15.5f * u, p);
                break;
            case SAVER:
                c.drawRoundRect(new RectF(7 * u, 4.5f * u, 17 * u, 21 * u), 2 * u, 2 * u, p);
                c.drawLine(10 * u, 2.5f * u, 14 * u, 2.5f * u, p);
                c.drawLine(12 * u, 9 * u, 12 * u, 16 * u, p); c.drawLine(8.5f * u, 12.5f * u, 15.5f * u, 12.5f * u, p);
                break;
            case LOCATION:
                path.moveTo(12 * u, 21.5f * u);
                path.cubicTo(5 * u, 14 * u, 5 * u, 11 * u, 5 * u, 9.5f * u);
                path.cubicTo(5 * u, 5.4f * u, 8.1f * u, 2.5f * u, 12 * u, 2.5f * u);
                path.cubicTo(15.9f * u, 2.5f * u, 19 * u, 5.4f * u, 19 * u, 9.5f * u);
                path.cubicTo(19 * u, 11 * u, 19 * u, 14 * u, 12 * u, 21.5f * u);
                c.drawPath(path, p);
                c.drawCircle(12 * u, 9.5f * u, 2.5f * u, p);
                break;
            case MOON:
                path.moveTo(20 * u, 14.5f * u);
                path.cubicTo(18.8f * u, 18.3f * u, 15.3f * u, 21 * u, 11.2f * u, 21 * u);
                path.cubicTo(6.1f * u, 21 * u, 3 * u, 17 * u, 3 * u, 12.6f * u);
                path.cubicTo(3 * u, 8.5f * u, 5.7f * u, 5 * u, 9.5f * u, 3.8f * u);
                path.cubicTo(8.6f * u, 9.8f * u, 13.8f * u, 15.6f * u, 20 * u, 14.5f * u);
                c.drawPath(path, p);
                break;
            case ROTATE:
                c.drawArc(new RectF(4 * u, 4 * u, 20 * u, 20 * u), -60, 300, false, p);
                c.drawLine(16.5f * u, 3 * u, 16.2f * u, 7.6f * u, p); c.drawLine(16.2f * u, 7.6f * u, 20.6f * u, 7.4f * u, p);
                break;
            case SUN:
                c.drawCircle(12 * u, 12 * u, 4 * u, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    c.drawLine(12 * u + (float) Math.cos(a) * 7 * u, 12 * u + (float) Math.sin(a) * 7 * u,
                            12 * u + (float) Math.cos(a) * 9.5f * u, 12 * u + (float) Math.sin(a) * 9.5f * u, p);
                }
                break;
            case SPEAKER:
                path.moveTo(3 * u, 9 * u); path.lineTo(7 * u, 9 * u); path.lineTo(12 * u, 4.5f * u);
                path.lineTo(12 * u, 19.5f * u); path.lineTo(7 * u, 15 * u); path.lineTo(3 * u, 15 * u); path.close();
                c.drawPath(path, p);
                c.drawArc(new RectF(11 * u, 8 * u, 17 * u, 16 * u), -60, 120, false, p);
                c.drawArc(new RectF(11 * u, 4.5f * u, 21 * u, 19.5f * u), -60, 120, false, p);
                break;
            case CAMERA:
                c.drawRoundRect(new RectF(3 * u, 7 * u, 21 * u, 20 * u), 2.5f * u, 2.5f * u, p);
                c.drawLine(8.5f * u, 7 * u, 10 * u, 4 * u, p); c.drawLine(10 * u, 4 * u, 14 * u, 4 * u, p);
                c.drawLine(14 * u, 4 * u, 15.5f * u, 7 * u, p);
                c.drawCircle(12 * u, 13.5f * u, 3.6f * u, p);
                break;
            case LOCK:
                c.drawRoundRect(new RectF(5 * u, 10.5f * u, 19 * u, 21 * u), 2.5f * u, 2.5f * u, p);
                c.drawArc(new RectF(8 * u, 3 * u, 16 * u, 13 * u), 180, 180, false, p);
                c.drawLine(8 * u, 8 * u, 8 * u, 10.5f * u, p); c.drawLine(16 * u, 8 * u, 16 * u, 10.5f * u, p);
                break;
            case GEAR:
                c.drawCircle(12 * u, 12 * u, 3 * u, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    c.drawLine(12 * u + (float) Math.cos(a) * 6.5f * u, 12 * u + (float) Math.sin(a) * 6.5f * u,
                            12 * u + (float) Math.cos(a) * 9 * u, 12 * u + (float) Math.sin(a) * 9 * u, p);
                }
                c.drawCircle(12 * u, 12 * u, 6.5f * u, p);
                break;
            case POWER:
                c.drawArc(new RectF(4 * u, 4.5f * u, 20 * u, 20.5f * u), -55, 290, false, p);
                c.drawLine(12 * u, 2.5f * u, 12 * u, 11 * u, p);
                break;
            case PLAY:
                fill();
                path.moveTo(8 * u, 5 * u); path.lineTo(19 * u, 12 * u); path.lineTo(8 * u, 19 * u); path.close();
                c.drawPath(path, p);
                break;
            case PAUSE:
                fill();
                c.drawRoundRect(new RectF(6.5f * u, 5 * u, 10 * u, 19 * u), u, u, p);
                c.drawRoundRect(new RectF(14 * u, 5 * u, 17.5f * u, 19 * u), u, u, p);
                break;
            case NEXT:
            case PREV:
                fill();
                if (kind == Kind.PREV) { c.scale(-1, 1, 12 * u, 12 * u); }
                path.moveTo(6 * u, 6 * u); path.lineTo(15 * u, 12 * u); path.lineTo(6 * u, 18 * u); path.close();
                c.drawPath(path, p);
                c.drawRoundRect(new RectF(15.5f * u, 6 * u, 18 * u, 18 * u), u, u, p);
                break;
            case GRID:
                c.drawRoundRect(new RectF(4 * u, 4 * u, 10.5f * u, 10.5f * u), 1.5f * u, 1.5f * u, p);
                c.drawRoundRect(new RectF(13.5f * u, 4 * u, 20 * u, 10.5f * u), 1.5f * u, 1.5f * u, p);
                c.drawRoundRect(new RectF(4 * u, 13.5f * u, 10.5f * u, 20 * u), 1.5f * u, 1.5f * u, p);
                c.drawRoundRect(new RectF(13.5f * u, 13.5f * u, 20 * u, 20 * u), 1.5f * u, 1.5f * u, p);
                break;
            case PALETTE:
                c.drawCircle(12 * u, 12 * u, 9 * u, p);
                fill();
                c.drawCircle(8 * u, 10 * u, 1.5f * u, p);
                c.drawCircle(12 * u, 7.5f * u, 1.5f * u, p);
                c.drawCircle(16 * u, 10 * u, 1.5f * u, p);
                c.drawCircle(15 * u, 15 * u, 1.5f * u, p);
                break;
            case ALARM:
                c.drawCircle(12 * u, 13 * u, 8 * u, p);
                c.drawLine(12 * u, 13 * u, 12 * u, 8.5f * u, p);
                c.drawLine(12 * u, 13 * u, 15 * u, 15 * u, p);
                c.drawLine(3.5f * u, 5.5f * u, 6.5f * u, 2.8f * u, p);
                c.drawLine(20.5f * u, 5.5f * u, 17.5f * u, 2.8f * u, p);
                break;
            case BATTERY:
                c.drawRoundRect(new RectF(2.5f * u, 7 * u, 19.5f * u, 17 * u), 2.5f * u, 2.5f * u, p);
                fill();
                c.drawRoundRect(new RectF(20.5f * u, 10 * u, 22.5f * u, 14 * u), u, u, p);
                c.drawRoundRect(new RectF(5 * u, 9.5f * u, 5 * u + 12 * u * Math.max(0.08f, level), 14.5f * u), u, u, p);
                break;
            case MUSIC:
                c.drawLine(9 * u, 17 * u, 9 * u, 4.5f * u, p);
                c.drawLine(9 * u, 4.5f * u, 19 * u, 3 * u, p);
                c.drawLine(19 * u, 3 * u, 19 * u, 15 * u, p);
                fill();
                c.drawCircle(6.5f * u, 17.5f * u, 2.8f * u, p);
                c.drawCircle(16.5f * u, 15.5f * u, 2.8f * u, p);
                break;
        }
        c.restore();
    }

    private void fill() {
        p.setStyle(Paint.Style.FILL);
    }
}
