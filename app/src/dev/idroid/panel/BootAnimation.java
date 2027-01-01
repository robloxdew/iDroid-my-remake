// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/**
 * What the panel shows while iOS is not there yet, and what this project is: the app icon,
 * with a dew drop on it. The icon fades in, a drop falls onto it, splashes, and sinks into
 * it until it stands on the icon as its picture, where it stays. The app's icon is the last
 * frame of this; tools/gen_logo.py draws the same picture for the web.
 *
 * The picture is a function of the time alone and is drawn in its own units: the canvas is
 * WIDTH wide, the origin at the middle of the picture, y grows downwards.
 */
final class BootAnimation {
    /** Seconds after which the story has been told; from then on the picture only idles. */
    static final float INTRO = 3.4f;
    /** How wide the picture is and how far it reaches above and below the origin. */
    static final float WIDTH = 232, TOP = -150, BOTTOM = 74;

    private static final int LIGHT = 0xFF5AB0FF, DEEP = 0xFF0B47C4, WHITE = 0xFFEAF4FF;

    // The icon: a rounded square, 136 wide, its middle here, with the drop standing in it.
    private static final float TILE_HALF = 68, TILE_CORNER = 30, TILE_Y = -38;
    private static final float GLYPH_SCALE = 0.42f, GLYPH_Y = 2;
    // The drop's outline around its own origin: tip up at -104, round below with radius 44,
    // so a translate of the group puts its foot on the line it lands on.
    private static final float DROP_R = 44, DROP_TIP = -104;

    // The story, in seconds.
    private static final float ICON_IN = 0.45f;                       // the icon has faded in
    private static final float FALL = 0.55f, LAND = 1.15f;            // a drop falls onto it
    private static final float LAND_END = LAND + 0.12f;               // it is flat, then round again
    private static final float SPLASH = 1.2f, SPLASHED = 1.75f;       // the water it throws up
    private static final float RIPPLE = 1.25f, RIPPLED = 1.95f;       // the ring across the icon
    private static final float SINK = 1.3f, SUNK = 2.05f;             // it goes in
    private static final float DROP_FROM = -330;                      // where its foot starts
    private static final float BREATH = 2.6f;                         // while it waits it glows and dims

    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path drop = new Path();

    BootAnimation() {
        // The drop: from the tip, down its right side into the circle, round the bottom and
        // back up its left side.
        drop.moveTo(0, DROP_TIP);
        drop.cubicTo(7, -66, DROP_R, -18, DROP_R, 0);
        drop.cubicTo(DROP_R, DROP_R * 0.5523f, DROP_R * 0.5523f, DROP_R, 0, DROP_R);
        drop.cubicTo(-DROP_R * 0.5523f, DROP_R, -DROP_R, DROP_R * 0.5523f, -DROP_R, 0);
        drop.cubicTo(-DROP_R, -18, -7, -66, 0, DROP_TIP);
        drop.close();

        tilePaint.setShader(new LinearGradient(0, TILE_Y - TILE_HALF, 0, TILE_Y + TILE_HALF,
                LIGHT, DEEP, Shader.TileMode.CLAMP));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(3);
    }

    /** Draws the picture at `t` seconds, its origin at (cx, cy), `unit` pixels to a unit. */
    void draw(Canvas c, float cx, float cy, float unit, float t) {
        c.save();
        c.translate(cx, cy);
        c.scale(unit, unit);

        float top = TILE_Y - TILE_HALF;
        float in = cubicOut(seg(t, 0, ICON_IN));
        float gulp = ring(t - SUNK, 8, 18);   // the icon sags a little as the drop goes in
        int alpha = (int) (255 * in);

        c.save();
        float grow = 0.94f + 0.06f * in;
        c.scale(grow * (1 + 0.03f * gulp), grow * (1 - 0.05f * gulp), 0, TILE_Y + TILE_HALF);
        tilePaint.setAlpha(alpha);
        c.drawRoundRect(-TILE_HALF, top, TILE_HALF, TILE_Y + TILE_HALF, TILE_CORNER, TILE_CORNER, tilePaint);

        // The drop on the icon: what the falling one becomes.
        float pop = lerp(0.86f, 1, backOut(seg(t, SINK, SUNK)));
        float breath = t < INTRO ? 0 : 0.5f - 0.5f * cos(TAU * (t - INTRO) / BREATH);
        c.save();
        c.translate(0, TILE_Y + GLYPH_Y);
        c.scale(GLYPH_SCALE * pop, GLYPH_SCALE * pop);
        fill.setColor(WHITE);
        fill.setAlpha((int) (alpha * smooth(seg(t, SINK, SUNK)) * (1 - 0.16f * breath)));
        c.drawPath(drop, fill);
        c.restore();

        drawRipple(c, t, top);
        c.restore();

        drawSplash(c, t, top, alpha);
        drawFalling(c, t, top, alpha);
        c.restore();
    }

    /** The ring that runs across the icon where the drop lands. */
    private void drawRipple(Canvas c, float t, float top) {
        if (t < RIPPLE || t > RIPPLED) return;
        float u = seg(t, RIPPLE, RIPPLED), r = lerp(8, 132, cubicOut(u));
        stroke.setColor(WHITE);
        stroke.setAlpha((int) (200 * (1 - u) * (1 - u)));
        c.drawOval(-r, top - r * 0.26f, r, top + r * 0.26f, stroke);
    }

    /** The few drops the fall throws up, out and down again. */
    private void drawSplash(Canvas c, float t, float top, int alpha) {
        if (t < SPLASH || t > SPLASHED) return;
        float u = seg(t, SPLASH, SPLASHED);
        float[][] flung = {{-62, -44, 6}, {58, -50, 5}, {-34, -76, 4}, {36, -84, 4}, {0, -96, 3}};
        fill.setColor(WHITE);
        for (float[] one : flung) {
            fill.setAlpha((int) (alpha * (1 - u) * 0.8f));
            c.drawCircle(one[0] * backOut(u), top + one[1] * (1 - u) * 0.9f + 70 * u * u, one[2], fill);
        }
    }

    /** The drop on its way down, flattening as it lands and thinning as it goes in. */
    private void drawFalling(Canvas c, float t, float top, int alpha) {
        if (t < FALL || t > SUNK) return;
        float fall = seg(t, FALL, LAND);
        float sy = lerp(1, 0.5f, smooth(seg(t, LAND, LAND_END)));
        fill.setColor(WHITE);
        fill.setAlpha((int) (alpha * 0.95f * (1 - smooth(seg(t, SINK, SUNK)))));
        c.save();
        c.translate(0, lerp(DROP_FROM, top, fall * fall));   // it falls faster and faster
        c.scale(2 - sy, sy);
        c.drawPath(drop, fill);
        c.restore();
    }

    // ---- arithmetic ----

    private static final float TAU = (float) (2 * Math.PI);

    private static float cos(float a) {
        return (float) Math.cos(a);
    }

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

    /** What is left, `dt` seconds after a knock, of the swing it set off: 1 at first, dying away. */
    private static float ring(float dt, float damping, float speed) {
        return dt < 0 || dt > 0.8f ? 0 : (float) Math.exp(-damping * dt) * cos(speed * dt);
    }
}
