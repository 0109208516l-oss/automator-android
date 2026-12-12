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
import androidx.test.uiautomator.UiDevice;

import org.hamcrest.Matchers;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Calendar;

/** A time rule, one minute ahead, with the app in the background: it has to fire on its own. */
@RunWith(AndroidJUnit4.class)
public class A5TimeRuleBackgroundTest {

    private static int minutesFromMidnightPlus(int plusMinutes) {
        Calendar c = Calendar.getInstance();
        int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        return (now + plusMinutes) % (24 * 60);
    }

    @Before
    public void oneTimeRule() {
        Helper.clearRules();
        if (Build.VERSION.SDK_INT >= 33) Helper.grant(Manifest.permission.POST_NOTIFICATIONS);

        Rule r = new Rule();
        r.trigger = Rule.TIME;
        r.minuteOfDay = minutesFromMidnightPlus(1);
        r.daily = false;                 // one shot, so it cannot fire twice and fool the test
        r.actions.add(Action.of(Rule.SOUND));
        new RuleStore(Helper.app()).put(r);
        System.out.println("TIME RULE SET FOR MINUTE " + r.minuteOfDay + " (one minute ahead)");
    }

    @Test
    public void theTimeRuleFiresWhileTheAppIsInTheBackground() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            onView(withText(Matchers.startsWith("المراقبة"))).perform(scrollTo(), click());
            assertTrue(new RuleStore(Helper.app()).watchOn());
        }

        // leave the app: the rule has to work with nothing on screen
        UiDevice device = UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation());
        device.pressHome();
        System.out.println("APP IS IN THE BACKGROUND, WAITING FOR THE RULE TO FIRE");

        boolean fired = Helper.waitForShell("dumpsys notification --noredact", "قاعدة اشتغلت", 180);
        String dump = Helper.notifications();
        System.out.println("RULE FIRED IN THE BACKGROUND: " + fired);
        if (!fired) {
            int idx = dump.indexOf("com.manhazem.automator");
            System.out.println("NOTIFICATION DUMP (app part): "
                    + (idx < 0 ? "the app posted nothing" : dump.substring(idx, Math.min(dump.length(), idx + 400))));
        }
        assertTrue("the time rule fired while the app was in the background", fired);

        Rule after = new RuleStore(Helper.app()).load().get(0);
        System.out.println("RULE AFTER FIRING: firedDay=" + after.firedDay + " lastError=" + after.lastError);
        assertTrue("the rule recorded that it ran", after.lastFiredAt > 0);

        // the app's own log, which is all he has when the phone keeps no notification history
        String log = FireLog.text(Helper.app());
        System.out.println("THE APP'S OWN FIRE LOG:\n" + log);
        assertTrue("the fire log has a line", log.contains("البطارية"));
        assertTrue("it says which rule fired", log.contains(Rule.describeTrigger(after)));
        assertTrue("it says how many of its actions ran", log.contains("اشتغل 1 من 1"));
    }
}
