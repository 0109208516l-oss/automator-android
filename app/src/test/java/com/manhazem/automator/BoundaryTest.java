package com.manhazem.automator;

/**
 * Plain-JVM table of battery levels around the threshold, for both battery conditions.
 *
 * The rules the app promises:
 *   «البطارية توصل نسبة X»      fires at or below X, once, and arms again only above X.
 *   «البطارية ترجع فوق نسبة X»  fires at or above X, once, and arms again only below X.
 *   Neither fires on the first reading it ever sees: that reading only records the state.
 */
public class BoundaryTest {

    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name + "  " + detail); }
    }

    static Rule rule(String trigger, int pct) {
        Rule r = new Rule();
        r.trigger = trigger;
        r.pct = pct;
        r.actions.add(Action.of(Rule.VIBRATE));
        r.armed = true;
        r.primed = false;
        return r;
    }

    static boolean at(Rule r, int level) {
        RuleEngine.Snapshot s = new RuleEngine.Snapshot().at(1000L, "2026-12-11", 9 * 60).battery(level, false);
        return RuleEngine.decide(r, s);
    }

    /** The phone at a level, with the charger in or out and charging either finished or still working. */
    static boolean atState(Rule r, int level, boolean plugged, boolean chargingComplete) {
        RuleEngine.Snapshot s = new RuleEngine.Snapshot().at(1000L, "2026-12-11", 9 * 60)
                .battery(level, plugged, chargingComplete);
        return RuleEngine.decide(r, s);
    }

    static RuleEngine.Snapshot plugged(boolean charging) {
        return new RuleEngine.Snapshot().at(1000L, "2026-12-11", 9 * 60).battery(50, charging);
    }

    /** Runs a list of levels and returns which of them fired, as a string like "n n y n". */
    static String fires(Rule r, int[] levels) {
        StringBuilder b = new StringBuilder();
        for (int level : levels) b.append(at(r, level) ? "y " : "n ");
        return b.toString().trim();
    }

    public static int run() {
        // ---- «البطارية توصل 50»: arriving from above ----
        Rule fromAbove = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(fromAbove, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(60, false));
        check("arriving from above: 55 does not fire", !at(fromAbove, 55), "fired");
        check("arriving from above: 51 does not fire", !at(fromAbove, 51), "fired");
        check("arriving from above: 50 fires", at(fromAbove, 50), "did not fire");
        check("arriving from above: sitting on 50 does not fire twice", !at(fromAbove, 50), "fired again");
        check("arriving from above: 49 does not fire", !at(fromAbove, 49), "fired");
        check("arriving from above: back up to 50 fires again", at(fromAbove, 50), "did not fire");

        // ---- arriving from below ----
        Rule fromBelow = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(fromBelow, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(20, false));
        check("arriving from below: 45 does not fire", !at(fromBelow, 45), "fired");
        check("arriving from below: 50 fires", at(fromBelow, 50), "did not fire");
        check("arriving from below: 51 does not fire", !at(fromBelow, 51), "fired");

        // ---- a full move away and back ----
        Rule cycle = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(cycle, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(80, false));
        check("cycle 80 50 51 50: n y n y",
                fires(cycle, new int[]{80, 50, 51, 50}).equals("n y n y"), fires(cycle, new int[]{80, 50, 51, 50}));

        // ---- his case: «توصل 100» waits for the phone to say charging is finished ----
        Rule full = rule(Rule.BATTERY_BELOW, 100);
        RuleEngine.prime(full, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(38, true, false));
        check("توصل 100: 99 does not fire, not even while charging", !atState(full, 99, true, false), "fired at 99");
        check("توصل 100: 100 while still charging does not fire", !atState(full, 100, true, false), "fired while charging");
        check("توصل 100: 100 with charging finished fires", atState(full, 100, true, true), "did not fire");
        check("توصل 100: sitting at 100 finished does not fire twice", !atState(full, 100, true, true), "fired again");
        check("توصل 100: dropping off 100 arms it again",
                !atState(full, 99, false, false) && atState(full, 100, true, true), "did not fire on the second charge");
        check("توصل 100: a phone resting at 100 with no charger never fires",
                !atState(rule(Rule.BATTERY_BELOW, 100), 100, false, false), "fired unplugged");
        Rule madeMidCharge = rule(Rule.BATTERY_BELOW, 100);
        RuleEngine.prime(madeMidCharge, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(100, true, false));
        check("توصل 100: a rule made while sitting at 100 mid-charge fires when charging finishes",
                atState(madeMidCharge, 100, true, true), "did not fire when the charge finished");

        // ---- below the top the number is the whole condition, charger or not ----
        Rule half = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(half, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(80, false, false));
        check("توصل 50 fires whether or not charging is finished",
                atState(half, 50, false, false), "did not fire unplugged");
        Rule half2 = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(half2, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(80, false, false));
        check("and it does not need the charger either", atState(half2, 50, true, false), "did not fire while charging");

        // ---- what the platform's own words mean ----
        check("charging finished when the phone says FULL",
                RuleEngine.chargingComplete(RuleEngine.STATUS_FULL, true, 100), "not treated as finished");
        check("a phone that stopped topping up at 100 while plugged is finished too",
                RuleEngine.chargingComplete(RuleEngine.STATUS_NOT_CHARGING, true, 100), "not treated as finished");
        check("still charging is never finished",
                !RuleEngine.chargingComplete(2, true, 100) && !RuleEngine.chargingComplete(2, true, 99), "treated as finished");
        check("not charging at 90% is not finished", !RuleEngine.chargingComplete(RuleEngine.STATUS_NOT_CHARGING, true, 90),
                "treated as finished");

        // ---- «توصل 10» fires at 10 and not at 11 ----
        Rule ten = rule(Rule.BATTERY_BELOW, 10);
        RuleEngine.prime(ten, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(30, false));
        check("توصل 10: 11 does not fire", !at(ten, 11), "fired");
        check("توصل 10: 10 fires", at(ten, 10), "did not fire");

        // ---- the first reading a rule ever sees only records ----
        Rule madeOnTheNumber = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(madeOnTheNumber, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(50, false));
        check("a rule made while already on the number does not fire", !at(madeOnTheNumber, 50), "fired");
        check("and still not while it sits there", !at(madeOnTheNumber, 50), "fired");
        check("it fires once it moves away and comes back",
                fires(madeOnTheNumber, new int[]{51, 50}).equals("n y"), fires(madeOnTheNumber, new int[]{51, 50}));

        Rule madeAway = rule(Rule.BATTERY_BELOW, 50);
        RuleEngine.prime(madeAway, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(80, false));
        check("a rule made away from the number fires on the real arrival", at(madeAway, 50), "did not fire");

        // ---- the words ----
        Rule shown = rule(Rule.BATTERY_BELOW, 100);
        check("the card for 100 reads as a sentence with the number and the charging line",
                Rule.describeTrigger(shown).equals("لما البطارية توصل 100% ويخلص الشحن"), Rule.describeTrigger(shown));
        Rule migrated = null;
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("trigger", Rule.BATTERY_ABOVE);
            o.put("pct", 99);
            o.put("action", Rule.VIBRATE);
            migrated = Rule.fromJson(o);
        } catch (Exception e) {
            migrated = null;
        }
        check("an old «فوق 99» rule becomes «توصل 100» when it is loaded",
                migrated != null && Rule.BATTERY_BELOW.equals(migrated.trigger) && migrated.pct == 100,
                migrated == null ? "null" : (migrated.trigger + " " + migrated.pct));
        check("and its card says the charging has to finish",
                migrated != null && Rule.describeTrigger(migrated).equals("لما البطارية توصل 100% ويخلص الشحن"),
                migrated == null ? "null" : Rule.describeTrigger(migrated));

        // ---- the reading a rule starts from: it must be the state now, not the next real event ----
        Rule chargerOn = rule(Rule.CHARGER_ON, 0);
        RuleEngine.prime(chargerOn, plugged(false));
        check("charger: the plugging that happens after the rule is made still fires",
                RuleEngine.decide(chargerOn, plugged(true)), "swallowed the plug");

        Rule chargerOff = rule(Rule.CHARGER_OFF, 0);
        RuleEngine.prime(chargerOff, plugged(true));
        check("charger: unplugging after the rule is made fires",
                RuleEngine.decide(chargerOff, plugged(false)), "swallowed the unplug");

        Rule chargerIdle = rule(Rule.CHARGER_ON, 0);
        RuleEngine.prime(chargerIdle, plugged(false));
        check("charger: nothing fires while nothing changes", !RuleEngine.decide(chargerIdle, plugged(false)), "fired");

        Rule madeWhileLow = rule(Rule.BATTERY_BELOW, 20);
        RuleEngine.prime(madeWhileLow, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(10, false));
        check("below: a rule made while already low does not fire straight away", !at(madeWhileLow, 10), "fired");
        check("below: and it is still quiet while it stays low", !at(madeWhileLow, 10), "fired");
        check("below: it fires when it comes back to the number", fires(madeWhileLow, new int[]{30, 20}).equals("n y"),
                fires(madeWhileLow, new int[]{30, 20}));

        Rule madeWhileHigh = rule(Rule.BATTERY_BELOW, 20);
        RuleEngine.prime(madeWhileHigh, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(50, false));
        check("below: a rule made while high fires on the real crossing, not swallowed as the first reading",
                at(madeWhileHigh, 20), "did not fire");

        // ---- the exact rule he made: «البطارية وصلت لـ ٩٩٪ أو أكتر» ----
        Rule at99 = rule(Rule.BATTERY_ABOVE, 99);
        RuleEngine.prime(at99, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(50, false));
        check("at-or-more 99: does not fire at 98", !at(at99, 98), "fired");
        check("at-or-more 99: fires at 99", at(at99, 99), "did not fire");

        Rule at100 = rule(Rule.BATTERY_ABOVE, 100);
        RuleEngine.prime(at100, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(50, false, false));
        check("at-or-more 100: does not fire at 99", !atState(at100, 99, true, false), "fired");
        check("at-or-more 100: fires at 100 once charging is finished", atState(at100, 100, true, true), "did not fire");

        // ---- the words on the dropdown and on the card ----
        Rule below20 = rule(Rule.BATTERY_BELOW, 20);
        check("the card says the level in his words",
                Rule.describeTrigger(below20).equals("لما البطارية توصل 20%"), Rule.describeTrigger(below20));
        check("the card for his rule says the charging has to finish",
                Rule.describeTrigger(at100).equals("لما البطارية توصل 100% ويخلص الشحن"), Rule.describeTrigger(at100));
        Rule below50 = rule(Rule.BATTERY_BELOW, 50);
        check("the card below the top is just the number",
                Rule.describeTrigger(below50).equals("لما البطارية توصل 50%"), Rule.describeTrigger(below50));

        // ---- the three facts the fire log and the top line have to show ----
        String done100 = FireLog.facts(100, true, true);
        check("the line shows the level, the charger and that the charge finished",
                done100.contains("100%") && done100.contains("الشاحن متوصل") && done100.contains("الشحن خلص"), done100);
        String charging99 = FireLog.facts(99, true, false);
        check("a phone still charging says so", charging99.contains("99%") && charging99.contains("الشحن لسه شغال"), charging99);
        String unplugged = FireLog.facts(50, false, false);
        check("an unplugged phone says the charger is out",
                unplugged.contains("الشاحن مش متوصل") && !unplugged.contains("الشحن خلص"), unplugged);

        System.out.println();
        System.out.println("passed " + passed + ", failed " + failed);
        return failed;
    }

    public static void main(String[] args) {
        System.exit(run() == 0 ? 0 : 1);
    }
}
