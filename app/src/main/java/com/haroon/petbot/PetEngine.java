package com.haroon.petbot;

import android.graphics.RectF;

import java.text.DateFormat;
import java.util.Date;
import java.util.Random;

/**
 * All pet behaviour: walking around icon edges / screen edges, climbing, hanging, jumping between
 * surfaces, falling, drag + throw, reactions. No Android views in here - the service just reads
 * cx, cy, theta, flip, frame and draws.
 *
 * A "surface" is the outline (perimeter) of a rectangle. Icons / text boxes are outside surfaces
 * (pet walks on the top, down the sides, hangs under the bottom). The screen is an inside surface
 * (floor, walls, ceiling). Position on a surface = distance s along the perimeter, clockwise
 * from the top-left corner.
 */
final class PetEngine {

    interface Host {
        void say(String text, int ms, boolean force);
        void acknowledged(String kind);
    }

    static final int ON = 0, JUMP = 1, AIR = 2, DRAG = 3;
    static final int IDLE = 0, WALK = 1, RUN = 2, SIT = 3, WAVE = 4, DANCE = 5, SLEEP = 6, LAUGH = 7, HOP = 8;

    final Host host;
    final Sprites spr;
    final Random rnd = new Random();

    // metrics (pixels)
    float dp = 3f, H = 200f, W = 180f;
    int sw = 1080, sh = 1920, topY = 60, floorY = 1800;
    float speedMul = 1f;
    boolean textboxBuddy = true;
    final RectF screen = new RectF();

    // output state
    int mode = AIR;
    float cx, cy, theta;
    boolean flip;
    String frame = "idle";

    // surface state
    final RectF rect = new RectF();
    boolean inside, onField;
    float s;
    int dir = 1;

    // current behaviour
    int act = IDLE;
    float actT, actDur = 1f;
    float stride;
    long lastChat, lastTouch;
    String pending;               // reminder waiting for a tap ("water" / "break")

    // jump
    float jt, jT, jx0, jy0, jx1, jy1, jth0, jth1, jarc;
    final RectF jRect = new RectF();
    boolean jIn, jFld;
    float jS;

    // air / drag
    float vx, vy, spin;
    float dragOffX, dragOffY;
    final float[] tx = new float[8], ty = new float[8];
    final long[] tt = new long[8];
    int tn;

    // segment scratch (filled by seg())
    int sSeg;
    float sCx, sCy, sNx, sNy, sTx, sTy, sTh;

    PetEngine(Host host, Sprites spr) { this.host = host; this.spr = spr; }

    // ---------------------------------------------------------------- setup

    void setScreen(int w, int h, int top, int floor, float density) {
        sw = w; sh = h; topY = top; floorY = floor; dp = density;
        screen.set(0, topY, sw, floorY);
    }

    void setSize(float idleH) { H = idleH; W = idleH * 0.9f; }

    void reset() {
        cx = sw / 2f; cy = topY + H; vx = vy = spin = 0; theta = 0; mode = AIR; act = IDLE;
    }

    // ---------------------------------------------------------------- geometry

    private void seg(RectF r, boolean in, float sIn) {
        float w = r.width(), h = r.height(), P = 2 * (w + h);
        float q = ((sIn % P) + P) % P;
        float ox, oy;
        if (q < w) { sSeg = 0; sCx = r.left + q; sCy = r.top; ox = 0; oy = -1; sTx = 1; sTy = 0; }
        else if (q < w + h) { sSeg = 1; sCx = r.right; sCy = r.top + (q - w); ox = 1; oy = 0; sTx = 0; sTy = 1; }
        else if (q < 2 * w + h) { sSeg = 2; sCx = r.right - (q - w - h); sCy = r.bottom; ox = 0; oy = 1; sTx = -1; sTy = 0; }
        else { sSeg = 3; sCx = r.left; sCy = r.bottom - (q - 2 * w - h); ox = -1; oy = 0; sTx = 0; sTy = -1; }
        sNx = in ? -ox : ox; sNy = in ? -oy : oy;
        float px = sCx, py = sCy;
        float fx = -sNx, fy = -sNy;
        sTh = (float) Math.toDegrees(Math.atan2(-fx + 0f, fy));
        sCx = px + sNx * H / 2f; sCy = py + sNy * H / 2f;
    }

