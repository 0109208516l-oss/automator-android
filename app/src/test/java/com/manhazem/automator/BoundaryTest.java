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
        r.action = Rule.VIBRATE;
        r.armed = true;
        r.primed = false;
        return r;
    }

    static boolean at(Rule r, int level) {
        RuleEngine.Snapshot s = new RuleEngine.Snapshot().at(1000L, "2026-12-11", 9 * 60).battery(level, false);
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

        // ---- his case: «توصل 100» fires when the phone reaches 100 ----
        Rule full = rule(Rule.BATTERY_BELOW, 100);
        RuleEngine.prime(full, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(38, false));
        check("توصل 100: 99 does not fire", !at(full, 99), "fired");
        check("توصل 100: 100 fires", at(full, 100), "did not fire");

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
        check("the card reads as a sentence with the number",
                Rule.describeTrigger(shown).equals("لما البطارية توصل 100%"), Rule.describeTrigger(shown));
        Rule oldAbove = rule(Rule.BATTERY_ABOVE, 99);
        check("an old «فوق» rule reads the same way now",
                Rule.describeTrigger(oldAbove).equals("لما البطارية توصل 99%"), Rule.describeTrigger(oldAbove));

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
        RuleEngine.prime(at100, new RuleEngine.Snapshot().at(1L, "2026-12-11", 600).battery(50, false));
        check("at-or-more 100: does not fire at 99", !at(at100, 99), "fired");
        check("at-or-more 100: fires at 100, which is how he says full", at(at100, 100), "did not fire");

        // ---- the words on the dropdown and on the card ----
        Rule below20 = rule(Rule.BATTERY_BELOW, 20);
        check("the card says the level in his words",
                Rule.describeTrigger(below20).equals("لما البطارية توصل 20%"), Rule.describeTrigger(below20));
        check("the card for his rule reads as a sentence",
                Rule.describeTrigger(at100).equals("لما البطارية توصل 100%"), Rule.describeTrigger(at100));

        System.out.println();
        System.out.println("passed " + passed + ", failed " + failed);
        return failed;
    }

    public static void main(String[] args) {
        System.exit(run() == 0 ? 0 : 1);
    }
}
