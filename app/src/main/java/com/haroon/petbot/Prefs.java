package com.haroon.petbot;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private Prefs() {}

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("pet", Context.MODE_PRIVATE); }
    static boolean b(Context c, String k, boolean d) { return sp(c).getBoolean(k, d); }
    static int i(Context c, String k, int d) { return sp(c).getInt(k, d); }
    static String s(Context c, String k, String d) { return sp(c).getString(k, d); }
    static void put(Context c, String k, boolean v) { sp(c).edit().putBoolean(k, v).apply(); }
    static void put(Context c, String k, int v) { sp(c).edit().putInt(k, v).apply(); }
    static void put(Context c, String k, String v) { sp(c).edit().putString(k, v).apply(); }
}
