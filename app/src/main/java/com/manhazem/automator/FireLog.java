package com.manhazem.automator;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The app's own record of what fired and why. His phone keeps no notification history, so the only way he can
 * tell why a notification appeared (or why one did not) is for the app to write it down itself: the moment,
 * the battery percentage, whether the charger was in, whether the phone said the charge was finished, which
 * rule, and how many of its actions ran.
 */
public class FireLog {

    private static final String PREFS = "fire_log_v1";
    private static final String KEY = "lines";
    public static final int KEEP = 50;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** One fire, newest first, oldest dropped once there are fifty. */
    public static synchronized void add(Context ctx, String line) {
        if (ctx == null || line == null) return;
        try {
            SharedPreferences p = prefs(ctx);
            String old = p.getString(KEY, "");
            StringBuilder sb = new StringBuilder(line);
            if (old != null && !old.isEmpty()) {
                String[] lines = old.split("\n");
                int keep = Math.min(lines.length, KEEP - 1);
                for (int i = 0; i < keep; i++) sb.append('\n').append(lines[i]);
            }
            p.edit().putString(KEY, sb.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** The three facts he cannot see anywhere else, in his words. */
    public static String facts(int level, boolean plugged, boolean chargingComplete) {
        String b = level < 0 ? "البطارية؟" : "البطارية " + level + "%";
        String c = plugged ? "الشاحن متوصل" : "الشاحن مش متوصل";
        String f = chargingComplete ? "الشحن خلص" : (plugged ? "الشحن لسه شغال" : "مش بيشحن");
        return b + " · " + c + " · " + f;
    }

    public static synchronized String text(Context ctx) {
        try {
            String raw = prefs(ctx).getString(KEY, "");
            return raw == null ? "" : raw;
        } catch (Throwable t) {
            return "";
        }
    }

    public static synchronized void clear(Context ctx) {
        try {
            prefs(ctx).edit().remove(KEY).apply();
        } catch (Throwable ignored) {
        }
    }
}
