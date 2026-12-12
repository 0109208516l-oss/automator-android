package com.manhazem.automator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * The clip is copied into the app the moment he picks it, so the rule keeps working even if the original is
 * moved, renamed or deleted, or the permission to it goes away.
 */
@RunWith(AndroidJUnit4.class)
public class ClipStoreTest {

    private File source;

    @Before
    public void makeAFileToPick() throws IOException {
        Helper.clearRules();
        Helper.grant(Manifest.permission.MODIFY_AUDIO_SETTINGS);
        int sampleRate = 8000;
        byte[] pcm = new byte[sampleRate * 2];
        for (int i = 0; i < sampleRate; i++) {
            short v = (short) (Math.sin(2 * Math.PI * 440 * i / sampleRate) * 4000);
            pcm[i * 2] = (byte) (v & 0xff);
            pcm[i * 2 + 1] = (byte) ((v >> 8) & 0xff);
        }
        byte[] header = new byte[44];
        header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
        putInt(header, 4, 36 + pcm.length);
        header[8] = 'W'; header[9] = 'A'; header[10] = 'V'; header[11] = 'E';
        header[12] = 'f'; header[13] = 'm'; header[14] = 't'; header[15] = ' ';
        putInt(header, 16, 16);
        putShort(header, 20, (short) 1);
        putShort(header, 22, (short) 1);
        putInt(header, 24, sampleRate);
        putInt(header, 28, sampleRate * 2);
        putShort(header, 32, (short) 2);
        putShort(header, 34, (short) 16);
        header[36] = 'd'; header[37] = 'a'; header[38] = 't'; header[39] = 'a';
        putInt(header, 40, pcm.length);
        source = new File(Helper.app().getCacheDir(), "picked-clip.wav");
        try (FileOutputStream out = new FileOutputStream(source)) {
            out.write(header);
            out.write(pcm);
        }
        System.out.println("FILE TO PICK: " + source.getAbsolutePath() + " (" + source.length() + " bytes)");
    }

    private static void putInt(byte[] b, int at, int v) {
        b[at] = (byte) (v & 0xff); b[at + 1] = (byte) ((v >> 8) & 0xff);
        b[at + 2] = (byte) ((v >> 16) & 0xff); b[at + 3] = (byte) ((v >> 24) & 0xff);
    }

    private static void putShort(byte[] b, int at, short v) {
        b[at] = (byte) (v & 0xff); b[at + 1] = (byte) ((v >> 8) & 0xff);
    }

    @Test
    public void theClipIsCopiedInAndKeepsWorkingWhenTheOriginalGoesAway() throws Exception {
        String copy = ClipStore.copyIn(Helper.app(), Uri.fromFile(source), "picked-clip.wav");
        System.out.println("COPIED TO: " + copy);
        assertNotNull(copy);
        assertTrue("the copy exists", ClipStore.exists(copy));
        assertEquals("the copy is the whole file", source.length(), new File(copy).length());

        Rule r = new Rule();
        Action act = Action.of(Rule.SOUND);
        act.clipUri = Uri.fromFile(source).toString();
        act.clipName = "picked-clip.wav";
        act.clipPath = copy;
        r.actions.add(act);

        // the original disappears: the copy is what the rule plays from now on
        assertTrue("the original is deleted", source.delete());
        assertFalse("the original is really gone", source.exists());
        System.out.println("ORIGINAL DELETED, the rule still has its copy: " + ClipStore.exists(copy));

        String err = Actions.run(Helper.app(), r);
        System.out.println("PLAYING THE STORED COPY RETURNED: " + (err == null ? "no error" : err));
        assertNull("the stored copy plays without an error", err);
        // let this clip finish and put the media volume back before the next test measures it
        Thread.sleep(2500);
        System.out.println("THE CLIP FINISHED BEFORE THE NEXT TEST");

        ClipStore.delete(copy);
        assertFalse("the copy is gone when the rule is deleted", ClipStore.exists(copy));
        System.out.println("COPY DELETED WITH THE RULE");
    }

    @Test
    public void aRuleThatOnlyHasTheCopyIsStillAPlayableRule() {
        Rule r = new Rule();
        Action stored = Action.of(Rule.SOUND);
        stored.clipPath = "/data/user/0/" + Helper.app().getPackageName() + "/files/clips/some.mp3";
        r.actions.add(stored);
        assertTrue("a rule with a stored copy counts as having a clip", Clip.hasClip(r));
        Rule old = new Rule();
        Action uriOnly = Action.of(Rule.SOUND);
        uriOnly.clipUri = "content://media/external/audio/media/7";
        old.actions.add(uriOnly);
        assertTrue("an old rule with only a uri still counts", Clip.hasClip(old));
        assertFalse("a rule with neither does not", Clip.hasClip(new Rule()));
    }
}