    /** s value for a point on segment sg of r; along = x (top/bottom) or y (sides). */
    private static float sOn(RectF r, int sg, float along) {
        float w = r.width(), h = r.height();
        switch (sg) {
            case 0: return clamp(along - r.left, 0, w);
            case 1: return w + clamp(along - r.top, 0, h);
            case 2: return w + h + clamp(r.right - along, 0, w);
            default: return 2 * w + h + clamp(r.bottom - along, 0, h);
        }
    }

    private static float clamp(float v, float a, float b) { return v < a ? a : (v > b ? b : v); }

    private void place(float off) {
        seg(rect, inside, s);
        cx = sCx + sNx * off; cy = sCy + sNy * off; theta = sTh;
    }

    private boolean flat() { return sNy < -0.5f; }
    private boolean hanging() { return sNy > 0.5f; }

    // ---------------------------------------------------------------- update

    void update(float dt, long now) {
        switch (mode) {
            case ON: updateOn(dt, now); break;
            case JUMP: updateJump(dt); break;
            case AIR: updateAir(dt); break;
            default: // DRAG
                theta *= 0.8f; frame = "surprised"; break;
        }
    }

    boolean lowPower() { return mode == ON && (act == SLEEP); }
    boolean calm() { return mode == ON && (act == IDLE || act == SIT || act == SLEEP); }

    private void updateOn(float dt, long now) {
        if (!inside) {
            RectF m = World.find(rect, onField, 10 * dp);
            if (m == null) { fall("Oops! 😮"); return; }
            rect.set(m);
        }
        actT += dt;
        float sp = 0;
        if (act == WALK) sp = 0.67f * H * speedMul;
        else if (act == RUN) sp = 1.8f * H * speedMul;
        if (sp > 0) {
            s += dir * sp * dt;
            stride += sp * dt / ((act == RUN ? 1.15f : 0.68f) * H);
        }
        float off = 0;
        if (act == HOP) off = (float) Math.sin(Math.min(1f, actT / actDur) * Math.PI) * 0.45f * H;
        else if (act == LAUGH || act == DANCE) off = Math.abs((float) Math.sin(actT * 9)) * 0.05f * H;
        if (sp > 0) {   // per-frame bounce so the single-leg run cycle reads as running
            int gf = (int) ((((stride % 1f) + 1f) % 1f) * 4f);
            float[] gb = act == RUN ? new float[]{0f, 0.015f, -0.07f, 0.005f} : new float[]{0f, 0.01f, -0.01f, 0.005f};
            off += -gb[gf] * H;
        }
        place(off);
        if (sp > 0) {
            float rad = (float) Math.toRadians(theta);
            flip = (sTx * dir * (float) Math.cos(rad) + sTy * dir * (float) Math.sin(rad)) < 0;
        }
        frame = chooseFrame(now);
        if (actT >= actDur) nextAct(now);
    }

    private String chooseFrame(long now) {
        if (onField && now - World.typedAt < 1500) return ((now / 450) % 2 == 0) ? "lookR" : "lookL";
        switch (act) {
            case WALK:
            case RUN: {
                int f = (int) ((((stride % 1f) + 1f) % 1f) * 4f);
                return (act == RUN ? "run" : "walk") + f;
            }
            case WAVE: return new String[]{"wave1", "wave2", "wave3", "wave2"}[((int) (actT * 5)) % 4];
            case DANCE: return (((int) (actT * 3.5f)) % 2 == 0) ? "danceWave" : "danceB";
            case LAUGH: return (((int) (actT * 4)) % 2 == 0) ? "laugh" : "joy";
            case HOP: return "jump";
            case SIT:
                if (hanging()) return "cheer";
                if (!flat()) return "idle";
                return (((int) (actT / 1.1f)) % 3 == 2) ? "sitHappy" : "sit";
            case SLEEP: return flat() ? "sitAsleep" : "idle";
            default: {
                if (hanging()) return "cheer";
                float ph = (now % 5000) / 1000f;
                if (ph < 0.15f) return "blink";
                if (ph > 3f && ph < 3.8f) return "lookL";
                if (ph > 4f && ph < 4.6f) return "lookR";
                return "idle";
            }
        }
    }

