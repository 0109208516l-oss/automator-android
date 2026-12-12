package com.manhazem.automator;

/**
 * The parts of "play his own audio clip" that are decisions rather than Android calls, so they can be
 * tested on a plain JVM: is a clip chosen, how long may it play, what does he see when the file is gone,
 * and what happens to the media volume while it plays.
 */
public class Clip {

    /** A long file must not play forever. One minute, then it stops and the volume goes back. */
    public static final long MAX_MS = 60000L;

    public static boolean hasClip(Action a) {
        if (a == null) return false;
        if (a.clipPath != null && !a.clipPath.isEmpty()) return true;      // the app's own copy
        return a.clipUri != null && !a.clipUri.isEmpty();                  // an old rule, before the copy existed
    }

    /** True when any of the rule's actions plays his own file. */
    public static boolean hasClip(Rule r) {
        if (r == null || r.actions == null) return false;
        for (Action a : r.actions) if (a.playsHisClip() || hasClip(a)) return true;
        return false;
    }

    /** The picker hands back a content:// uri; older files come back as file://. */
    public static boolean looksLikeAPick(String uri) {
        return uri != null && (uri.startsWith("content://") || uri.startsWith("file://"));
    }

    /** How long to play: the clip's own length, capped. Unknown length means the cap. */
    public static long playMs(long reportedMs) {
        if (reportedMs <= 0) return MAX_MS;
        return Math.min(reportedMs, MAX_MS);
    }

    /**
     * Said on the rule when the app cannot open the clip it plays any more. The file itself is usually still
     * on the phone: what broke is the app's hold on where it was, so the words must not claim it is gone.
     */
    public static String unreadableMessage(Action a) {
        String name = (a == null || a.clipName == null || a.clipName.isEmpty())
                ? "المقطع اللي اخترته"
                : "«" + a.clipName + "»";
        return name + ": مش قادر أفتحه. القاعدة لسه بتشاور على الملف القديم، اختار المقطع تاني من الكارت.";
    }

    /** The card's line for a rule whose clip cannot be opened, whatever happened to the original file. */
    public static String repickLine() {
        return "القاعدة دي لسه بتشاور على الملف القديم، والتطبيق مش قادر يفتحه خلاص. "
                + "اختار المقطع تاني مرة واحدة وهيتحفظ جوه التطبيق.";
    }

    public static final String REPICK_BUTTON = "اختار المقطع تاني";

    /**
     * Is this stored error the old "I cannot open the clip" sentence? Once the clip can be opened again that
     * sentence is no longer true, so the card must stop printing it instead of repeating an old failure.
     */
    public static boolean isClipComplaint(String message) {
        if (message == null || message.isEmpty()) return false;
        return message.contains("مش قادر أفتحه") || message.contains("مش موجود في التليفون");
    }

    /**
     * Whether the card must offer the one-tap fix: a rule that plays his own clip, has one on record, and
     * neither the app's copy nor the file the rule still points at can be opened right now.
     */
    public static boolean needsRepick(Action a, boolean clipOpenable) {
        if (a == null) return false;
        boolean playsHisClip = Rule.SOUND.equals(a.type) || Rule.CLIP.equals(a.type);
        return playsHisClip && hasClip(a) && !clipOpenable;
    }

    /** True when any action of the rule is a clip the app cannot open right now. */
    public static boolean needsRepick(Rule r, boolean clipOpenable) {
        if (r == null || r.actions == null) return false;
        for (Action a : r.actions) if (needsRepick(a, clipOpenable)) return true;
        return false;
    }

    /**
     * The media volume around a clip: up to the top while it plays, then exactly what he had before.
     * A second clip that starts while the first is playing keeps the original value, so the phone still
     * goes back to where he left it.
     */
    public static class VolumeSteps {
        public int saved = -1;      // what he had before we touched it, -1 when untouched
        public int applied = -1;    // what the phone should be set to now

        public void raise(int current, int max) {
            if (saved < 0) saved = current;
            applied = max >= 0 ? max : current;
        }

        public void restore() {
            if (saved >= 0) applied = saved;
            saved = -1;
        }

        public boolean touched() {
            return saved >= 0;
        }
    }
}
