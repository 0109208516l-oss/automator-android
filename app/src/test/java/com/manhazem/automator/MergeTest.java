package com.manhazem.automator;

import org.json.JSONObject;

/**
 * Plain-JVM checks for the merged «يعمل صوت» action: an old clip rule must still play its file, and an old
 * loud-sound rule must still be the built-in sound.
 */
public class MergeTest {

    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name + "  " + detail); }
    }

    static Rule oldRule(String action, String clipUri, String clipName) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", "old-1");
            o.put("enabled", true);
            o.put("trigger", Rule.BATTERY_BELOW);
            o.put("pct", 10);
            o.put("action", action);
            o.put("clipUri", clipUri);
            o.put("clipName", clipName);
            return Rule.fromJson(o);
        } catch (Exception e) {
            return null;
        }
    }

    public static int run() {
        Rule oldClip = oldRule("clip", "content://media/external/audio/media/42", "نغمة.mp3");
        check("an old clip rule opens as the merged sound action",
                oldClip != null && Rule.SOUND.equals(oldClip.actions.get(0).type),
                oldClip == null ? "null" : oldClip.actions.get(0).type);
        check("its file is still selected",
                oldClip != null && "content://media/external/audio/media/42".equals(oldClip.actions.get(0).clipUri),
                oldClip == null ? "null" : oldClip.actions.get(0).clipUri);
        check("and the card still says which file it plays",
                oldClip != null && Rule.describeAction(oldClip).contains("نغمة.mp3"),
                oldClip == null ? "null" : Rule.describeAction(oldClip));

        Rule oldSound = oldRule("sound", "", "");
        check("an old loud-sound rule is still the built-in sound",
                oldSound != null && Rule.SOUND.equals(oldSound.actions.get(0).type)
                        && "يعمل صوت عالي".equals(Rule.describeAction(oldSound)),
                oldSound == null ? "null" : Rule.describeAction(oldSound));

        Rule merged = new Rule();
        Action mergedAct = Action.of(Rule.SOUND);
        mergedAct.clipUri = "content://media/external/audio/media/7";
        mergedAct.clipName = "طارق.mp3";
        merged.actions.add(mergedAct);
        check("a new rule with a file describes the file",
                Rule.describeAction(merged).contains("طارق.mp3"), Rule.describeAction(merged));

        System.out.println();
        System.out.println("passed " + passed + ", failed " + failed);
        return failed;
    }

    public static void main(String[] args) {
        System.exit(run() == 0 ? 0 : 1);
    }
}
