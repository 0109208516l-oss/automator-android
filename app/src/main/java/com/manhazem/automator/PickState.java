package com.manhazem.automator;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * What the file picker was opened for. The phone can kill this app while the picker is in front of it (MIUI
 * does it constantly), and the picked file comes back to a fresh activity: without this, the copy is written
 * into the app and no rule ever points at it, which looks exactly like "it still cannot open my clip".
 */
public class PickState {

    private static final String PREFS = "pick_state_v1";
    private static final String KEY_RULE = "rule";
    private static final String KEY_ACTION = "action";
    private static final String KEY_URI = "uri";
    private static final String KEY_NAME = "name";
    private static final String KEY_PATH = "path";
    private static final String KEY_FORM = "form_was_open";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void save(Context ctx, String ruleId, int actionIndex, boolean formWasOpen) {
        prefs(ctx).edit()
                .putString(KEY_RULE, ruleId == null ? "" : ruleId)
                .putInt(KEY_ACTION, actionIndex)
                .putBoolean(KEY_FORM, formWasOpen)
                .apply();
    }

    public static int actionIndex(Context ctx) {
        return prefs(ctx).getInt(KEY_ACTION, -1);
    }

    public static String ruleId(Context ctx) {
        return prefs(ctx).getString(KEY_RULE, "");
    }

    public static String uri(Context ctx) {
        return prefs(ctx).getString(KEY_URI, "");
    }

    public static String name(Context ctx) {
        return prefs(ctx).getString(KEY_NAME, "");
    }

    public static String path(Context ctx) {
        return prefs(ctx).getString(KEY_PATH, "");
    }

    public static boolean formWasOpen(Context ctx) {
        return prefs(ctx).getBoolean(KEY_FORM, false);
    }

    public static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }
}
