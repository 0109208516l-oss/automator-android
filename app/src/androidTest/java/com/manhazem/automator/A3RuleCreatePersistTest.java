package com.manhazem.automator;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.action.ViewActions.typeText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withTagValue;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.hamcrest.Matchers;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** A rule made through the real form: saved to disk, and still there after the screen is rebuilt. */
@RunWith(AndroidJUnit4.class)
public class A3RuleCreatePersistTest {

    @Before
    public void cleanRules() {
        Helper.clearRules();
    }

    @Test
    public void aBatteryRuleMadeInTheFormSurvives() {
        int sims = Helper.simCount();
        boolean simChoiceShouldShow = RuleEngine.showSimChoice(sims);
        System.out.println("SIMS ON THIS EMULATOR: " + Helper.describeSims());
        System.out.println("SIM CHOICE SHOULD SHOW: " + simChoiceShouldShow);

        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            onView(withText("إضافة قاعدة")).perform(click());

            // the SIM control exists only when there is more than one SIM
            if (simChoiceShouldShow) {
                onView(withText("الشريحة")).perform(scrollTo()).check(matches(isDisplayed()));
                onView(withText(Matchers.startsWith("الشريحة ٢"))).perform(scrollTo()).check(matches(isDisplayed()))
                        .perform(click());
            } else {
                System.out.println("SIM CHOICE NOT SHOWN: this emulator reports " + sims
                        + " SIM, so the app hides the control by design");
            }

            onView(withTagValue(org.hamcrest.Matchers.<Object>equalTo("rule-target")))
                    .perform(scrollTo(), click(), typeText("01001234567"));
            closeSoftKeyboard();
            onView(withText("احفظ")).perform(click());

            onView(withText(Matchers.containsString("01001234567"))).check(matches(isDisplayed()));
        }

        // what actually landed on disk
        List<Rule> stored = new RuleStore(Helper.app()).load();
        assertEquals("exactly one rule is stored", 1, stored.size());
        assertEquals("01001234567", stored.get(0).actions.get(0).target);
        System.out.println("STORED RULE: " + stored.get(0).describe()
                + "  simId=" + stored.get(0).subId + " simName=" + stored.get(0).simName);
        if (simChoiceShouldShow) {
            assertTrue("the rule kept the SIM he picked", stored.get(0).subId >= 0);
            assertEquals("الشريحة ٢", stored.get(0).simName);
        }

        // a brand new screen reads it back from disk
        try (ActivityScenario<MainActivity> sc2 = ActivityScenario.launch(MainActivity.class)) {
            onView(withText(Matchers.containsString("01001234567"))).check(matches(isDisplayed()));
        }
    }
}
