package com.haroon.petbot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;

/** Foreground service: owns the overlay window(s), the frame loop and the reminders. */
public class PetService extends Service implements PetEngine.Host {
    static final String ACTION_STOP = "com.haroon.petbot.STOP";
    static final String ACTION_REFRESH = "com.haroon.petbot.REFRESH";
    private static final String CH_FG = "pet_fg", CH_REM = "pet_remind";
    private static final long TICK = 15000;
    static volatile boolean running;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private PetView view;
    private WindowManager.LayoutParams lp;
    private PetEngine eng;
    private Sprites spr;

    private TextView bubble;
    private WindowManager.LayoutParams blp;
    private boolean bubbleShown;
    private final Runnable hideBubble = new Runnable() { @Override public void run() { removeBubble(); } };

    private boolean screenOn = true, looping;
    private long lastNs, offAt;
    private float acc;
    private int lw, lh, lx = Integer.MIN_VALUE, ly = Integer.MIN_VALUE;

    // reminders
    private long accWater, accBreak;
    private boolean pendWater, pendBreak;
    private int lastHour = -1;

    private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!looping || eng == null) return;
            float dt = lastNs == 0 ? 0.016f : (ns - lastNs) / 1e9f;
            lastNs = ns;
            acc += Math.min(dt, 0.1f);
            float minDt = eng.lowPower() ? 0.1f : (eng.calm() ? 1f / 30f : 1f / 60f);
            if (acc >= minDt) {
                float step = Math.min(acc, 0.05f);
                acc = 0;
                try {
                    eng.update(step, System.currentTimeMillis());
                    apply();
                    view.invalidate();
                } catch (Throwable ignored) { }
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private final Runnable tickRun = new Runnable() {
        @Override public void run() { tick(); h.postDelayed(this, TICK); }
    };

    private final BroadcastReceiver screenRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) { screenOn = false; offAt = System.currentTimeMillis(); stopLoop(); }
            else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                screenOn = true;
                if (System.currentTimeMillis() - offAt > 5 * 60000L) accBreak = 0;
                startLoop();
                if (eng != null) eng.hello();
            }
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(a)) {
            Prefs.put(this, "enabled", false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
        startForeground(1, buildNotification());
        if (view == null) create();
        else applyPrefs(false);
        return START_STICKY;
    }

    // ------------------------------------------------------------------ setup

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CH_FG, "Pet running", NotificationManager.IMPORTANCE_MIN));
            nm.createNotificationChannel(new NotificationChannel(CH_REM, "Reminders", NotificationManager.IMPORTANCE_DEFAULT));
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, PetService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH_FG) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.btn_star_big_on).setContentTitle("Pet Bot chal raha hai")
                .setContentText("Settings ke liye tap karo").setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build());
        return b.build();
    }

    private void create() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        spr = new Sprites(this);
        eng = new PetEngine(this, spr);
        measureScreen();
        applyPrefs(true);
        eng.reset();

        view = new PetView(this, eng, new PetView.Listener() {
            @Override public void onLongPress() {
                Intent i = new Intent(PetService.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(i); } catch (Throwable ignored) { }
            }
        });
        lp = new WindowManager.LayoutParams(eng.boxW(), eng.boxH(), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        apply();
        try { wm.addView(view, lp); } catch (Throwable t) { stopSelf(); return; }

        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenRx, f);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        screenOn = pm.isInteractive();
        if (screenOn) startLoop();
        h.postDelayed(tickRun, TICK);
        Prefs.put(this, "enabled", true);
        running = true;
        h.postDelayed(new Runnable() { @Override public void run() { if (eng != null) eng.hello(); } }, 1500);
    }

    private static int overlayType() {
        return Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    @SuppressWarnings("deprecation")
    private void measureScreen() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        boolean land = dm.widthPixels > dm.heightPixels;
        int top = dim("status_bar_height");
        int nav = dim(land ? "navigation_bar_height_landscape" : "navigation_bar_height");
        eng.setScreen(dm.widthPixels, dm.heightPixels, top, dm.heightPixels - (land ? 0 : nav), dm.density);
    }

    private int dim(String name) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private void applyPrefs(boolean first) {
        if (eng == null) return;
        int[] sizes = {64, 84, 108};
        float dpv = getResources().getDisplayMetrics().density;
        float idleH = sizes[Math.max(0, Math.min(2, Prefs.i(this, "size", 1)))] * dpv;
        spr.config(Prefs.s(this, "skin", "bolt"), idleH);
        eng.setSize(idleH);
        float[] spd = {0.7f, 1f, 1.4f};
        eng.speedMul = spd[Math.max(0, Math.min(2, Prefs.i(this, "speed", 1)))];
        eng.textboxBuddy = Prefs.b(this, "textbox", true);
        if (!first) { measureScreen(); }
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (eng == null) return;
        measureScreen();
        eng.reset();
    }

    // ------------------------------------------------------------------ loop

    private void startLoop() {
        if (looping || eng == null) return;
        looping = true; lastNs = 0; acc = 0;
        if (view != null) view.setVisibility(View.VISIBLE);
        Choreographer.getInstance().postFrameCallback(frameCb);
    }

    private void stopLoop() {
        looping = false;
        Choreographer.getInstance().removeFrameCallback(frameCb);
        removeBubble();
    }

    private void apply() {
        int bw = eng.boxW(), bh = eng.boxH();
        int x = Math.round(eng.cx - bw / 2f), y = Math.round(eng.cy - bh / 2f);
        if (bw != lw || bh != lh || x != lx || y != ly) {
            lw = bw; lh = bh; lx = x; ly = y;
            lp.width = bw; lp.height = bh; lp.x = x; lp.y = y;
            try { if (view.isAttachedToWindow()) wm.updateViewLayout(view, lp); } catch (Throwable ignored) { }
        }
        if (bubbleShown) placeBubble();
    }

    // ------------------------------------------------------------------ bubble

    @Override public void say(final String text, final int ms, final boolean force) {
        h.post(new Runnable() {
            @Override public void run() {
                if (!screenOn || eng == null) return;
                if (!force && !Prefs.b(PetService.this, "bubbles", true)) return;
                showBubble(text, Math.min(ms, 12000));
            }
        });
    }

    private void showBubble(String text, int ms) {
        if (bubble == null) {
            bubble = new TextView(this);
            bubble.setTextColor(Color.rgb(30, 35, 55));
            bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            int p = (int) (10 * eng.dp);
            bubble.setPadding(p, (int) (6 * eng.dp), p, (int) (6 * eng.dp));
            bubble.setMaxWidth((int) (eng.sw * 0.7f));
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.WHITE); g.setCornerRadius(16 * eng.dp); g.setStroke((int) (1.5f * eng.dp), Color.rgb(90, 190, 255));
            bubble.setBackground(g);
            blp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            blp.gravity = Gravity.TOP | Gravity.START;
        }
        bubble.setText(text);
        placeBubble();
        try {
            if (!bubbleShown) { wm.addView(bubble, blp); bubbleShown = true; }
            else wm.updateViewLayout(bubble, blp);
        } catch (Throwable ignored) { bubbleShown = false; }
        h.removeCallbacks(hideBubble);
        h.postDelayed(hideBubble, ms);
    }

    private void placeBubble() {
        bubble.measure(View.MeasureSpec.makeMeasureSpec((int) (eng.sw * 0.7f), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int bw = bubble.getMeasuredWidth(), bh = bubble.getMeasuredHeight();
        int pad = (int) (6 * eng.dp);
        int x = Math.round(eng.cx - bw / 2f);
        x = Math.max(pad, Math.min(eng.sw - bw - pad, x));
        int y = Math.round(eng.cy - eng.boxH() / 2f - bh - pad);
        if (y < eng.topY) y = Math.round(eng.cy + eng.boxH() / 2f + pad);
        if (x != blp.x || y != blp.y) {
            blp.x = x; blp.y = y;
            if (bubbleShown) { try { wm.updateViewLayout(bubble, blp); } catch (Throwable ignored) { } }
        }
    }

    private void removeBubble() {
        h.removeCallbacks(hideBubble);
        if (bubbleShown && bubble != null) { try { wm.removeView(bubble); } catch (Throwable ignored) { } }
        bubbleShown = false;
    }

    // ------------------------------------------------------------------ reminders

    @Override public void acknowledged(String kind) {
        if ("water".equals(kind)) { pendWater = false; accWater = 0; }
        if ("break".equals(kind)) { pendBreak = false; accBreak = 0; }
    }

    private void tick() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (!pm.isInteractive() || eng == null) return;
        if (!Prefs.b(this, "reminders", true)) return;
        accWater += TICK; accBreak += TICK;

        long waterMs = Prefs.i(this, "waterMins", 45) * 60000L;
        long breakMs = Prefs.i(this, "breakMins", 60) * 60000L;
        if (Prefs.b(this, "water", true) && accWater >= waterMs && eng.pending == null) {
            pendWater = true; accWater = Math.max(0, waterMs - 5 * 60000L);
            fire("water", "Pani pi lo! 💧", "Thora pani pi lo, body hydrated rakho.");
        } else if (Prefs.b(this, "break", true) && accBreak >= breakMs && eng.pending == null) {
            pendBreak = true; accBreak = Math.max(0, breakMs - 5 * 60000L);
            fire("break", "Break lo! Phone door rakho, aankhein aaram do 😌", "Aankhon ko 5 minute aaram do, thora chal lo.");
        }
        if (Prefs.b(this, "hourly", true)) {
            Calendar c = Calendar.getInstance();
            int hr = c.get(Calendar.HOUR_OF_DAY);
            if (c.get(Calendar.MINUTE) == 0 && hr != lastHour && eng.pending == null) {
                lastHour = hr;
                say(PetEngine.timeText(), 5000, true);
                eng.hello();
            }
        }
    }

    private void fire(String kind, String bubbleText, String notifText) {
        eng.remind(kind, bubbleText);
        if (!Prefs.b(this, "notify", true)) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH_REM) : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.btn_star_big_on).setContentTitle(bubbleText).setContentText(notifText)
                    .setAutoCancel(true).setContentIntent(open);
            nm.notify(kind.hashCode(), b.build());
        } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------ teardown

    @Override public void onDestroy() {
        running = false;
        stopLoop();
        h.removeCallbacksAndMessages(null);
        try { unregisterReceiver(screenRx); } catch (Throwable ignored) { }
        if (view != null) { try { wm.removeView(view); } catch (Throwable ignored) { } view = null; }
        removeBubble();
        eng = null;
        super.onDestroy();
    }
}
