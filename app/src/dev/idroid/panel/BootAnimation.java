// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/**
 * What this project is, in one story: the Apple logo, a dew drop falling onto it, and the logo
 * wrapped in the app's blue tile. The same story opens the app (HomeActivity), the panel tells it
 * again and again while iOS boots (PanelView), and the last frame of it is the mark the home page
 * shows above everything.
 *
 * The picture is a function of the time alone and is drawn in its own units: the canvas is
 * [WIDTH] wide, the origin at the middle of the picture, y grows downwards. A cycle starts from
 * black, tells the story and goes back to black, so that [PanelView] can loop it.
 */
final class BootAnimation {
    /** Seconds after which the story has been told. */
    static final float INTRO = 2.6f;
    /** Seconds of one cycle: the story, a moment holding still, and the fade back to black. */
    static final float CYCLE = 3.0f;
    /** How wide the picture is and how far it reaches above and below the origin. */
    static final float WIDTH = 232, TOP = -150, BOTTOM = 74;
    /** Where the story is when it holds still: the wrapped logo, for a page that shows it. */
    static final float STILL = 2.45f;

    private static final int LIGHT = 0xFF5AB0FF, DEEP = 0xFF0B47C4, WHITE = 0xFFF2F8FF;

    // The tile the logo ends in, and the logo inside it.
    static final float TILE_HALF = 64, TILE_CORNER = 29, TILE_Y = -2;
    private static final float WRAPPED = 0.76f;   // the logo, once the tile has wrapped it
    private static final float APPLE_TOP = -50;   // where the drop lands, in the logo's own units

    // The story, in seconds of a cycle.
    private static final float APPEAR = 0.5f;
    private static final float FALL = 0.5f, LAND = 1.22f;
    private static final float SPLASH = 1.24f, SPLASHED = 1.72f;
    private static final float RIPPLE = 1.24f, RIPPLED = 1.86f;
    private static final float WRAP = 1.72f, WRAPPED_AT = 2.4f;
    private static final float HOLD = 2.45f, GONE = 3.0f;
    private static final float DROP_FROM = -330;  // where the drop's foot starts

    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path drop = new Path();
    private final Path apple = new Path();

    BootAnimation() {
        // The drop: from the tip, down its right side into the circle, round the bottom and
        // back up its left side.
        float r = 44, tip = -104;
        drop.moveTo(0, tip);
        drop.cubicTo(7, -66, r, -18, r, 0);
        drop.cubicTo(r, r * 0.5523f, r * 0.5523f, r, 0, r);
        drop.cubicTo(-r * 0.5523f, r, -r, r * 0.5523f, -r, 0);
        drop.cubicTo(-r, -18, -7, -66, 0, tip);
        drop.close();

        // The logo: its own outline (taken from the Apple mark), in this picture's units: the
        // body with the bite on its right, and the leaf above it. Scale 0.215 of the mark's own
        // 512 high box, its middle at the origin, so that it fits the tile at the end.
        apple.moveTo(27.24, 2.73);
        apple.cubicTo(27.2, -5.16, 30.77, -11.12, 37.99, -15.5);
        apple.cubicTo(33.95, -21.29, 27.84, -24.47, 19.78, -25.09);
        apple.cubicTo(12.15, -25.69, 3.81, -20.64, 0.75, -20.64);
        apple.cubicTo(-2.47, -20.64, -9.87, -24.88, -15.67, -24.88);
        apple.cubicTo(-27.67, -24.68, -40.42, -15.31, -40.42, 3.76);
        apple.cubicTo(-40.42, 9.4, -39.39, 15.21, -37.32, 21.22);
        apple.cubicTo(-34.57, 29.11, -24.64, 48.46, -14.28, 48.14);
        apple.cubicTo(-14.23, 48.01, -5.03, 44.3, 2.02, 44.3);
        apple.cubicTo(8.86, 44.3, 12.41, 48.14, 18.45, 48.14);
        apple.cubicTo(28.9, 47.99, 37.88, 30.41, 40.51, 22.49);
        apple.cubicTo(26.49, 15.89, 27.24, 3.14, 27.24, 2.74);
        apple.close();
        apple.moveTo(15.07, -32.57);
        apple.cubicTo(20.94, -39.53, 20.4, -45.88, 20.23, -48.15);
        apple.cubicTo(15.05, -47.85, 9.05, -44.63, 5.63, -40.65);
        apple.cubicTo(1.87, -36.39, -0.34, -31.13, 0.13, -25.19);
        apple.cubicTo(5.74, -24.76, 10.86, -27.64, 15.07, -32.57);
        apple.close();

        tilePaint.setShader(new LinearGradient(0, TILE_Y - TILE_HALF, 0, TILE_Y + TILE_HALF,
                LIGHT, DEEP, Shader.TileMode.CLAMP));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(2.4f);
    }

    /** Draws the story at `t` seconds, its origin at (cx, cy), `unit` pixels to a unit. */
    void draw(Canvas c, float cx, float cy, float unit, float t) {
        float u = t % CYCLE;
        if (u < 0) u += CYCLE;
        drawAt(c, cx, cy, unit, u, 1f);
    }

    /** Draws the story held still where it ends: the logo wrapped in its tile. */
    void drawStill(Canvas c, float cx, float cy, float unit) {
        drawAt(c, cx, cy, unit, STILL, 1f);
    }

