package com.yasamdev.keyboardai;

import android.content.Context;
import android.content.SharedPreferences;

/** Penyimpanan lokal: alamat server, key, dan tingkatan (vip/user). */
final class Prefs {
    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("yasam_kb", Context.MODE_PRIVATE); }
    static String server(Context c) { return sp(c).getString("server", ""); }
    static String key(Context c) { return sp(c).getString("key", ""); }
    static String tier(Context c) { return sp(c).getString("tier", ""); }
    static void save(Context c, String server, String key, String tier) {
        sp(c).edit().putString("server", server).putString("key", key).putString("tier", tier).apply();
    }
    static void clear(Context c) { sp(c).edit().clear().apply(); }
    static boolean ready(Context c) { return !server(c).isEmpty() && !tier(c).isEmpty(); }
    static boolean isVip(Context c) { return "vip".equals(tier(c)); }
}
