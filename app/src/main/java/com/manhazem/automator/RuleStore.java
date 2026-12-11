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
    private static final String KEY_RUNS = "runs";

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

    /** The last few things the rules did, newest first, so a call or a message is never a mystery. */
    public synchronized void addRun(String line) {
        try {
            JSONArray arr = new JSONArray();
            arr.put(line);
            String raw = prefs.getString(KEY_RUNS, "");
            if (raw != null && !raw.isEmpty()) {
                JSONArray old = new JSONArray(raw);
                for (int i = 0; i < old.length() && arr.length() < 5; i++) arr.put(old.getString(i));
            }
            prefs.edit().putString(KEY_RUNS, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public synchronized List<String> recentRuns() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_RUNS, "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(arr.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void clearRuns() {
        prefs.edit().remove(KEY_RUNS).apply();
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
