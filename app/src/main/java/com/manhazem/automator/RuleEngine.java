package com.manhazem.automator;

/**
 * The whole decision of "does this rule fire now?" lives here, with no Android imports, so it can be
 * tested on a plain JVM. Callers pass a snapshot of what the phone reports and get back whether to
 * run the rule's action; the engine keeps the per-rule state that stops it firing twice.
 */
public class RuleEngine {

    /** What the phone reports at one moment. */
    public static class Snapshot {
        public int battery = -1;          // -1 = unknown
        public boolean charging = false;
        public boolean chargingKnown = false;
        public boolean full = false;      // the phone says charging is finished, not merely plugged in
        public String missedCallNumber = null;  // set when a new missed call was seen
        public String missedCallId = null;
        public long nowMillis = 0L;
        public String today = "";         // yyyy-MM-dd in the phone's timezone
        public int minuteOfDay = 0;
        public int[] activeSubs = null;   // the SIMs in the phone now; null = could not read, so do not block

        public Snapshot battery(int level, boolean plugged) {
            this.battery = level; this.charging = plugged; this.chargingKnown = true; return this;
        }

        public Snapshot battery(int level, boolean plugged, boolean chargingComplete) {
            battery(level, plugged);
            this.full = chargingComplete;
            return this;
        }
        public Snapshot missedCall(String number, String id) {
            this.missedCallNumber = number; this.missedCallId = id; return this;
        }
        public Snapshot at(long nowMillis, String today, int minuteOfDay) {
            this.nowMillis = nowMillis; this.today = today; this.minuteOfDay = minuteOfDay; return this;
        }
    }

    /** How late a time rule may still fire: a phone that was off all day must not call at midnight. */
    public static final int TIME_WINDOW_MINUTES = 10;

    /** After a failed action, how long to wait before trying the same rule again. */
    public static final long RETRY_AFTER_MS = 60000L;

    /** A missing SIM is not an emergency: say so, but do not shout every minute. */
    public static final long SIM_RETRY_MS = 600000L;

    /**
     * Battery percent from what the platform reports. Level and scale, never a capacity in mAh: a phone
     * with a 5000 mAh battery and one with 3000 both report a scale, and the rule only cares about percent.
     */
    public static int percent(int level, int scale) {
        if (level < 0 || scale <= 0) return -1;
        return Math.round(level * 100f / scale);
    }

    /** The SIM control only exists when there is something to choose between. */
    public static boolean showSimChoice(int activeSimCount) {
        return activeSimCount > 1;
    }

    /** «الشريحة ١», «الشريحة ٢» … by the order the phone lists them, never a subscription id. */
    public static String simLabel(int index) {
        return "الشريحة " + (char) ('\u0660' + (index + 1));
    }

    /** True when the rule's action needs a SIM to go out on. */
    public static boolean usesSim(Rule r) {
        if (r == null || r.actions == null) return false;
        for (Action a : r.actions) if (a.needsNumber()) return true;
        return false;
    }

    /** A SIM he picked is not in the phone any more. Never dial on another line instead. */
    public static boolean simMissing(Rule r, Snapshot s) {
        if (!usesSim(r) || r.subId < 0 || s == null || s.activeSubs == null) return false;
        for (int id : s.activeSubs) if (id == r.subId) return false;
        return true;
    }

    public static String simMissingMessage(Rule r) {
        String name = (r.simName == null || r.simName.isEmpty()) ? "الشريحة اللي اخترتها" : r.simName;
        return name + " مش في التليفون";
    }

    /**
     * The phone's own verdict that charging is finished. BatteryManager reports FULL; some phones drop to
     * NOT_CHARGING once they stop topping up while still plugged at 100, which is the same thing to him.
     * Plugged in and still charging is never "finished", whatever the level says.
     */
    public static final int STATUS_FULL = 5;             // BatteryManager.BATTERY_STATUS_FULL
    public static final int STATUS_NOT_CHARGING = 4;     // BatteryManager.BATTERY_STATUS_NOT_CHARGING

    public static boolean chargingComplete(int status, boolean plugged, int level) {
        if (status == STATUS_FULL) return true;
        return plugged && level >= 100 && status == STATUS_NOT_CHARGING;
    }

    /** A rule at the top of the range waits for the phone to say charging finished, not just that it is plugged. */
    public static boolean needsChargingComplete(Rule r) {
        return r != null && r.pct >= 100;
    }

    /** Does this reading meet the rule's battery condition right now? */
    public static boolean batteryMet(Rule r, Snapshot s) {
        if (r == null || s == null || s.battery < 0) return false;
        if (s.battery != r.pct) return false;
        return !needsChargingComplete(r) || s.full;
    }

    /**
     * Hands a rule the reading it starts from. A rule must never act on the very first reading it sees, but
     * that reading has to come from the state at the moment the rule starts existing, not from the next real
     * event: otherwise the first thing the phone really does (the charger going in, for example) would be
     * swallowed as if it were the starting point.
     */
    public static void prime(Rule r, Snapshot s) {
        if (r == null || s == null) return;
        if (Rule.BATTERY_BELOW.equals(r.trigger) || Rule.BATTERY_ABOVE.equals(r.trigger)) {
            if (r.primed || s.battery < 0) return;
            r.primed = true;
            r.armed = !batteryMet(r, s);
            return;
        }
        if (Rule.CHARGER_ON.equals(r.trigger) || Rule.CHARGER_OFF.equals(r.trigger)) {
            if (!s.chargingKnown) return;
            r.seenCharging = true;
            r.lastCharging = s.charging;
        }
    }

