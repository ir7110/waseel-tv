package com.ir7110.wassel;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

public final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("waseel", Context.MODE_PRIVATE);
    }

    public static String token(Context c) {
        String t = sp(c).getString("token", null);
        if (t == null) {
            t = newToken();
            sp(c).edit().putString("token", t).apply();
        }
        return t;
    }

    public static String resetToken(Context c) {
        String t = newToken();
        sp(c).edit().putString("token", t).apply();
        return t;
    }

    private static String newToken() {
        String a = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append(a.charAt(r.nextInt(a.length())));
        return b.toString();
    }

    public static boolean autoShow(Context c) { return sp(c).getBoolean("autoShow", true); }
    public static void setAutoShow(Context c, boolean v) { sp(c).edit().putBoolean("autoShow", v).apply(); }

    public static int sort(Context c) { return sp(c).getInt("sort", 0); }
    public static void setSort(Context c, int v) { sp(c).edit().putInt("sort", v).apply(); }

    public static boolean thumbs(Context c) { return sp(c).getBoolean("thumbs", true); }
    public static void setThumbs(Context c, boolean v) { sp(c).edit().putBoolean("thumbs", v).apply(); }
}
