package com.haroon.petbot;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Draws the current frame, rotated to the surface the pet is standing on. Also handles touch. */
final class PetView extends View {
    interface Listener { void onLongPress(); }

    private final PetEngine e;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Listener listener;
    private float downX, downY;
    private boolean moved, longFired;
    private long lastClick;
    private final Runnable longRun = new Runnable() {
        @Override public void run() {
            if (!moved) { longFired = true; listener.onLongPress(); }
        }
    };

    PetView(Context c, PetEngine e, Listener l) {
        super(c);
        this.e = e; this.listener = l;
    }

    @Override protected void onDraw(Canvas c) {
        Bitmap b = e.spr.get(e.frame);
        if (b == null) return;
        c.save();
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.rotate(e.theta);
        if (e.flip) c.scale(-1f, 1f);
        c.drawBitmap(b, -b.getWidth() / 2f, e.H / 2f - b.getHeight(), paint);
        c.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float rx = ev.getRawX(), ry = ev.getRawY();
        long now = System.currentTimeMillis();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = rx; downY = ry; moved = false; longFired = false;
                postDelayed(longRun, 700);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!moved && Math.hypot(rx - downX, ry - downY) > 10 * e.dp) {
                    moved = true; removeCallbacks(longRun);
                    e.dragStart(downX, downY, now);
                }
                if (moved) e.dragMove(rx, ry, now);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longRun);
                if (moved) e.dragEnd(now);
                else if (!longFired && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    boolean dbl = now - lastClick < 350;
                    lastClick = dbl ? 0 : now;
                    e.click(dbl, now);
                }
                moved = false;
                return true;
            default:
                return true;
        }
    }
}