    private void nextAct(long now) {
        boolean fl = flat();
        boolean fields = World.fields.length > 0 && textboxBuddy;
        // IDLE, WALK, RUN, SIT, WAVE, DANCE, SLEEP, LAUGH, HOP, JUMP
        float[] w = {
                8, 26, 12, fl ? 14 : 0, 4, fl ? 5 : 0,
                (fl && now - lastTouch > 60000) ? 2.5f : 0, 4, fl ? 5 : 0, 26
        };
        float tot = 0;
        for (float x : w) tot += x;
        float r = rnd.nextFloat() * tot;
        int k = 0;
        for (; k < w.length - 1; k++) { if (r < w[k]) break; r -= w[k]; }
        actT = 0;
        switch (k) {
            case 0: act = IDLE; actDur = 1f + rnd.nextFloat() * 1.5f; break;
            case 1: act = WALK; actDur = 1.5f + rnd.nextFloat() * 2.5f; dir = rnd.nextBoolean() ? 1 : -1; break;
            case 2: act = RUN; actDur = 1f + rnd.nextFloat() * 1.5f; dir = rnd.nextBoolean() ? 1 : -1; break;
            case 3: act = SIT; actDur = 3f + rnd.nextFloat() * 4f; break;
            case 4: act = WAVE; actDur = 1.8f; chat("Hi! 👋", 0.5f); break;
            case 5: act = DANCE; actDur = 2.6f; chat("Dance time! 💃", 0.6f); break;
            case 6: act = SLEEP; actDur = 9f + rnd.nextFloat() * 8f; chat("Zzz... 😴", 1f); break;
            case 7: act = LAUGH; actDur = 1.6f; chat("Hehe 😄", 0.5f); break;
            case 8: act = HOP; actDur = 0.7f; break;
            default:
                act = IDLE; actDur = 0.5f;
                if (!startJump(fields && rnd.nextFloat() < 0.4f)) { actDur = 1f; }
                break;
        }
    }

    // ---------------------------------------------------------------- jumping

    boolean startJump(boolean wantField) {
        RectF[] ic = World.icons, fl = World.fields;
        for (int tries = 0; tries < 12; tries++) {
            RectF r; boolean in = false, fld = false;
            float pick = rnd.nextFloat();
            if (wantField && fl.length > 0) { r = fl[rnd.nextInt(fl.length)]; fld = true; }
            else if (ic.length > 0 && pick < 0.8f) { r = ic[rnd.nextInt(ic.length)]; }
            else { r = screen; in = true; }
            float q = rnd.nextFloat();
            int sg;
            if (in) sg = q < 0.4f ? 2 : q < 0.6f ? 1 : q < 0.8f ? 3 : 0;
            else if (fld) sg = 0;
            else sg = q < 0.55f ? 0 : q < 0.7f ? 1 : q < 0.85f ? 3 : 2;
            float a = 0.2f + 0.6f * rnd.nextFloat();
            float along = (sg % 2 == 0) ? r.left + r.width() * a : r.top + r.height() * a;
            float sT = sOn(r, sg, along);
            seg(r, in, sT);
            if (sCx < 0 || sCx > sw || sCy < topY || sCy > floorY + H * 0.3f) continue;
            float dist = (float) Math.hypot(sCx - cx, sCy - cy);
            if (dist < H * 0.8f) continue;
            jx0 = cx; jy0 = cy; jth0 = theta;
            jx1 = sCx; jy1 = sCy; jth1 = sTh;
            jRect.set(r); jIn = in; jFld = fld; jS = sT;
            jT = Math.min(0.95f, 0.38f + dist / (dp * 1700f));
            jarc = Math.min(0.45f * dist, 140 * dp) + 0.3f * H;
            jt = 0; mode = JUMP; flip = jx1 < jx0;
            return true;
        }
        return false;
    }

