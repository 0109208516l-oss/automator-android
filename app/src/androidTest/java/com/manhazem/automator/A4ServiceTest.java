package com.manhazem.automator;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.os.Build;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.hamcrest.Matchers;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The monitoring service really starts on the phone, stays up, and shows its own notification. */
@RunWith(AndroidJUnit4.class)
public class A4ServiceTest {

    @Before
    public void oneQuietRule() {
        Helper.clearRules();
        if (Build.VERSION.SDK_INT >= 33) Helper.grant(Manifest.permission.POST_NOTIFICATIONS);
        Helper.grant(Manifest.permission.VIBRATE);

        Rule r = new Rule();
        r.trigger = Rule.BATTERY_BELOW;
        r.pct = 5;                      // will not fire during the test
        r.actions.add(Action.of(Rule.VIBRATE));
        new RuleStore(Helper.app()).put(r);
    }

    @Test
    public void startingTheMonitorRunsTheServiceAndShowsTheNotification() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            onView(withText(Matchers.startsWith("المراقبة"))).perform(scrollTo(), click());
            assertTrue("the app recorded that monitoring is on", new RuleStore(Helper.app()).watchOn());

            boolean running = Helper.waitForShell(
                    "dumpsys activity services " + Helper.pkg(), "WatchService", 30);
            System.out.println("SERVICE RUNNING: " + running);
            assertTrue("WatchService is running on the phone", running);

            boolean notified = Helper.waitForShell(
                    "dumpsys notification --noredact", "مهام الموبايل شغالة", 20);
            System.out.println("ONGOING NOTIFICATION SHOWN: " + notified);
            assertTrue("the ongoing notification is there", notified);

            // and it stays up
            try { Thread.sleep(20000); } catch (InterruptedException ignored) { }
            boolean stillRunning = Helper.shell("dumpsys activity services " + Helper.pkg()).contains("WatchService");
            System.out.println("SERVICE STILL RUNNING AFTER 20s: " + stillRunning);
            assertTrue("WatchService is still running 20 seconds later", stillRunning);

            onView(withText(Matchers.startsWith("المراقبة"))).perform(scrollTo(), click());
        }
    }
}
