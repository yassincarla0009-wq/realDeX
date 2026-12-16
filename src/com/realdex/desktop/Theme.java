package com.realdex.desktop;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;

/**
 * realDeX's look. "Match my phone" takes the Material You palette Android builds from your wallpaper
 * (the same colors your realme uses), otherwise the built-in purple. Icons can be themed like the phone's
 * launcher: a tinted glyph on a soft colored tile.
 */
final class Theme {

    static final String PREFS = "realdex_look";
    static final String KEY_MATCH = "match_phone";     // boolean, default true
    static final String KEY_ICONS = "icons";           // "original" | "themed" | "themed_all", default "themed"

    static final int ICONS_ORIGINAL = 0, ICONS_THEMED = 1, ICONS_THEMED_ALL = 2;

    // the palette the rest of the app draws with
    static int surface, surfaceHigh, primary, onPrimary, text, textDim;
    static int iconTile, iconGlyph;
    static int[] wallpaper;

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean matchPhone(Context c) { return prefs(c).getBoolean(KEY_MATCH, true); }

    static int iconMode(Context c) {
        String v = prefs(c).getString(KEY_ICONS, "themed");
        return "original".equals(v) ? ICONS_ORIGINAL : "themed_all".equals(v) ? ICONS_THEMED_ALL : ICONS_THEMED;
    }

    /** Reads the current palette. Cheap; call whenever you're about to draw something new. */
    static void apply(Context c) {
        if (matchPhone(c)) {
            surface      = withAlpha(sys(c, android.R.color.system_neutral1_900), 0xEB);
            surfaceHigh  = sys(c, android.R.color.system_neutral2_800);
            primary      = sys(c, android.R.color.system_accent1_200);
            onPrimary    = sys(c, android.R.color.system_accent1_800);
            text         = sys(c, android.R.color.system_neutral1_100);
            textDim      = sys(c, android.R.color.system_neutral2_200);
            iconTile     = sys(c, android.R.color.system_accent1_100);
            iconGlyph    = sys(c, android.R.color.system_accent1_700);
            wallpaper = new int[]{
                    sys(c, android.R.color.system_neutral1_900),
                    sys(c, android.R.color.system_accent2_800),
                    sys(c, android.R.color.system_accent1_700),
                    sys(c, android.R.color.system_accent3_700)};
        } else {
            surface = 0xEB1E1B24;
            surfaceHigh = 0xFF2B2930;
            primary = 0xFFD0BCFF;
            onPrimary = 0xFF381E72;
            text = 0xFFE6E0E9;
            textDim = 0xFFCAC4D0;
            iconTile = 0xFFEADDFF;
            iconGlyph = 0xFF4F378B;
            wallpaper = new int[]{0xFF141218, 0xFF2D2245, 0xFF4F378B, 0xFF633B48};
        }
    }