    private void updateJump(float dt) {
        jt += dt;
        float u = Math.min(1f, jt / jT);
        cx = jx0 + (jx1 - jx0) * u;
        cy = jy0 + (jy1 - jy0) * u - jarc * 4f * u * (1f - u);
        float e = u * u * (3f - 2f * u);
        float d = ((jth1 - jth0 + 540f) % 360f) - 180f;
        theta = jth0 + d * e;
        frame = u < 0.12f ? "crouch" : (u > 0.9f ? "jump" : (Math.abs(d) > 120f ? "flip" : "jump"));
        if (u >= 1f) landOnRect(jRect, jIn, jS, jFld);
    }

    private void landOnRect(RectF r, boolean in, float sPos, boolean fld) {
        rect.set(r); inside = in; s = sPos; onField = fld;
        dir = rnd.nextBoolean() ? 1 : -1;
        mode = ON; act = IDLE; actT = 0; actDur = 0.5f + rnd.nextFloat();
        place(0);
        frame = "idle";
    }

    // ---------------------------------------------------------------- air (fall / throw)

    private void fall(String msg) {
        mode = AIR; vx = 0; vy = 0; spin = 0;
        chat(msg, 1f);
    }

    private void updateAir(float dt) {
        vy += 1800f * dp * dt;
        float prevFeet = cy + H / 2f;
        cx += vx * dt; cy += vy * dt; theta += spin * dt;
        spin *= (1f - Math.min(1f, dt * 0.8f));
        float hw = W / 2f, hh = H / 2f;
        if (cx < hw) { cx = hw; vx = -vx * 0.55f; spin = -spin * 0.6f; }
        if (cx > sw - hw) { cx = sw - hw; vx = -vx * 0.55f; spin = -spin * 0.6f; }
        if (cy < topY + hh) { cy = topY + hh; vy = Math.abs(vy) * 0.4f; }
        if (vy > 0) {
            float feet = cy + hh;
            if (landOnTop(World.icons, false, prevFeet, feet)) return;
            if (landOnTop(World.fields, true, prevFeet, feet)) return;
        }
        if (cy >= floorY - hh) {
            cy = floorY - hh;
            landOnRect(screen, true, sOn(screen, 2, cx), false);
            frame = "surprised";
            chat("Uff! 😅", 0.4f);
            return;
        }
        frame = Math.abs(spin) > 200f ? "flip" : "jump";
        flip = vx < 0;
    }

