// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/**
 * [BootAnimation] in a view of its own: the app's opening - the Apple logo, a drop onto it, and the
 * logo wrapped in the app's tile - and the same picture held still, where the home page shows it
 * above everything. The panel draws the same story over iOS's place while it boots (PanelView).
 */
final class SplashView extends View {
    interface Done {
        void onDone();
    }

    private final BootAnimation animation = new BootAnimation();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The story held still at its end, for a page that shows the mark and not the opening. */
    private final boolean still;
    private long start;
    private boolean finished;
    private boolean pending;  // play() came before the view was attached
    private Done done;

    SplashView(Context context, boolean still) {
        super(context);
        this.still = still;
        if (!still) setBackgroundColor(Color.BLACK);
    }

    /** Plays the story once, and says so when it has been told: it does not loop here. */
    void play(Done onDone) {
        if (still) return;
        done = onDone;
        pending = true;
        if (isAttachedToWindow()) begin();
    }

    private void begin() {
        pending = false;
        start = SystemClock.uptimeMillis();
        postOnAnimation(tick);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (pending) begin();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (finished) return;
            invalidate();
            if (SystemClock.uptimeMillis() - start >= (long) (BootAnimation.STILL * 1000)) {
                finished = true;
                Done told = done;
                done = null;
                if (told != null) told.onDone();
                return;
            }
            postOnAnimation(this);
        }
    };

    @Override
    protected void onDraw(Canvas c) {
        float width = getWidth(), height = getHeight();
        float scale = Math.min(width, height);
        // The mark fills its view; the story keeps room under it for the panel's words.
        float unit = still ? scale / (2 * BootAnimation.TILE_HALF) : scale * 0.62f / BootAnimation.WIDTH;
        if (still) {
            // The mark alone: the tile fills the view, its middle the view's.
            animation.drawStill(c, width / 2f, height / 2f - BootAnimation.TILE_Y * unit, unit);
            return;
        }
        float cy = height / 2f - (BootAnimation.TOP + BootAnimation.BOTTOM) / 2 * unit;
        paint.setColor(Color.BLACK);
        c.drawRect(0, 0, width, height, paint);
        float t = Math.min(BootAnimation.STILL, (SystemClock.uptimeMillis() - start) / 1000f);
        animation.draw(c, width / 2f, cy, unit, t);
    }

    @Override
    protected void onDetachedFromWindow() {
        finished = true;
        super.onDetachedFromWindow();
    }
}
