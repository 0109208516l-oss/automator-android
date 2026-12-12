package com.manhazem.automator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.media.AudioManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * His own audio clip, on the real device: it plays, the media volume goes to the top and comes back,
 * and a file that is gone is reported instead of crashing.
 */
@RunWith(AndroidJUnit4.class)
public class Z2ClipTest {

    private File wav;

    @Before
    public void makeAShortClip() throws IOException {
        Helper.clearRules();
        Helper.grant(Manifest.permission.MODIFY_AUDIO_SETTINGS);

        // one second of a quiet tone, written by the test so there is a real file to play
        int sampleRate = 8000;
        int samples = sampleRate;
        byte[] pcm = new byte[samples * 2];
        for (int i = 0; i < samples; i++) {
            short v = (short) (Math.sin(2 * Math.PI * 440 * i / sampleRate) * 4000);
            pcm[i * 2] = (byte) (v & 0xff);
            pcm[i * 2 + 1] = (byte) ((v >> 8) & 0xff);
        }
        int dataLen = pcm.length;
        byte[] header = new byte[44];
        header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
        putInt(header, 4, 36 + dataLen);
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
        putInt(header, 40, dataLen);

        wav = new File(Helper.app().getFilesDir(), "test-clip.wav");
        try (FileOutputStream out = new FileOutputStream(wav)) {
            out.write(header);
            out.write(pcm);
        }
        System.out.println("TEST CLIP: " + wav.getAbsolutePath() + " (" + wav.length() + " bytes)");
    }

    private static void putInt(byte[] b, int at, int v) {
        b[at] = (byte) (v & 0xff); b[at + 1] = (byte) ((v >> 8) & 0xff);
        b[at + 2] = (byte) ((v >> 16) & 0xff); b[at + 3] = (byte) ((v >> 24) & 0xff);
    }

    private static void putShort(byte[] b, int at, short v) {
        b[at] = (byte) (v & 0xff); b[at + 1] = (byte) ((v >> 8) & 0xff);
    }

    @Test
    public void hisClipPlaysAndTheVolumeComesBack() {
        AudioManager am = (AudioManager) Helper.app().getSystemService(Context.AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 2, 0);
        int before = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        System.out.println("MEDIA VOLUME BEFORE: " + before + " (max " + max + ")");

        Rule r = new Rule();
        Action act = Action.of(Rule.CLIP);
        act.clipUri = android.net.Uri.fromFile(wav).toString();
        act.clipName = "test-clip.wav";
        r.actions.add(act);

        String err = Actions.run(Helper.app(), r);
        System.out.println("PLAYING HIS CLIP RETURNED: " + (err == null ? "no error" : err));
        assertNull("the clip played without an error", err);

        int during = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        System.out.println("MEDIA VOLUME WHILE PLAYING: " + during);
        assertEquals("the media volume went to the top while it plays", max, during);

        try { Thread.sleep(4000); } catch (InterruptedException ignored) { }
        int after = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        System.out.println("MEDIA VOLUME AFTER: " + after);
        assertEquals("the media volume came back to what he had", before, after);
    }

    @Test
    public void aClipThatIsGoneIsReportedInsteadOfCrashing() {
        Rule r = new Rule();
        Action act = Action.of(Rule.CLIP);
        act.clipUri = "content://com.manhazem.automator.nothing/1";
        act.clipName = "نغمة.mp3";
        r.actions.add(act);
        String err = Actions.run(Helper.app(), r);
        System.out.println("MISSING CLIP RETURNED: " + err);
        assertNotNull("a clip that cannot be opened is reported, not swallowed", err);
        assertTrue("the report says the app cannot open it", err.contains("مش قادر أفتحه"));
        assertTrue("the report names the file", err.contains("نغمة.mp3"));
        assertFalse("the report does not claim the file left the phone", err.contains("مش موجود في التليفون"));

        // «يعمل صوت» with no file chosen is the app's own loud sound, which is the merged action
        Rule noClip = new Rule();
        noClip.actions.add(Action.of(Rule.SOUND));
        String err2 = Actions.run(Helper.app(), noClip);
        System.out.println("SOUND ACTION WITH NO FILE CHOSEN RETURNED: " + (err2 == null ? "no error (it played the app's sound)" : err2));
        assertNull("a sound action with no file plays the app's own sound", err2);
    }
}
