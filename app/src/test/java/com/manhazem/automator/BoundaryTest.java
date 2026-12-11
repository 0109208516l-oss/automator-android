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
        // ---- «توصل نسبة 50» ----
        Rule below = rule(Rule.BATTERY_BELOW, 50);
        check("below: the first reading at the threshold does not fire", !at(below, 50), "fired");
        check("below: still at the threshold right after, still nothing", !at(below, 50), "fired");
        check("below: back above the threshold does not fire", !at(below, 51), "fired");
        check("below: one under the threshold fires", at(below, 49), "did not fire");
        check("below: it does not fire twice for the same crossing", !at(below, 49), "fired again");
        check("below: sitting at the threshold after firing does not fire again", !at(below, 50), "fired again");
        check("below: above the threshold arms it again", !at(below, 51), "fired");
        check("below: crossing down to the threshold fires again", at(below, 50), "did not fire");

        Rule belowFar = rule(Rule.BATTERY_BELOW, 50);
        check("below: far above the threshold never fires", !at(belowFar, 100), "fired");
        check("below: far above again never fires", !at(belowFar, 100), "fired");
        check("below: then dropping under it fires", at(belowFar, 10), "did not fire");

        Rule belowFirst = rule(Rule.BATTERY_BELOW, 50);
        check("below: first reading already under the threshold does not fire", !at(belowFirst, 10), "fired");
        check("below: still under it does not fire either", !at(belowFirst, 10), "fired");
        check("below: only after it rises and drops again", fires(belowFirst, new int[]{60, 10}).equals("n y"),
                fires(belowFirst, new int[]{60, 10}));

        // ---- «ترجع فوق نسبة 50» ----
        Rule above = rule(Rule.BATTERY_ABOVE, 50);
        check("above: the first reading at the threshold does not fire", !at(above, 50), "fired");
        check("above: still at the threshold, still nothing", !at(above, 50), "fired");
        check("above: below the threshold does not fire", !at(above, 49), "fired");
        check("above: one over the threshold fires", at(above, 51), "did not fire");
        check("above: it does not fire twice for the same crossing", !at(above, 51), "fired again");
        check("above: sitting at the threshold after firing does not fire again", !at(above, 50), "fired again");
        check("above: below the threshold arms it again", !at(above, 49), "fired");
        check("above: crossing up to the threshold fires again", at(above, 50), "did not fire");

        Rule aboveFar = rule(Rule.BATTERY_ABOVE, 50);
        check("above: far below the threshold never fires", !at(aboveFar, 10), "fired");
        check("above: far below again never fires", !at(aboveFar, 10), "fired");
        check("above: then rising over it fires", at(aboveFar, 100), "did not fire");

        // the exact rule he made: «ترجع فوق نسبة 100» while the phone sits at 38%
        Rule his = rule(Rule.BATTERY_ABOVE, 100);
        check("above 100: a phone at 38% does not fire", fires(his, new int[]{38, 38, 39, 38, 99}).equals("n n n n n"),
                fires(his, new int[]{38, 38, 39, 38, 99}));
        check("above 100: it fires only when it really reaches 100", at(his, 100), "did not fire");

        Rule hisFirst = rule(Rule.BATTERY_ABOVE, 100);
        check("above 100: a first reading at 100 does not fire", !at(hisFirst, 100), "fired");
        check("above 100: then it has to fall and come back", fires(hisFirst, new int[]{40, 100}).equals("n y"),
                fires(hisFirst, new int[]{40, 100}));

        // a full rise and fall for the "back above" rule
        Rule cycle = rule(Rule.BATTERY_ABOVE, 80);
        check("above: full cycle 79 80 81 79 80 81",
                fires(cycle, new int[]{79, 80, 81, 79, 80, 81}).equals("n y n n y n"),
                fires(cycle, new int[]{79, 80, 81, 79, 80, 81}));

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
        check("below: it fires when it comes back down after rising", fires(madeWhileLow, new int[]{30, 10}).equals("n y"),
                fires(madeWhileLow, new int[]{30, 10}));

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
        check("the card says the level and «أو أقل»",
                Rule.describeTrigger(below20).contains("أو أقل"), Rule.describeTrigger(below20));
        check("the card says the level and «أو أكتر»",
                Rule.describeTrigger(at100).contains("أو أكتر"), Rule.describeTrigger(at100));
        check("the card for his rule reads as a sentence",
                Rule.describeTrigger(at100).equals("البطارية وصلت لـ 100% أو أكتر"), Rule.describeTrigger(at100));

        System.out.println();
        System.out.println("passed " + passed + ", failed " + failed);
        return failed;
    }

    public static void main(String[] args) {
        System.exit(run() == 0 ? 0 : 1);
    }
}