    private boolean landOnTop(RectF[] arr, boolean fld, float prevFeet, float feet) {
        for (RectF r : arr) {
            if (prevFeet <= r.top + 3 * dp && feet >= r.top && cx > r.left + 6 * dp && cx < r.right - 6 * dp) {
                landOnRect(r, false, sOn(r, 0, cx), fld);
                chat("Yay, upar aa gaya! 😎", 0.4f);
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- touch

    void dragStart(float x, float y, long now) {
        mode = DRAG; lastTouch = now; act = IDLE;
        dragOffX = cx - x; dragOffY = cy - y; tn = 0;
        pushTrail(x, y, now);
        chat("Arre arre! 😯", 0.5f);
    }

    void dragMove(float x, float y, long now) {
        cx = clamp(x + dragOffX, W / 2f, sw - W / 2f);
        cy = clamp(y + dragOffY, topY + H / 2f, floorY - H / 2f);
        pushTrail(x, y, now);
    }

    private void pushTrail(float x, float y, long now) {
        if (tn == tx.length) {
            System.arraycopy(tx, 1, tx, 0, tn - 1); System.arraycopy(ty, 1, ty, 0, tn - 1);
            System.arraycopy(tt, 1, tt, 0, tn - 1); tn--;
        }
        tx[tn] = x; ty[tn] = y; tt[tn] = now; tn++;
    }

    void dragEnd(long now) {
        float vxx = 0, vyy = 0;
        if (tn >= 2) {
            int i0 = tn - 1;
            while (i0 > 0 && now - tt[i0 - 1] < 110) i0--;
            float dtS = Math.max(0.016f, (tt[tn - 1] - tt[i0]) / 1000f);
            vxx = (tx[tn - 1] - tx[i0]) / dtS; vyy = (ty[tn - 1] - ty[i0]) / dtS;
        }
        float max = 3200f * dp;
        float sp = (float) Math.hypot(vxx, vyy);
        if (sp > max) { vxx *= max / sp; vyy *= max / sp; sp = max; }
        vx = vxx * 1.1f; vy = vyy * 1.1f;
        spin = sp > 500 * dp ? Math.signum(vx == 0 ? 1 : vx) * Math.min(720f, 200f + sp / (dp * 4f)) : 0;
        mode = AIR;
        if (sp > 500 * dp) chat("Wheee! 🚀", 0.9f);
    }

    void click(boolean dbl, long now) {
        lastTouch = now;
        if (mode != ON) return;
        actT = 0;
        if (pending != null) {
            String k = pending; pending = null;
            act = WAVE; actDur = 2.2f;
            host.say("Shukriya! 😊", 2500, true);
            host.acknowledged(k);
            return;
        }
        if (act == SLEEP) {
            act = IDLE; actDur = 1f; host.say("Uff.. meri neend kharab kar di 😤", 2500, false);
            return;
        }
        if (dbl) {
            if (startJump(rnd.nextBoolean())) host.say("Wheee! 🤸", 2000, false);
            else { act = DANCE; actDur = 2.5f; }
            return;
        }
        switch (rnd.nextInt(6)) {
            case 0: act = LAUGH; actDur = 1.8f; host.say("Hehe! 😄", 2000, false); break;
            case 1: act = HOP; actDur = 0.7f; host.say("Boing! 🦘", 1800, false); break;
            case 2: act = WAVE; actDur = 2f; host.say("Hi! 👋", 2000, false); break;
            case 3: act = WAVE; actDur = 2.4f; host.say(timeText(), 3500, false); break;
            case 4: act = LAUGH; actDur = 1.8f; host.say("Gudgudi mat karo! 🤭", 2200, false); break;
            default: act = DANCE; actDur = 2.4f; host.say("Party! 🎉", 2000, false); break;
        }
    }

    // ---------------------------------------------------------------- misc

    void remind(String kind, String text) {
        pending = kind;
        if (mode == ON) { act = WAVE; actT = 0; actDur = 3.5f; }
        host.say(text, 9000, true);
    }

    void hello() {
        if (mode == ON) { act = WAVE; actT = 0; actDur = 2f; }
    }

    static String timeText() {
        return "Abhi " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date()) + " ho rahe hain ⏰";
    }

    private void chat(String t, float prob) {
        long now = System.currentTimeMillis();
        if (now - lastChat < 12000 || rnd.nextFloat() > prob) return;
        lastChat = now;
        host.say(t, 2600, false);
    }

    // window size the service should use
    boolean sideways() { return mode == ON && Math.abs(Math.sin(Math.toRadians(theta))) > 0.5f; }
    int boxW() { return mode == ON ? Math.round((sideways() ? H : W) * 1.1f) : Math.round(Math.max(W, H) * 1.3f); }
    int boxH() { return mode == ON ? Math.round((sideways() ? W : H) * 1.1f) : Math.round(Math.max(W, H) * 1.3f); }
}
