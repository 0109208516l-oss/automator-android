package com.manhazem.automator;

import java.util.ArrayList;
import java.util.List;

/** Plain-JVM tests for the "play his own clip" decisions. No Android, no device. */
public class ClipTest {

    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name + "  " + detail); }
    }

    static class Recorder implements RuleEngine.Executor {
        final List<Rule> fired = new ArrayList<>();
        String answer = null;
        public String run(Rule rule) { fired.add(rule); return answer; }
    }

    static Rule clipRule(String uri, String name) {
        Rule r = new Rule();
        r.primed = true;        // an established rule, not the first reading
        r.trigger = Rule.BATTERY_BELOW;
        r.pct = 10;
        Action a = Action.of(Rule.CLIP);
        a.clipUri = uri;
        a.clipName = name;
        r.actions.add(a);
        return r;
    }

    static RuleEngine.Snapshot lowBattery() {
        return new RuleEngine.Snapshot().at(1000L, "2026-12-11", 9 * 60).battery(10, false);
    }

    public static int run() {
        // 1. the clip he picked is the one handed to the player
        Rule withClip = clipRule("content://media/external/audio/media/42", "نغمة.mp3");
        Recorder rec = new Recorder();
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(withClip)), lowBattery(), rec, 1000L);
        check("the chosen clip is what gets played",
                rec.fired.size() == 1
                        && "content://media/external/audio/media/42".equals(rec.fired.get(0).actions.get(0).clipUri)
                        && "نغمة.mp3".equals(rec.fired.get(0).actions.get(0).clipName),
                rec.fired.isEmpty() ? "nothing fired" : ("uri " + rec.fired.get(0).actions.get(0).clipUri));

        // 2. a long file is capped, a short one plays its own length
        check("a long clip is capped at a minute", Clip.playMs(300000L) == Clip.MAX_MS, "" + Clip.playMs(300000L));
        check("a short clip plays its own length", Clip.playMs(5000L) == 5000L, "" + Clip.playMs(5000L));
        check("an unknown length falls back to the cap",
                Clip.playMs(0L) == Clip.MAX_MS && Clip.playMs(-1L) == Clip.MAX_MS, "" + Clip.playMs(-1L));

        // 3. the volume goes to the top while it plays, and comes back to what he had
        Clip.VolumeSteps vol = new Clip.VolumeSteps();
        vol.raise(3, 15);
        check("volume goes to the top", vol.applied == 15 && vol.saved == 3, "applied " + vol.applied + " saved " + vol.saved);
        vol.raise(15, 15);          // a second clip starting while the first plays
        check("a second clip keeps the original volume to restore", vol.saved == 3 && vol.applied == 15,
                "applied " + vol.applied + " saved " + vol.saved);
        vol.restore();
        check("volume goes back to what he had", vol.applied == 3 && !vol.touched(), "applied " + vol.applied);
        Clip.VolumeSteps untouched = new Clip.VolumeSteps();
        untouched.restore();
        check("restoring an untouched volume changes nothing", untouched.applied == -1 && !untouched.touched(),
                "applied " + untouched.applied);

        // 4. a file the app cannot open says exactly that, and never claims the file is gone
        Rule gone = clipRule("content://media/external/audio/media/42", "نغمة.mp3");
        Recorder missing = new Recorder();
        missing.answer = Clip.unreadableMessage(gone.actions.get(0));
        RuleEngine.runAll(new ArrayList<Rule>(java.util.Arrays.asList(gone)), lowBattery(), missing, 2000L);
        check("a clip the app cannot open is reported on the rule",
                gone.lastError != null && gone.lastError.contains("مش قادر أفتحه")
                        && gone.lastError.contains("نغمة.mp3"),
                "error " + gone.lastError);
        check("the rule never claims the file is missing from the phone",
                gone.lastError != null && !gone.lastError.contains("مش موجود في التليفون"),
                "error " + gone.lastError);
        check("a clip that cannot be opened does not crash the loop", missing.fired.size() == 1, "fired " + missing.fired.size());
        Rule unnamed = clipRule("content://media/external/audio/media/42", "");
        check("the same sentence with no file name still reads plainly",
                Clip.unreadableMessage(unnamed.actions.get(0)).contains("المقطع اللي اخترته"), Clip.unreadableMessage(unnamed.actions.get(0)));

        // the card's own fix line: it says the rule still points at the old file, not that the file is gone
        String line = Clip.repickLine();
        check("the card says the rule still points at the old file",
                line.contains("الملف القديم") && line.contains("مش قادر يفتحه"), line);
        check("the card does not claim the file is missing",
                !line.contains("مش موجود") && !line.contains("التليفون"), line);
        check("the one-tap fix is named on the card", Clip.REPICK_BUTTON.contains("اختار المقطع تاني"), Clip.REPICK_BUTTON);

        // when the card must offer the fix, and when it must not
        Rule needsFix = clipRule("content://media/external/audio/media/42", "نغمة.mp3");
        check("a rule whose clip cannot be opened gets the one-tap fix",
                Clip.needsRepick(needsFix, false), "no fix offered");
        check("a rule whose clip opens right now gets no fix",
                !Clip.needsRepick(needsFix, true), "fix offered although the clip opens");
        Rule noClipAtAll = new Rule();
        noClipAtAll.actions.add(Action.of(Rule.SOUND));
        check("a rule with no clip on record gets no fix line", !Clip.needsRepick(noClipAtAll, false), "fix offered");
        Rule callRule = new Rule();
        Action callAct = Action.of(Rule.CALL);
        callAct.clipUri = "content://media/external/audio/media/42";
        callRule.actions.add(callAct);
        check("a rule that does not play a clip gets no fix line", !Clip.needsRepick(callRule, false), "fix offered");

        // a stored failure that is no longer true must not keep being printed
        check("an old 'cannot open the clip' line is recognised as stale",
                Clip.isClipComplaint(Clip.unreadableMessage(gone.actions.get(0)))
                        && Clip.isClipComplaint("«نغمة.mp3» مش موجود في التليفون")
                        && !Clip.isClipComplaint("مفيش صلاحية") && !Clip.isClipComplaint(""), "isClipComplaint");

        // 5. what counts as a chosen clip
        check("no clip means no clip",
                !Clip.hasClip((Rule) null) && !Clip.hasClip(new Rule()) && Clip.hasClip(withClip), "hasClip");
        check("the picker's uri is recognised",
                Clip.looksLikeAPick("content://x/y") && Clip.looksLikeAPick("file:///sdcard/a.mp3")
                        && !Clip.looksLikeAPick("https://example.com/a.mp3") && !Clip.looksLikeAPick(""), "looksLikeAPick");

        // 6. the clip survives a save and a reload, and the card says which clip
        Rule back = null;
        try { back = Rule.fromJson(withClip.toJson()); } catch (Exception e) { back = null; }
        check("the clip survives a save and a reload",
                back != null && "content://media/external/audio/media/42".equals(back.actions.get(0).clipUri)
                        && "نغمة.mp3".equals(back.actions.get(0).clipName),
                back == null ? "null" : ("uri " + back.actions.get(0).clipUri));
        check("the rule card says which clip it plays",
                Rule.describeAction(withClip).contains("نغمة.mp3"), Rule.describeAction(withClip));
        Rule plainSound = new Rule();
        plainSound.actions.add(Action.of(Rule.SOUND));
        check("the loud sound action is still its own thing",
                "يعمل صوت عالي".equals(Rule.describeAction(plainSound)), Rule.describeAction(plainSound));

        // the app keeps its own copy now: a rule with a copy still counts, and the copy survives a reload
        Rule stored = new Rule();
        Action storedAct = Action.of(Rule.SOUND);
        storedAct.clipPath = "/data/user/0/com.manhazem.automator/files/clips/1-ring.mp3";
        storedAct.clipName = "ring.mp3";
        stored.actions.add(storedAct);
        check("a rule with the app's own copy counts as having a clip", Clip.hasClip(stored), "no clip");
        try {
            Rule reloaded = Rule.fromJson(org.json.JSONObject.class.cast(stored.toJson()));
            check("the copy's path survives being saved and read again",
                    reloaded != null && storedAct.clipPath.equals(reloaded.actions.get(0).clipPath),
                    reloaded == null ? "null" : reloaded.actions.get(0).clipPath);
            check("and the card still names the file", Rule.describeAction(reloaded).contains("ring.mp3"),
                    Rule.describeAction(reloaded));
        } catch (Exception e) {
            check("the copy's path survives being saved and read again", false, e.toString());
        }

        System.out.println();
        System.out.println("passed " + passed + ", failed " + failed);
        return failed;
    }

    public static void main(String[] args) {
        System.exit(run() == 0 ? 0 : 1);
    }
}
