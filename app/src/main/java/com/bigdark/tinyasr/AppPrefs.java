package com.bigdark.tinyasr;

import android.content.Context;
import android.content.SharedPreferences;

public final class AppPrefs {
    private static final String NAME = "tinyasr_prefs";
    private static final String KEY_LANG = "language";
    private static final String KEY_LIVE = "live_mode";
    private static final String KEY_THREADS = "threads";
    private static final String KEY_X = "capsule_x";
    private static final String KEY_Y = "capsule_y";
    private static final String KEY_COLLAPSED = "collapsed";

    private AppPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static String getLanguage(Context ctx) {
        String lang = prefs(ctx).getString(KEY_LANG, "fa");
        return "en".equals(lang) ? "en" : "fa";
    }

    public static void setLanguage(Context ctx, String lang) {
        prefs(ctx).edit().putString(KEY_LANG, "en".equals(lang) ? "en" : "fa").apply();
    }

    public static boolean isLiveMode(Context ctx) {
        return prefs(ctx).getBoolean(KEY_LIVE, true);
    }

    public static void setLiveMode(Context ctx, boolean live) {
        prefs(ctx).edit().putBoolean(KEY_LIVE, live).apply();
    }

    public static int getThreads(Context ctx) {
        return prefs(ctx).getInt(KEY_THREADS, 0); // 0 = auto big cores
    }

    public static void setThreads(Context ctx, int threads) {
        prefs(ctx).edit().putInt(KEY_THREADS, Math.max(0, Math.min(8, threads))).apply();
    }

    public static int getCapsuleX(Context ctx, int fallback) {
        return prefs(ctx).getInt(KEY_X, fallback);
    }

    public static int getCapsuleY(Context ctx, int fallback) {
        return prefs(ctx).getInt(KEY_Y, fallback);
    }

    public static void setCapsulePos(Context ctx, int x, int y) {
        prefs(ctx).edit().putInt(KEY_X, x).putInt(KEY_Y, y).apply();
    }

    public static boolean isCollapsed(Context ctx) {
        return prefs(ctx).getBoolean(KEY_COLLAPSED, false);
    }

    public static void setCollapsed(Context ctx, boolean collapsed) {
        prefs(ctx).edit().putBoolean(KEY_COLLAPSED, collapsed).apply();
    }
}
