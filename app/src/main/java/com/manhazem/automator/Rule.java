package com.manhazem.automator;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** One rule the user typed in: when this happens, do that. Plain data, no Android imports. */
public class Rule {
    public static final String BATTERY_BELOW = "battery_below";
    public static final String BATTERY_ABOVE = "battery_above";
    public static final String CHARGER_ON = "charger_on";
    public static final String CHARGER_OFF = "charger_off";
    public static final String MISSED_CALL = "missed_call";
    public static final String TIME = "time";

    public static final String CALL = "call";
    public static final String SMS = "sms";
    public static final String SOUND = "sound";
    public static final String VIBRATE = "vibrate";
    public static final String CLIP = "clip";     // old name for «يعمل صوت» with a file; kept for old rules

    public String id = UUID.randomUUID().toString();
    public boolean enabled = true;
    public String trigger = BATTERY_BELOW;
    public int pct = 10;              // battery percentage for the two battery triggers
    public String number = "";        // the caller the missed-call rule watches for (empty = any)
    public int minuteOfDay = 7 * 60;  // time trigger, minutes from midnight
    public boolean daily = true;      // time trigger: every day or once
    /** Everything the rule does when it fires, in the order he added them. One, two or three. */
    public java.util.List<Action> actions = new java.util.ArrayList<>();
    public String title = "";         // what the user called this rule (optional)
    public int subId = -1;            // SIM to use for call/sms: -1 = the phone's own default
    public String simName = "";       // what we showed him for that SIM, e.g. «الشريحة ٢»
    public String simCarrier = "";    // carrier name, only for the small line under it

    // live state, saved with the rule so a reboot does not repeat an old firing
    public boolean armed = true;
    public boolean primed = false;   // false until the first reading has been seen: that one only records
    public int lastBattery = -1;
    public boolean lastCharging = false;
    public boolean seenCharging = false;
    public String lastCallId = "";
    public String firedDay = "";      // yyyy-mm-dd for the time trigger
    public long lastFiredAt = 0L;
    public long retryAt = 0L;          // after a failed action, wait before trying again
    public String lastError = "";

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("enabled", enabled);
        o.put("trigger", trigger);
        o.put("pct", pct);
        o.put("number", number);
        o.put("minuteOfDay", minuteOfDay);
        o.put("daily", daily);
        org.json.JSONArray list = new org.json.JSONArray();
        for (Action a : actions) list.put(a.toJson());
        o.put("actions", list);
        o.put("title", title);
        o.put("subId", subId);
        o.put("simName", simName);
        o.put("simCarrier", simCarrier);
        o.put("armed", armed);
        o.put("primed", primed);
        o.put("lastBattery", lastBattery);
        o.put("lastCharging", lastCharging);
        o.put("seenCharging", seenCharging);
        o.put("lastCallId", lastCallId);
        o.put("firedDay", firedDay);
        o.put("lastFiredAt", lastFiredAt);
        o.put("retryAt", retryAt);
        o.put("lastError", lastError);
        return o;
    }

    public static Rule fromJson(JSONObject o) {
        Rule r = new Rule();
        r.id = o.optString("id", r.id);
        r.enabled = o.optBoolean("enabled", true);
        r.trigger = o.optString("trigger", BATTERY_BELOW);
        r.pct = o.optInt("pct", 10);
        r.number = o.optString("number", "");
        r.minuteOfDay = o.optInt("minuteOfDay", 7 * 60);
        r.daily = o.optBoolean("daily", true);
        r.actions = new java.util.ArrayList<>();
        if (o.has("actions")) {
            org.json.JSONArray list = o.optJSONArray("actions");
            if (list != null) for (int i = 0; i < list.length(); i++) {
                org.json.JSONObject a = list.optJSONObject(i);
                if (a != null) r.actions.add(Action.fromJson(a));
            }
        } else {
            // a rule made before a rule could hold more than one thing: it keeps its single action
            Action one = new Action();
            one.type = o.optString("action", CALL);
            if (CLIP.equals(one.type)) one.type = SOUND;   // the old clip action is «يعمل صوت» with a file now
            one.target = o.optString("target", "");
            one.text = o.optString("text", "");
            one.clipUri = o.optString("clipUri", "");
            one.clipPath = o.optString("clipPath", "");
            one.clipName = o.optString("clipName", "");
            r.actions.add(one);
        }
        if (BATTERY_ABOVE.equals(r.trigger)) {
            // one battery condition now, and it fires at the number itself. The old wording was «ترجع فوق 99»,
            // which meant the phone reaches 100: keeping 99 would make it fire a whole step early.
            r.trigger = BATTERY_BELOW;
            if (r.pct < 100) r.pct = r.pct + 1;
        }
        r.title = o.optString("title", "");
        r.subId = o.optInt("subId", -1);
        r.simName = o.optString("simName", "");
        r.simCarrier = o.optString("simCarrier", "");
        r.armed = o.optBoolean("armed", true);
        r.primed = o.optBoolean("primed", false);
        r.lastBattery = o.optInt("lastBattery", -1);
        r.lastCharging = o.optBoolean("lastCharging", false);
        r.seenCharging = o.optBoolean("seenCharging", false);
        r.lastCallId = o.optString("lastCallId", "");
        r.firedDay = o.optString("firedDay", "");
        r.lastFiredAt = o.optLong("lastFiredAt", 0L);
        r.retryAt = o.optLong("retryAt", 0L);
        r.lastError = o.optString("lastError", "");
        return r;
    }

    public String describe() {
        return describeTrigger(this) + " → " + describeAction(this);
    }

    public static String describeTrigger(Rule r) {
        switch (r.trigger) {
            // the card and the form read as one sentence: «لما … → …»
            case BATTERY_BELOW:
            case BATTERY_ABOVE:
                // at the top of the range it is not just the number: the phone has to say charging finished
                return "لما البطارية توصل " + r.pct + "%" + (r.pct >= 100 ? " ويخلص الشحن" : "");
            case CHARGER_ON: return "لما الشاحن يتوصل";
            case CHARGER_OFF: return "لما الشاحن يتفصل";
            case MISSED_CALL: return r.number.isEmpty() ? "لما تيجي مكالمة فايتة من أي رقم" : "لما تيجي مكالمة فايتة من " + r.number;
            case TIME: return "لما الساعة تبقى " + String.format("%02d:%02d", r.minuteOfDay / 60, r.minuteOfDay % 60) + (r.daily ? " كل يوم" : " مرة واحدة");
            default: return r.trigger;
        }
    }

    /** Shown on the rule card so he can see which SIM it goes out on. */
    public static String simSuffix(Rule r) {
        if (r.simName == null || r.simName.isEmpty()) return "";
        return " (" + r.simName + ")";
    }

    /** Every action in the rule, in order, as the sentence he reads. */
    public static String describeAction(Rule r) {
        if (r == null || r.actions == null || r.actions.isEmpty()) return "مفيش فعل";
        StringBuilder b = new StringBuilder();
        for (Action a : r.actions) {
            if (b.length() > 0) b.append(" + ");
            b.append(a.describe(simSuffix(r)));
        }
        return b.toString();
    }

    /** The actions one under the other, which is how the card shows them. */
    public static java.util.List<String> describeActionLines(Rule r) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (r == null || r.actions == null) return out;
        for (Action a : r.actions) out.add(a.describe(simSuffix(r)));
        return out;
    }

    /** The first action that needs a number, for the form's checks. */
    public Action firstAction() {
        return actions == null || actions.isEmpty() ? null : actions.get(0);
    }
}
