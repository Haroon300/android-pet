package com.haroon.petbot;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tells the pet WHERE icons and text boxes are (rectangles only).
 * It never reads, stores or sends what you type; password fields are skipped.
 */
public class PetAccessibilityService extends AccessibilityService {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Set<String> launchers = new HashSet<>();
    private long lastScan;
    private boolean queued;
    private float dp = 3f;
    private int sw = 1080, sh = 1920, nodes;

    private final Runnable scanRun = new Runnable() {
        @Override public void run() { queued = false; lastScan = System.currentTimeMillis(); try { scan(); } catch (Throwable ignored) { } }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        dp = dm.density;
        loadLaunchers();
        World.connected = true;
        if (Prefs.b(this, "enabled", false) && Settings.canDrawOverlays(this)) {
            Intent s = new Intent(this, PetService.class);
            try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s); } catch (Throwable ignored) { }
        }
        schedule();
    }

    private void loadLaunchers() {
        launchers.clear();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : getPackageManager().queryIntentActivities(home, 0)) launchers.add(ri.activityInfo.packageName);
    }

    @Override public boolean onUnbind(Intent intent) { World.connected = false; World.clear(); return super.onUnbind(intent); }
    @Override public void onInterrupt() { }

    @Override public void onAccessibilityEvent(AccessibilityEvent ev) {
        if (ev == null) return;
        int t = ev.getEventType();
        if (t == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) { World.typedAt = System.currentTimeMillis(); return; }
        schedule();
    }

    private void schedule() {
        if (queued) return;
        queued = true;
        long wait = Math.max(0, 350 - (System.currentTimeMillis() - lastScan));
        h.postDelayed(scanRun, wait);
    }

    private void scan() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        CharSequence pk = root.getPackageName();
        String pkg = pk == null ? "" : pk.toString();
        if (pkg.equals("com.android.systemui")) { World.clear(); recycle(root); return; }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        sw = dm.widthPixels; sh = dm.heightPixels;
        boolean launcher = launchers.contains(pkg);
        boolean all = Prefs.b(this, "allApps", false);
        List<RectF> icons = new ArrayList<>(), fields = new ArrayList<>();
        nodes = 0;
        walk(root, 0, launcher, all, icons, fields, new Rect());
        recycle(root);
        World.set(icons.toArray(new RectF[0]), Prefs.b(this, "textbox", true) ? fields.toArray(new RectF[0]) : World.NONE);
    }

    private void walk(AccessibilityNodeInfo n, int depth, boolean launcher, boolean all,
                      List<RectF> icons, List<RectF> fields, Rect tmp) {
        if (n == null || depth > 16 || nodes++ > 900) return;
        if (n.isVisibleToUser()) {
            n.getBoundsInScreen(tmp);
            float w = tmp.width(), hgt = tmp.height();
            if (n.isEditable() && !n.isPassword()) {
                if (w > 80 * dp && hgt > 24 * dp && hgt < 260 * dp && fields.size() < 8) fields.add(new RectF(tmp));
            } else if ((launcher || all) && (n.isClickable() || n.isLongClickable())) {
                boolean labelled = n.getText() != null || n.getContentDescription() != null;
                boolean sizeOk = w >= 36 * dp && w <= 130 * dp && hgt >= 36 * dp && hgt <= 150 * dp;
                if (sizeOk && (labelled || all) && tmp.centerX() > 0 && tmp.centerX() < sw && icons.size() < 90) addIcon(icons, new RectF(tmp));
            }
        }
        int c = n.getChildCount();
        for (int i = 0; i < c; i++) {
            AccessibilityNodeInfo ch = n.getChild(i);
            if (ch == null) continue;
            walk(ch, depth + 1, launcher, all, icons, fields, tmp);
            recycle(ch);
        }
    }

    private void addIcon(List<RectF> list, RectF r) {
        for (RectF q : list) {
            RectF i = new RectF();
            if (i.setIntersect(q, r)) {
                float a = i.width() * i.height();
                float m = Math.min(q.width() * q.height(), r.width() * r.height());
                if (a > 0.6f * m) return; // duplicate / nested container
            }
        }
        list.add(r);
    }

    @SuppressWarnings("deprecation")
    private static void recycle(AccessibilityNodeInfo n) {
        if (Build.VERSION.SDK_INT < 33) { try { n.recycle(); } catch (Throwable ignored) { } }
    }
}
