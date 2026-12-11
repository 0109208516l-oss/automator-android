package com.manhazem.automator;

/**
 * The parts of "play his own audio clip" that are decisions rather than Android calls, so they can be
 * tested on a plain JVM: is a clip chosen, how long may it play, what does he see when the file is gone,
 * and what happens to the media volume while it plays.
 */
public class Clip {

    /** A long file must not play forever. One minute, then it stops and the volume goes back. */
    public static final long MAX_MS = 60000L;

    public static boolean hasClip(Rule r) {
        if (r == null) return false;
        if (r.clipPath != null && !r.clipPath.isEmpty()) return true;      // the app's own copy
        return r.clipUri != null && !r.clipUri.isEmpty();                  // an old rule, before the copy existed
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

    /** Said on the rule when the file was deleted or moved since he picked it. */
    public static String missingMessage(Rule r) {
        String name = (r == null || r.clipName == null || r.clipName.isEmpty())
                ? "المقطع اللي اخترته"
                : "«" + r.clipName + "»";
        return name + " مش موجود في التليفون";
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
