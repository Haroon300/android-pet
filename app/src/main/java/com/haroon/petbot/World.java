package com.haroon.petbot;

import android.graphics.RectF;

/** Shared snapshot of "things the pet can stand on", written by the accessibility service. */
final class World {
    private World() {}

    static final RectF[] NONE = new RectF[0];
    static volatile RectF[] icons = NONE;    // app icons / buttons
    static volatile RectF[] fields = NONE;   // text boxes (rectangles only, never their content)
    static volatile long typedAt = 0;        // last time ANY text changed (no content stored)
    static volatile boolean connected = false;

    static void set(RectF[] i, RectF[] f) { icons = i; fields = f; }
    static void clear() { icons = NONE; fields = NONE; }

    /** Finds a rect that is (almost) the same as r; returns it or null. */
    static RectF find(RectF r, boolean field, float tol) {
        RectF[] a = field ? fields : icons;
        RectF best = null; float bd = tol * 4f;
        for (RectF q : a) {
            float d = Math.abs(q.left - r.left) + Math.abs(q.top - r.top)
                    + Math.abs(q.right - r.right) + Math.abs(q.bottom - r.bottom);
            if (d < bd) { bd = d; best = q; }
        }
        return best;
    }
}
