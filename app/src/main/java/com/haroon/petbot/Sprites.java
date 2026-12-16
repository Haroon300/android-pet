package com.haroon.petbot;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.InputStream;
import java.util.HashMap;

/** Loads the robot artwork frames from assets, pre-scaled to the on-screen size. */
final class Sprites {
    private final AssetManager am;
    private final HashMap<String, Bitmap> cache = new HashMap<>();
    private String skin = "bolt";
    private float targetH = 200;
    private float scale = 0;

    Sprites(Context c) { am = c.getAssets(); }

    synchronized void config(String skin, float idleHeightPx) {
        if (!skin.equals(this.skin) || Math.abs(idleHeightPx - targetH) > 0.5f) {
            this.skin = skin; this.targetH = idleHeightPx; this.scale = 0;
            for (Bitmap b : cache.values()) b.recycle();
            cache.clear();
        }
    }

    private Bitmap raw(String name) {
        try (InputStream in = am.open("sprites/" + skin + "/" + name + ".webp")) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) { return null; }
    }

    synchronized Bitmap get(String name) {
        Bitmap b = cache.get(name);
        if (b != null) return b;
        if (scale == 0) {
            Bitmap idle = raw("idle");
            if (idle == null) return null;
            scale = targetH / idle.getHeight();
        }
        Bitmap r = raw(name);
        if (r == null) r = raw("idle");
        if (r == null) return null;
        int w = Math.max(1, Math.round(r.getWidth() * scale));
        int h = Math.max(1, Math.round(r.getHeight() * scale));
        Bitmap s = Bitmap.createScaledBitmap(r, w, h, true);
        if (s != r) r.recycle();
        cache.put(name, s);
        return s;
    }
}
