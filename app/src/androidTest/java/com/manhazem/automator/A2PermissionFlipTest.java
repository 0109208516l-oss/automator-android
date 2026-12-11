package com.manhazem.automator;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertTrue;

import android.Manifest;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.hamcrest.Matchers;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Granting a permission from the test makes the app's own button show it is allowed. */
@RunWith(AndroidJUnit4.class)
public class A2PermissionFlipTest {

    @Before
    public void cleanRules() {
        Helper.clearRules();
    }

    @Test
    public void theCallButtonFlipsToAllowedAfterThePermissionIsGranted() {
        boolean before = Helper.granted(Manifest.permission.CALL_PHONE);
        System.out.println("CALL_PHONE granted before the test: " + before);

        if (!before) {
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                onView(withText("الاتصال بأرقام")).perform(scrollTo()).check(matches(isDisplayed()));
            }
        }

        Helper.grant(Manifest.permission.CALL_PHONE);
        assertTrue("the permission really is granted now", Helper.granted(Manifest.permission.CALL_PHONE));

        // a fresh activity reads the permission state again and marks the button
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            onView(withText(Matchers.startsWith("الاتصال بأرقام"))).perform(scrollTo())
                    .check(matches(withText(Matchers.endsWith("✓"))));
        }
    }
}