    /**
     * The picture `u` seconds into a cycle. [scaled] multiplies every size, for a page that shows
     * it small; the text a panel draws under it is not scaled (PanelView).
     */
    private void drawAt(Canvas c, float cx, float cy, float unit, float u, float scaled) {
        float appear = cubicOut(seg(u, 0, APPEAR));
        float gone = smooth(seg(u, HOLD, GONE));
        int alpha = (int) (255 * appear * (1 - gone));
        if (alpha <= 0) return;

        // The tile: from nothing to the whole icon as the logo is wrapped.
        float wrap = backOut(seg(u, WRAP, WRAPPED_AT));
        float inside = lerp(1, WRAPPED, smooth(seg(u, WRAP, WRAPPED_AT)));
        float breathe = 1 + 0.012f * (float) Math.sin(TAU * (u - WRAPPED_AT) / 1.6f);

        c.save();
        c.translate(cx, cy);
        c.scale(unit * scaled, unit * scaled);

        if (wrap > 0) {
            c.save();
            float s = lerp(0.14f, 1, wrap) * breathe;
            c.scale(s, s, 0, TILE_Y);
            tilePaint.setAlpha((int) (alpha * Math.min(1, wrap * 2)));
            c.drawRoundRect(-TILE_HALF, TILE_Y - TILE_HALF, TILE_HALF, TILE_Y + TILE_HALF,
                    TILE_CORNER, TILE_CORNER, tilePaint);
            // A rim of light round it, as on the app's icon.
            stroke.setColor(WHITE);
            stroke.setAlpha((int) (alpha * 0.22f * Math.min(1, wrap * 2)));
            c.drawRoundRect(-TILE_HALF + 1.5f, TILE_Y - TILE_HALF + 1.5f, TILE_HALF - 1.5f,
                    TILE_Y + TILE_HALF - 1.5f, TILE_CORNER - 1, TILE_CORNER - 1, stroke);
            c.restore();
        }

        // The logo itself: white on black while it is alone, white on the tile once wrapped.
        float pop = 0.9f + 0.1f * appear;
        c.save();
        c.scale(pop * inside, pop * inside, 0, TILE_Y);
        fill.setColor(WHITE);
        fill.setAlpha(alpha);
        c.drawPath(apple, fill);
        c.restore();

        drawRipple(c, u, alpha);
        drawSplash(c, u, alpha);
        drawFalling(c, u, alpha, inside);
        c.restore();
    }

    /** The ring that runs out from where the drop lands. */
    private void drawRipple(Canvas c, float u, int alpha) {
        if (u < RIPPLE || u > RIPPLED) return;
        float p = seg(u, RIPPLE, RIPPLED), r = lerp(10, 120, cubicOut(p));
        stroke.setColor(WHITE);
        stroke.setAlpha((int) (alpha * 0.7f * (1 - p) * (1 - p)));
        c.drawOval(-r, APPLE_TOP - r * 0.3f, r, APPLE_TOP + r * 0.3f, stroke);
    }

    /** The few drops the landing throws up, out and down again. */
    private void drawSplash(Canvas c, float u, int alpha) {
        if (u < SPLASH || u > SPLASHED) return;
        float p = seg(u, SPLASH, SPLASHED);
        float[][] flung = {{-58, -46, 6}, {54, -52, 5}, {-32, -78, 4}, {34, -86, 4}, {0, -98, 3}};
        fill.setColor(WHITE);
        for (float[] one : flung) {
            fill.setAlpha((int) (alpha * (1 - p) * 0.8f));
            c.drawCircle(one[0] * backOut(p), APPLE_TOP + one[1] * (1 - p) * 0.9f + 70 * p * p, one[2], fill);
        }
    }

    /** The drop on its way down, flattening where it lands and thinning as it goes in. */
    private void drawFalling(Canvas c, float u, int alpha, float inside) {
        if (u < FALL || u > RIPPLE + 0.16f) return;
        float fall = seg(u, FALL, LAND);
        float sy = lerp(1, 0.5f, smooth(seg(u, LAND, LAND + 0.12f)));
        fill.setColor(WHITE);
        fill.setAlpha((int) (alpha * 0.95f * (1 - smooth(seg(u, RIPPLE, RIPPLE + 0.16f)))));
        c.save();
        c.translate(0, lerp(DROP_FROM, APPLE_TOP, fall * fall));   // it falls faster and faster
        c.scale(inside * (2 - sy), inside * sy);
        c.drawPath(drop, fill);
        c.restore();
    }

    // ---- arithmetic ----

    private static final float TAU = (float) (2 * Math.PI);

    private static float lerp(float a, float b, float u) {
        return a + (b - a) * u;
    }

    /** How far `t` is through [from, to], from 0 to 1. */
    private static float seg(float t, float from, float to) {
        return Math.max(0, Math.min(1, (t - from) / (to - from)));
    }

    private static float smooth(float u) {
        return u * u * (3 - 2 * u);
    }

    private static float cubicOut(float u) {
        return 1 - (1 - u) * (1 - u) * (1 - u);
    }

    /** Arrives fast, overshoots and settles. */
    private static float backOut(float u) {
        float v = u - 1;
        return 1 + v * v * (2.7f * v + 1.7f);
    }
}
