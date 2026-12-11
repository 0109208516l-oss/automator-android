package com.manhazem.automator;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

/**
 * Every step of choosing his clip and copying it in, written down where he can read it and copy it out of
 * the app. He has no computer, so the log has to live in the app itself: a screen he can screenshot, and a
 * button that puts the whole thing on the clipboard for him to paste into a message.
 */
public class PickLog {

    private static final String TAG = "AutomatorPick";
    private static final String PREFS = "pick_log_v1";
    private static final String KEY = "lines";
    private static final int KEEP = 80;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** One step. Newest first, oldest dropped once the list is long enough. */
    public static synchronized void step(Context ctx, String line) {
        String stamp = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
        String entry = stamp + "  " + line;
        try {
            Log.i(TAG, entry);
        } catch (Throwable ignored) {
        }
        if (ctx == null) return;
        try {
            SharedPreferences p = prefs(ctx);
            String old = p.getString(KEY, "");
            StringBuilder sb = new StringBuilder(entry);
            if (old != null && !old.isEmpty()) {
                String[] lines = old.split("\n");
                int keep = Math.min(lines.length, KEEP - 1);
                for (int i = 0; i < keep; i++) sb.append('\n').append(lines[i]);
            }
            p.edit().putString(KEY, sb.toString()).apply();
        } catch (Throwable ignored) {
        }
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
