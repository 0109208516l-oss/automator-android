package com.manhazem.automator;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.anyOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.intent.Intents;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.OutputStream;

/**
 * The phone he uses kills apps while the file picker is in front of them, and the clip he picks has to end up
 * inside the rule anyway. This drives the real screen: a rule pointing at a file the app cannot open, the
 * one-tap fix on the card, a real file from a real provider, and the rule afterwards.
 */
@RunWith(AndroidJUnit4.class)
public class B1ClipRepickTest {

    @Before
    public void cleanStart() {
        Helper.clearRules();
        Helper.grant(Manifest.permission.MODIFY_AUDIO_SETTINGS);
        PickLog.clear(Helper.app());
        PickState.clear(Helper.app());
    }

    /** A real audio file behind a real provider uri, which is the shape his picker hands back. */
    private Uri putAnAudioFile() throws Exception {
        int sampleRate = 8000;
        int samples = sampleRate / 2;
        byte[] pcm = new byte[samples * 2];
        for (int i = 0; i < samples; i++) {
            short v = (short) (Math.sin(2 * Math.PI * 440 * i / sampleRate) * 3000);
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

        ContentValues v = new ContentValues();
        v.put(MediaStore.Audio.Media.DISPLAY_NAME, "picked-ring.wav");
        v.put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav");
        Uri item = Helper.app().getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
        assertNotNull("the provider took the file", item);
        try (OutputStream out = Helper.app().getContentResolver().openOutputStream(item)) {
            out.write(header);
            out.write(pcm);
        }
        System.out.println("A FILE THE PICKER CAN HAND BACK: " + item + " (" + (header.length + pcm.length) + " bytes)");
        return item;
    }

    private static void putInt(byte[] b, int at, int v) {
        b[at] = (byte) (v & 0xff); b[at + 1] = (byte) ((v >> 8) & 0xff);
        b[at + 2] = (byte) ((v >> 16) & 0xff); b[at + 3] = (byte) ((v >> 24) & 0xff);
    }

    private static void putShort(byte[] b, int at, short v) {
        b[at] = (byte) (v & 0xff); b[at + 1] = (byte) ((v >> 8) & 0xff);
    }

    @Test
    public void fixingTheClipFromTheCardPutsItInsideTheRule() throws Exception {
        Rule r = new Rule();
        r.action = Rule.SOUND;
        r.trigger = Rule.BATTERY_BELOW;
        r.pct = 100;
        r.clipUri = "content://media/external/audio/media/999999";
        r.clipName = "old-ring.mp3";
        r.lastError = "«old-ring.mp3» مش موجود في التليفون";     // what the old build left on the rule
        new RuleStore(Helper.app()).put(r);

        Uri picked = putAnAudioFile();
        long pickedBytes = 44 + 8000;    // the wav above

        Intents.init();
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            // the card tells the truth about the old file, and offers the fix without opening the form
            onView(withText(Clip.repickLine())).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(Clip.REPICK_BUTTON)).perform(scrollTo()).check(matches(isDisplayed()));
            // the old sentence that claimed the file was gone is not on the screen any more
            onView(withText("آخر مرة: " + r.lastError)).check(doesNotExist());

            Instrumentation.ActivityResult ok = new Instrumentation.ActivityResult(
                    Activity.RESULT_OK,
                    new Intent().setData(picked).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            intending(anyOf(hasAction(Intent.ACTION_OPEN_DOCUMENT), hasAction(Intent.ACTION_GET_CONTENT),
                    hasAction(Intent.ACTION_CHOOSER))).respondWith(ok);
            onView(withText(Clip.REPICK_BUTTON)).perform(scrollTo(), click());
            Thread.sleep(2500);

            Rule after = new RuleStore(Helper.app()).get(r.id);
            assertNotNull("the rule is still there", after);
            String onScreen = Helper.shell("dumpsys activity activities | grep -m2 -E 'mResumedActivity|topResumedActivity'");
            String facts = "uri=" + after.clipUri + " path=" + after.clipPath + " error=" + after.lastError
                    + " | on screen: " + onScreen.trim()
                    + " | log: " + PickLog.text(Helper.app()).replace("\n", " ; ");
            System.out.println("THE RULE AFTER THE PICK: " + facts);
            assertTrue("the rule now points at a copy inside the app — " + facts, ClipStore.exists(after.clipPath));
            assertEquals("the copy is the whole file — " + facts, pickedBytes, new File(after.clipPath).length());
            assertEquals("the old failure sentence is cleared — " + facts, "", after.lastError);
            assertNull("the stored copy plays — " + facts, Actions.run(Helper.app(), after));
            Thread.sleep(1500);
            onView(withText(Clip.repickLine())).check(doesNotExist());
            System.out.println("PICK LOG AFTER THE FIX:\n" + PickLog.text(Helper.app()));
        } finally {
            Intents.release();
        }
    }

    @Test
    public void thePickStillKnowsWhichRuleItIsForAfterTheAppIsKilled() {
        PickState.save(Helper.app(), "rule-42", "content://media/external/audio/media/7", "ring.mp3",
                "/data/user/0/" + Helper.pkg() + "/files/clips/7-ring.mp3", true);
        assertEquals("the rule the pick is for is written down", "rule-42", PickState.ruleId(Helper.app()));
        assertEquals("so is the file", "content://media/external/audio/media/7", PickState.uri(Helper.app()));
        assertEquals("and its name", "ring.mp3", PickState.name(Helper.app()));
        assertTrue("and whether the form was open", PickState.formWasOpen(Helper.app()));
        System.out.println("ON DISK, SURVIVES A KILL: rule=" + PickState.ruleId(Helper.app())
                + " uri=" + PickState.uri(Helper.app()) + " path=" + PickState.path(Helper.app()));
        PickState.clear(Helper.app());
        assertEquals("and it is cleared once the pick is dealt with", "", PickState.ruleId(Helper.app()));
    }
}