    private static int sys(Context c, int id) {
        return c.getResources().getColor(id, null);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    static GradientDrawable wallpaperDrawable() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, wallpaper.clone());
    }

    // ------------------------------------------------------------------ live wallpaper

    private static final android.graphics.Paint blobPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    /**
     * The desktop wallpaper at time t: the gradient plus three soft color blobs drifting slowly.
     * Purely a function of the clock, so the desktop and the rounded-corner layer paint the same frame.
     */
    static void paintWallpaper(Canvas c, int w, int h, long t, GradientDrawable base) {
        base.setBounds(0, 0, w, h);
        base.draw(c);
        int[] colors = {wallpaper[2], wallpaper[3], primary};
        float[] periods = {47_000f, 61_000f, 73_000f};
        float[] phases = {0f, 2.1f, 4.2f};
        float r = Math.max(w, h) * 0.42f;
        for (int i = 0; i < 3; i++) {
            double a = (t % (long) periods[i]) / periods[i] * Math.PI * 2 + phases[i];
            float cx = w * (0.5f + 0.38f * (float) Math.sin(a));
            float cy = h * (0.5f + 0.32f * (float) Math.cos(a * 1.3));
            int col = colors[i];
            blobPaint.setShader(new android.graphics.RadialGradient(cx, cy, r,
                    new int[]{(col & 0x00FFFFFF) | 0x50000000, (col & 0x00FFFFFF) | 0x1A000000, col & 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, blobPaint);
        }
        // a soft darker rim, so the middle of the desktop glows a little
        blobPaint.setShader(new android.graphics.RadialGradient(w / 2f, h * 0.45f, Math.max(w, h) * 0.75f,
                new int[]{0x00000000, 0x00000000, 0x59000000}, new float[]{0f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, blobPaint);
    }

    /** Frames per second for the drifting blobs: slow motion, so a low rate looks smooth and costs little. */
    static final long WALLPAPER_FRAME_MS = 66;

    // ------------------------------------------------------------------ icons

    /** The icon to show for an app, themed or not depending on the setting. */
    static Drawable icon(Context c, Drawable raw) {
        int mode = iconMode(c);
        if (mode == ICONS_ORIGINAL || raw == null) return raw;
        if (raw instanceof AdaptiveIconDrawable) {
            Drawable mono = ((AdaptiveIconDrawable) raw).getMonochrome();
            if (mono != null) {
                // the app ships a one-color version of its icon (Android 13+): use it, like Pixel and realme do
                Drawable glyph = mono.getConstantState() != null ? mono.getConstantState().newDrawable().mutate() : mono.mutate();
                glyph.setTint(iconGlyph);
                return new AdaptiveIconDrawable(new ColorDrawable(iconTile), glyph);
            }
        }
        if (mode == ICONS_THEMED_ALL) return approximate(c, raw);
        return raw;
    }

    /**
     * For apps without a one-color icon: turn the icon's shape and shading into a glyph. Not as clean as a
     * real monochrome icon, but it keeps the whole desktop in one color like realme's launcher.
     */
    private static Drawable approximate(Context c, Drawable raw) {
        final int size = 144;
        Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Drawable copy = raw.getConstantState() != null ? raw.getConstantState().newDrawable().mutate() : raw;
        if (copy instanceof AdaptiveIconDrawable) {
            // just the foreground artwork, without the app's own background color
            Drawable fg = ((AdaptiveIconDrawable) copy).getForeground();
            if (fg != null) copy = fg;
        }
        copy.setBounds(0, 0, size, size);
        copy.draw(new Canvas(src));

        int[] px = new int[size * size];
        src.getPixels(px, 0, size, 0, 0, size, size);
        int r0 = Color.red(iconGlyph), g0 = Color.green(iconGlyph), b0 = Color.blue(iconGlyph);

        // Find the icon's own background color: the average of the opaque pixels around the edge band.
        // Many icons are a logo on a solid tile; only what stands out from that tile should become the glyph.
        long br = 0, bg = 0, bb = 0, n = 0, opaque = 0;
        int band = size / 8;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int p = px[y * size + x];
                if (Color.alpha(p) > 200) opaque++;
                boolean edge = x < band || y < band || x >= size - band || y >= size - band;
                if (edge && Color.alpha(p) > 200) { br += Color.red(p); bg += Color.green(p); bb += Color.blue(p); n++; }
            }
        }
        boolean solidTile = n > band * size && opaque > px.length * 0.6;
        float tr = n > 0 ? br / (float) n : 0, tg = n > 0 ? bg / (float) n : 0, tb = n > 0 ? bb / (float) n : 0;

        for (int i = 0; i < px.length; i++) {
            int p = px[i], a = Color.alpha(p);
            if (a == 0) continue;
            float strength;
            if (solidTile) {
                // how different this pixel is from the tile color: the logo, not the background
                float dr = Color.red(p) - tr, dg = Color.green(p) - tg, db = Color.blue(p) - tb;
                strength = Math.min(1f, (float) Math.sqrt(dr * dr + dg * dg + db * db) / 140f);
                strength = strength < 0.12f ? 0f : strength;
            } else {
                // a shape on transparency: keep the shape, with darker parts a bit stronger for detail
                float lum = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f;
                strength = 0.55f + 0.45f * (1f - lum);
            }
            px[i] = Color.argb(Math.round(a * strength), r0, g0, b0);
        }
        Bitmap out = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
        Drawable glyph = new BitmapDrawable(c.getResources(), out);
        boolean wasAdaptive = raw instanceof AdaptiveIconDrawable;
        // legacy icons are drawn edge to edge; shrink them into the adaptive icon's safe zone
        if (!wasAdaptive) glyph = new InsetDrawable(glyph, 0.22f);
        return new AdaptiveIconDrawable(new ColorDrawable(iconTile), glyph);
    }
}
