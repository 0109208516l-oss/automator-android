package com.manhazem.automator;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Rules live in SharedPreferences as JSON, so they survive a reboot and an app update. */
public class RuleStore {
    private static final String PREFS = "rules_v1";
    private static final String KEY = "rules";
    private static final String KEY_WATCH = "watch_on";

    private final SharedPreferences prefs;

    public RuleStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<Rule> load() {
        List<Rule> out = new ArrayList<>();
        String raw = prefs.getString(KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) out.add(Rule.fromJson(arr.getJSONObject(i)));
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void save(List<Rule> rules) {
        JSONArray arr = new JSONArray();
        for (Rule r : rules) {
            try {
                arr.put(r.toJson());
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY, arr.toString()).apply();
    }

    public synchronized void put(Rule rule) {
        List<Rule> all = load();
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(rule.id)) {
                all.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) all.add(rule);
        save(all);
    }

    public synchronized void delete(String id) {
        List<Rule> all = load();
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id.equals(id)) all.remove(i);
        save(all);
    }

    public synchronized Rule get(String id) {
        for (Rule r : load()) if (r.id.equals(id)) return r;
        return null;
    }

    /** The system killed the service and brought it back: say it once, without blaming him. */
    public void markSystemRestart() {
        prefs.edit().putBoolean("restarted_by_system", true).apply();
    }

    public boolean takeSystemRestartNotice() {
        boolean was = prefs.getBoolean("restarted_by_system", false);
        if (was) prefs.edit().putBoolean("restarted_by_system", false).apply();
        return was;
    }

    public boolean watchOn() {
        return prefs.getBoolean(KEY_WATCH, false);
    }

    public void setWatchOn(boolean on) {
        prefs.edit().putBoolean(KEY_WATCH, on).apply();
    }
}
