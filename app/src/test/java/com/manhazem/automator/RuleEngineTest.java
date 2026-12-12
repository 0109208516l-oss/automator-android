package com.manhazem.automator;

import java.util.ArrayList;
import java.util.List;

import com.manhazem.automator.Rule;
import com.manhazem.automator.RuleEngine;

/** Plain-JVM tests for the rule logic. No Android, no device: this proves the decisions, not the phone. */
public class RuleEngineTest {

    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name + "  " + detail); }
    }

    static RuleEngine.Snapshot atMs(String day, int hour, int minute, long ms) {
        return new RuleEngine.Snapshot().at(ms, day, hour * 60 + minute);
    }

    static RuleEngine.Snapshot at(String day, int hour, int minute) {
        return new RuleEngine.Snapshot().at(0L, day, hour * 60 + minute);
    }

    static Rule batteryRule(String kind, int pct) {
        Rule r = new Rule();
        r.primed = true;        // these checks are about an established rule, not the first reading
        r.trigger = kind;
        r.pct = pct;
        Action act = Action.of(Rule.CALL);
        act.target = "01001234567";
        r.actions.add(act);
        return r;
    }

    static class Recorder implements RuleEngine.Executor {
        final List<Rule> fired = new ArrayList<>();
        String error = null;
        public String run(Rule rule) { fired.add(rule); return error; }
    }

    public static int run() {
        // 1. «البطارية توصل 10»: arriving at 10 fires once, moving off it arms the rule again
        Rule arrive = batteryRule(Rule.BATTERY_BELOW, 10);
        Recorder rec = new Recorder();
        List<Rule> one = new ArrayList<>(); one.add(arrive);
        RuleEngine.runAll(one, at("2026-12-11", 9, 0).battery(50, false), rec, 1L);
        check("battery: nothing at 50%", rec.fired.isEmpty(), "fired " + rec.fired.size());
        RuleEngine.runAll(one, at("2026-12-11", 9, 5).battery(10, false), rec, 2L);
        check("battery: fires the moment it arrives at 10%", rec.fired.size() == 1, "fired " + rec.fired.size());
        RuleEngine.runAll(one, at("2026-12-11", 9, 6).battery(9, false), rec, 3L);
        RuleEngine.runAll(one, at("2026-12-11", 9, 7).battery(8, false), rec, 4L);
        check("battery: does not fire again once it has left 10%", rec.fired.size() == 1, "fired " + rec.fired.size());
        RuleEngine.runAll(one, at("2026-12-11", 9, 8).battery(40, false), rec, 5L);
        RuleEngine.runAll(one, at("2026-12-11", 9, 9).battery(10, false), rec, 6L);
        check("battery: fires again on the next arrival", rec.fired.size() == 2, "fired " + rec.fired.size());

        // 2. the same condition, arriving from above
        Rule fromAbove = batteryRule(Rule.BATTERY_BELOW, 80);
        Recorder rec2 = new Recorder();
        List<Rule> two = new ArrayList<>(); two.add(fromAbove);
        RuleEngine.runAll(two, at("2026-12-11", 9, 0).battery(90, true), rec2, 1L);
        RuleEngine.runAll(two, at("2026-12-11", 9, 1).battery(85, true), rec2, 2L);
        check("battery: coming down towards 80 does not fire early", rec2.fired.isEmpty(), "fired " + rec2.fired.size());
        RuleEngine.runAll(two, at("2026-12-11", 9, 2).battery(80, true), rec2, 3L);
        check("battery: fires when it reaches 80 from above", rec2.fired.size() == 1, "fired " + rec2.fired.size());
        RuleEngine.runAll(two, at("2026-12-11", 9, 3).battery(80, true), rec2, 4L);
        check("battery: sitting on 80 does not fire twice", rec2.fired.size() == 1, "fired " + rec2.fired.size());
        RuleEngine.runAll(two, at("2026-12-11", 9, 4).battery(60, false), rec2, 5L);
        RuleEngine.runAll(two, at("2026-12-11", 9, 5).battery(80, false), rec2, 6L);
        check("battery: fires again after moving away and coming back", rec2.fired.size() == 2, "fired " + rec2.fired.size());

        // 3. charger: the first reading only records state, then real changes fire
        Rule on = new Rule(); on.trigger = Rule.CHARGER_ON; on.actions.add(Action.of(Rule.SOUND));
        Rule off = new Rule(); off.trigger = Rule.CHARGER_OFF; off.actions.add(Action.of(Rule.VIBRATE));
        Recorder rec3 = new Recorder();
        List<Rule> three = new ArrayList<>(); three.add(on); three.add(off);
        RuleEngine.runAll(three, at("2026-12-11", 9, 0).battery(50, true), rec3, 1L);
        check("charger: first reading never fires", rec3.fired.isEmpty(), "fired " + rec3.fired.size());
        RuleEngine.runAll(three, at("2026-12-11", 9, 1).battery(50, false), rec3, 2L);
        check("charger unplugged fires the unplug rule only", rec3.fired.size() == 1 && rec3.fired.get(0) == off,
                "fired " + rec3.fired.size());
        RuleEngine.runAll(three, at("2026-12-11", 9, 2).battery(50, true), rec3, 3L);
        check("charger plugged fires the plug rule only", rec3.fired.size() == 2 && rec3.fired.get(1) == on,
                "fired " + rec3.fired.size());
        RuleEngine.runAll(three, at("2026-12-11", 9, 3).battery(50, true), rec3, 4L);
        check("charger: no repeat while it stays plugged", rec3.fired.size() == 2, "fired " + rec3.fired.size());

        // 4. missed call matching and de-duplication
        Rule call = new Rule();
        call.trigger = Rule.MISSED_CALL;
        call.number = "+20 100 123 4567";
        Action smsAct = Action.of(Rule.SMS);
        smsAct.target = "01001234567";
        call.actions.add(smsAct);
        Recorder rec4 = new Recorder();
        List<Rule> four = new ArrayList<>(); four.add(call);
        RuleEngine.runAll(four, at("2026-12-11", 9, 0).missedCall("0100 123 4567", "call-1"), rec4, 1L);
        check("missed call: local form matches the saved +20 number", rec4.fired.size() == 1, "fired " + rec4.fired.size());
        RuleEngine.runAll(four, at("2026-12-11", 9, 1).missedCall("0100 123 4567", "call-1"), rec4, 2L);
        check("missed call: the same call does not fire twice", rec4.fired.size() == 1, "fired " + rec4.fired.size());
        RuleEngine.runAll(four, at("2026-12-11", 9, 2).missedCall("0111 999 8888", "call-2"), rec4, 3L);
        check("missed call: another number is ignored", rec4.fired.size() == 1, "fired " + rec4.fired.size());
        RuleEngine.runAll(four, at("2026-12-11", 9, 3).missedCall("01001234567", "call-3"), rec4, 4L);
        check("missed call: a new call from the same number fires", rec4.fired.size() == 2, "fired " + rec4.fired.size());

        Rule any = new Rule(); any.trigger = Rule.MISSED_CALL; any.number = ""; any.actions.add(Action.of(Rule.SOUND));
        Recorder rec4b = new Recorder();
        List<Rule> fourb = new ArrayList<>(); fourb.add(any);
        RuleEngine.runAll(fourb, at("2026-12-11", 9, 0).missedCall("0223456789", "c-1"), rec4b, 1L);
        check("missed call: empty number means any missed call", rec4b.fired.size() == 1, "fired " + rec4b.fired.size());

        check("digits: arabic-indic digits are read as digits",
                RuleEngine.numberMatches("01001234567", "٠١٠٠١٢٣٤٥٦٧"), "did not match");
        check("digits: a different tail does not match",
                !RuleEngine.numberMatches("01001234567", "01001234568"), "matched wrongly");

        // 5. time rule: once a day, not twice, and it does not fire hours late
        Rule time = new Rule(); time.trigger = Rule.TIME; time.minuteOfDay = 7 * 60; time.actions.add(Action.of(Rule.SOUND));
        Recorder rec5 = new Recorder();
        List<Rule> five = new ArrayList<>(); five.add(time);
        RuleEngine.runAll(five, at("2026-12-11", 6, 59), rec5, 1L);
        check("time: nothing a minute early", rec5.fired.isEmpty(), "fired " + rec5.fired.size());
        RuleEngine.runAll(five, at("2026-12-11", 7, 0), rec5, 2L);
        check("time: fires at the chosen minute", rec5.fired.size() == 1, "fired " + rec5.fired.size());
        RuleEngine.runAll(five, at("2026-12-11", 7, 1), rec5, 3L);
        RuleEngine.runAll(five, at("2026-12-11", 7, 30), rec5, 4L);
        check("time: never twice in one day", rec5.fired.size() == 1, "fired " + rec5.fired.size());
        RuleEngine.runAll(five, at("2026-12-12", 7, 0), rec5, 5L);
        check("time: fires again the next day", rec5.fired.size() == 2, "fired " + rec5.fired.size());

        Rule late = new Rule(); late.trigger = Rule.TIME; late.minuteOfDay = 7 * 60; late.actions.add(Action.of(Rule.SOUND));
        Recorder rec5b = new Recorder();
        List<Rule> fiveb = new ArrayList<>(); fiveb.add(late);
        RuleEngine.runAll(fiveb, at("2026-12-11", 23, 0), rec5b, 1L);
        check("time: does not call at 11pm for a 7am rule", rec5b.fired.isEmpty(), "fired " + rec5b.fired.size());
        RuleEngine.runAll(fiveb, at("2026-12-11", 23, 30), rec5b, 2L);
        check("time: the missed day is not retried later", rec5b.fired.isEmpty(), "fired " + rec5b.fired.size());

        Rule once = new Rule(); once.trigger = Rule.TIME; once.minuteOfDay = 7 * 60; once.daily = false; once.actions.add(Action.of(Rule.SOUND));
        Recorder rec5c = new Recorder();
        List<Rule> fivec = new ArrayList<>(); fivec.add(once);
        RuleEngine.runAll(fivec, at("2026-12-11", 7, 0), rec5c, 1L);
        RuleEngine.runAll(fivec, at("2026-12-12", 7, 0), rec5c, 2L);
        check("time: a one-shot rule turns itself off", rec5c.fired.size() == 1 && !once.enabled,
                "fired " + rec5c.fired.size() + " enabled " + once.enabled);

        // 6. permission revoked after the rule was made
        Rule revoked = batteryRule(Rule.BATTERY_BELOW, 20);
        Recorder rec6 = new Recorder();
        rec6.error = "الصلاحية مش ممنوحة";
        List<Rule> six = new ArrayList<>(); six.add(revoked);
        RuleEngine.runAll(six, atMs("2026-12-11", 9, 0, 99000L).battery(20, false), rec6, 99000L);
        check("revoked permission: the rule reports it instead of pretending it ran",
                "الصلاحية مش ممنوحة".equals(revoked.lastError) && revoked.lastFiredAt == 0L,
                "error '" + revoked.lastError + "' firedAt " + revoked.lastFiredAt);
        rec6.error = null;
        RuleEngine.runAll(six, atMs("2026-12-11", 9, 1, 100000L).battery(21, false), rec6, 100000L);
        RuleEngine.runAll(six, atMs("2026-12-11", 9, 1, 100000L).battery(20, false), rec6, 100000L);
        check("revoked permission: it waits a minute before retrying, then runs",
                rec6.fired.size() == 1 && !revoked.lastError.isEmpty(), "fired " + rec6.fired.size());
        RuleEngine.runAll(six, atMs("2026-12-11", 9, 2, 200000L).battery(20, false), rec6, 200000L);
        check("revoked permission: after it is granted the rule runs and clears the error",
                rec6.fired.size() == 2 && revoked.lastError.isEmpty(), "fired " + rec6.fired.size() + " err '" + revoked.lastError + "'");

        // 7. a switched-off rule does nothing
        Rule offRule = batteryRule(Rule.BATTERY_BELOW, 50);
        offRule.enabled = false;
        Recorder rec7 = new Recorder();
        List<Rule> seven = new ArrayList<>(); seven.add(offRule);
        RuleEngine.runAll(seven, at("2026-12-11", 9, 0).battery(10, false), rec7, 1L);
        check("disabled rule never fires", rec7.fired.isEmpty(), "fired " + rec7.fired.size());

        // 8. no rules at all
        check("no rules: the loop runs and does nothing",
                RuleEngine.runAll(new ArrayList<Rule>(), at("2026-12-11", 9, 0).battery(5, false), new Recorder(), 1L) == 0,
                "returned something else");

        // 9. state survives being written and read back (this is what a reboot relies on)
        Rule saved = batteryRule(Rule.BATTERY_BELOW, 10);
        saved.armed = false;
        saved.lastCallId = "call-9";
        saved.firedDay = "2026-12-11";
        saved.title = "قاعدة البطارية";
        Rule back = null;
        try {
            back = Rule.fromJson(saved.toJson());
        } catch (Exception e) {
            back = null;
        }
        check("state survives a save and a reload",
                back != null && !back.armed && "call-9".equals(back.lastCallId)
                        && "2026-12-11".equals(back.firedDay) && "قاعدة البطارية".equals(back.title),
                back == null ? "null" : ("armed " + back.armed + " call " + back.lastCallId));

        // 10. the SIM choice: labels, when the control shows, and that the picked SIM is the one used
        check("sim labels are plain: ١ and ٢",
                "الشريحة ١".equals(RuleEngine.simLabel(0)) && "الشريحة ٢".equals(RuleEngine.simLabel(1)),
                RuleEngine.simLabel(0) + " / " + RuleEngine.simLabel(1));
        check("single SIM hides the control",
                !RuleEngine.showSimChoice(1) && !RuleEngine.showSimChoice(0) && RuleEngine.showSimChoice(2),
                "1->" + RuleEngine.showSimChoice(1) + " 2->" + RuleEngine.showSimChoice(2));

        RuleEngine.Snapshot twoSims = at("2026-12-11", 9, 0).battery(10, false);
        twoSims.activeSubs = new int[]{1, 2};

        Rule callOnSim2 = batteryRule(Rule.BATTERY_BELOW, 10);
        callOnSim2.actions.add(Action.of(Rule.CALL));
        callOnSim2.subId = 2;
        callOnSim2.simName = "الشريحة ٢";
        Recorder recCallSim = new Recorder();
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(callOnSim2)), twoSims, recCallSim, 5L);
        check("chosen SIM is the one the call goes out on",
                recCallSim.fired.size() == 1 && recCallSim.fired.get(0).subId == 2,
                recCallSim.fired.isEmpty() ? "nothing fired" : ("subId " + recCallSim.fired.get(0).subId));

        Rule smsOnSim2 = new Rule();
        smsOnSim2.primed = true;
        smsOnSim2.trigger = Rule.BATTERY_BELOW;
        smsOnSim2.pct = 10;
        Action smsAct2 = Action.of(Rule.SMS);
        smsAct2.text = "أنا هنا";
        smsOnSim2.actions.add(smsAct2);
        smsOnSim2.subId = 2;
        smsOnSim2.simName = "الشريحة ٢";
        Recorder recSmsSim = new Recorder();
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(smsOnSim2)), twoSims, recSmsSim, 5L);
        check("chosen SIM is the one the sms goes out on",
                recSmsSim.fired.size() == 1 && recSmsSim.fired.get(0).subId == 2
                        && "أنا هنا".equals(recSmsSim.fired.get(0).actions.get(0).text),
                recSmsSim.fired.isEmpty() ? "nothing fired" : ("subId " + recSmsSim.fired.get(0).subId));

        // 11. a SIM he picked that is gone: say so, never dial on another line
        Rule gone = batteryRule(Rule.BATTERY_BELOW, 10);
        gone.actions.add(Action.of(Rule.CALL));
        gone.subId = 2;
        gone.simName = "الشريحة ٢";
        RuleEngine.Snapshot onlySim1 = at("2026-12-11", 9, 0).battery(10, false);
        onlySim1.activeSubs = new int[]{1};
        Recorder recGone = new Recorder();
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(gone)), onlySim1, recGone, 7L);
        check("missing SIM: nothing runs, so it cannot fall back to the other line",
                recGone.fired.isEmpty(), "fired " + recGone.fired.size());
        check("missing SIM: the rule says which SIM is missing",
                gone.lastError != null && gone.lastError.contains("الشريحة ٢") && gone.lastError.contains("مش في التليفون"),
                "error " + gone.lastError);
        check("missing SIM: it waits ten minutes before saying it again",
                gone.retryAt == 7L + RuleEngine.SIM_RETRY_MS, "retryAt " + gone.retryAt);
        check("missing SIM: the rule is still armed for when the SIM comes back",
                gone.armed, "armed " + gone.armed);

        // 12. no SIM picked means the phone's own default, and that still runs
        Rule anySim = batteryRule(Rule.BATTERY_BELOW, 10);
        anySim.actions.add(Action.of(Rule.CALL));
        anySim.subId = -1;
        Recorder recAny = new Recorder();
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(anySim)), twoSims, recAny, 9L);
        check("no SIM picked: the rule still runs on the phone default",
                recAny.fired.size() == 1 && recAny.fired.get(0).subId == -1,
                recAny.fired.isEmpty() ? "nothing fired" : ("subId " + recAny.fired.get(0).subId));

        // 13. when the SIM list cannot be read we must not block the rule
        Rule unknown = batteryRule(Rule.BATTERY_BELOW, 10);
        unknown.actions.add(Action.of(Rule.CALL));
        unknown.subId = 2;
        Recorder recUnknown = new Recorder();
        RuleEngine.Snapshot noList = at("2026-12-11", 9, 0).battery(10, false);
        noList.activeSubs = null;
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(unknown)), noList, recUnknown, 11L);
        check("unknown SIM list does not block a rule", recUnknown.fired.size() == 1,
                "fired " + recUnknown.fired.size());

        // 14. the card shows which SIM, and the choice survives a save and a reload
        Rule shown = new Rule();
        Action shownAct = Action.of(Rule.CALL);
        shownAct.target = "01001234567";
        shown.actions.add(shownAct);
        shown.simName = "الشريحة ٢";
        shown.subId = 4;
        Rule shownBack = null;
        try { shownBack = Rule.fromJson(shown.toJson()); } catch (Exception e) { shownBack = null; }
        check("the rule card says which SIM it uses",
                Rule.describeAction(shown).contains("الشريحة ٢"), Rule.describeAction(shown));
        check("the SIM choice survives a save and a reload",
                shownBack != null && shownBack.subId == 4 && "الشريحة ٢".equals(shownBack.simName),
                shownBack == null ? "null" : ("subId " + shownBack.subId + " name " + shownBack.simName));

        // 15. battery percent comes from level and scale, whatever the phone's capacity is
        check("percent: a normal scale of 100", RuleEngine.percent(50, 100) == 50, "" + RuleEngine.percent(50, 100));
        check("percent: a scale of 1000", RuleEngine.percent(250, 1000) == 25, "" + RuleEngine.percent(250, 1000));
        check("percent: unknown level is -1, not a guess", RuleEngine.percent(-1, 100) == -1, "" + RuleEngine.percent(-1, 100));
        check("percent: a broken scale is -1", RuleEngine.percent(50, 0) == -1, "" + RuleEngine.percent(50, 0));

        System.out.println();
        System.out.println("passed " + passed + ", failed " + failed);
        return failed;
    }

    public static void main(String[] args) {
        System.exit(run() == 0 ? 0 : 1);
    }
}
