package com.manhazem.automator;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.hamcrest.Matchers;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The real app, on the emulator: it starts, and the three things he asked for are on the screen. */
@RunWith(AndroidJUnit4.class)
public class A1MainScreenTest {

    @Test
    public void launchesAndShowsTheAddButtonAndThePermissionButtons() {
        System.out.println("EMULATOR SIMS: " + Helper.describeSims());
        System.out.println("EMULATOR SDK: " + android.os.Build.VERSION.SDK_INT);
        System.out.println("EMULATOR MODEL: " + android.os.Build.MODEL);

        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            onView(withText("إضافة قاعدة")).check(matches(isDisplayed()));

            onView(withText(Matchers.startsWith("الاتصال بأرقام"))).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(Matchers.startsWith("إرسال رسائل"))).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(Matchers.startsWith("معرفة المكالمات الفايتة"))).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(Matchers.startsWith("اختيار الشريحة"))).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withText(Matchers.startsWith("خلي النظام ما يقفلش التطبيق"))).perform(scrollTo()).check(matches(isDisplayed()));
            // the percentage he asked to see at the top of the screen
            onView(withText(Matchers.startsWith("البطارية"))).check(matches(isDisplayed()));
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                onView(withText(Matchers.startsWith("الإشعارات"))).perform(scrollTo()).check(matches(isDisplayed()));
            }

            // nothing in the app writes a rule by itself
            assertTrue("a fresh install must have zero rules", new RuleStore(Helper.app()).load().isEmpty());
        }
    }
}