    /** True when the rule should run its action now. Updates the rule's state either way. */
    public static boolean decide(Rule r, Snapshot s) {
        if (r == null || !r.enabled) return false;
        if (s.nowMillis > 0 && r.retryAt > 0 && s.nowMillis < r.retryAt) return false;
        switch (r.trigger) {
            case Rule.BATTERY_BELOW:
            case Rule.BATTERY_ABOVE:          // old rules with «فوق» are the same single condition now
                return batteryAt(r, s);
            case Rule.CHARGER_ON:
            case Rule.CHARGER_OFF:
                return charger(r, s);
            case Rule.MISSED_CALL:
                return missedCall(r, s);
            case Rule.TIME:
                return time(r, s);
            default:
                return false;
        }
    }

    /**
     * «البطارية توصل X»: fires the moment the level arrives at X, from above or from below, once. It arms
     * again as soon as the level moves off X, and the first reading a rule ever sees only records the state,
     * so a rule made while the phone already sits on X stays quiet until it leaves and comes back.
     * At the top of the range X is 100 and the phone must also say charging is finished: a phone sitting at
     * 100 with the charger still working is not there yet.
     */
    private static boolean batteryAt(Rule r, Snapshot s) {
        if (s.battery < 0) return false;
        boolean met = batteryMet(r, s);
        if (!r.primed) {
            r.primed = true;
            r.armed = !met;               // already on the number: wait until it moves away first
            return false;
        }
        if (met) {
            if (!r.armed) return false;
            r.armed = false;              // fires once per arrival
            return true;
        }
        r.armed = true;                   // moved off the number (or charging is not finished): ready again
        return false;
    }

    private static boolean charger(Rule r, Snapshot s) {
        if (!s.chargingKnown) return false;
        boolean first = !r.seenCharging;
        boolean changed = s.charging != r.lastCharging;
        r.seenCharging = true;
        r.lastCharging = s.charging;
        if (first) return false;          // the first reading only records the state
        if (!changed) return false;
        if (Rule.CHARGER_ON.equals(r.trigger)) return s.charging;
        return !s.charging;
    }

    private static boolean missedCall(Rule r, Snapshot s) {
        if (s.missedCallId == null || s.missedCallId.isEmpty()) return false;
        if (s.missedCallId.equals(r.lastCallId)) return false;   // same call, already handled
        r.lastCallId = s.missedCallId;
        return numberMatches(r.number, s.missedCallNumber);
    }

    /** Last nine digits, so +20 100 123 4567 matches 0100 123 4567. Empty filter matches anything. */
    public static boolean numberMatches(String filter, String incoming) {
        String f = digits(filter);
        if (f.isEmpty()) return true;
        String i = digits(incoming);
        if (i.isEmpty()) return false;
        String tail = f.length() > 9 ? f.substring(f.length() - 9) : f;
        return i.endsWith(tail);
    }

    public static String digits(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c >= '0' && c <= '9') b.append(c);
            else if (c >= '\u0660' && c <= '\u0669') b.append((char) ('0' + (c - '\u0660')));  // Arabic-Indic digits
        }
        return b.toString();
    }

    private static boolean time(Rule r, Snapshot s) {
        if (s.today == null || s.today.isEmpty()) return false;
        if (s.today.equals(r.firedDay)) return false;
        int diff = s.minuteOfDay - r.minuteOfDay;
        if (diff < 0) return false;
        if (diff > TIME_WINDOW_MINUTES) {   // the moment passed while the phone was off
            r.firedDay = s.today;
            return false;
        }
        r.firedDay = s.today;
        if (!r.daily) r.enabled = false;    // a one-shot rule turns itself off after firing
        return true;
    }


    /** Runs a rule's action. Returns null when it worked, or a short reason when it did not. */
    public interface Executor {
        String run(Rule rule);
    }

    /**
     * The service's whole loop in one place: decide, run, record. Returns how many rules fired.
     * Kept free of Android so the loop itself can be tested, not only the decisions.
     */
    public static int runAll(java.util.List<Rule> rules, Snapshot s, Executor executor, long nowMillis) {
        int fired = 0;
        for (Rule r : rules) {
            boolean fire;
            try {
                fire = decide(r, s);
            } catch (Throwable t) {
                fire = false;
            }
            if (!fire) continue;
            fired++;
            boolean missingSim = simMissing(r, s);
            String err = missingSim ? simMissingMessage(r) : null;
            if (!missingSim) {
                try {
                    err = executor == null ? null : executor.run(r);
                } catch (SecurityException e) {
                    err = "الصلاحية مش ممنوحة";
                } catch (Throwable t) {
                    err = "مش عارف ينفذ: " + t.getClass().getSimpleName();
                }
            }
            if (err == null) {
                noteFired(r, nowMillis);
            } else {
                noteError(r, err);
                // the action did not happen: arm the rule again so it retries, but not in a tight loop
                r.armed = true;
                r.retryAt = nowMillis + (missingSim ? SIM_RETRY_MS : RETRY_AFTER_MS);
            }
        }
        return fired;
    }

    /** Called by the service after an action ran, so the rule can show when it last worked. */
    public static void noteFired(Rule r, long nowMillis) {
        r.lastFiredAt = nowMillis;
        r.lastError = "";
    }

    public static void noteError(Rule r, String message) {
        r.lastError = message == null ? "" : message;
    }
}
