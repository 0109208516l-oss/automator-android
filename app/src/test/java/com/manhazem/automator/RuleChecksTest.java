package com.manhazem.automator;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Gradle entry point for the plain-JVM checks. The checks themselves live in RuleEngineTest and
 * ClipTest, which also run from a shell; this adapter makes `./gradlew test` run them and fail the
 * build when any check fails.
 */
public class RuleChecksTest {

    @Test
    public void ruleDecisions() {
        assertEquals("rule decision checks failed", 0, RuleEngineTest.run());
    }

    @Test
    public void clipDecisions() {
        assertEquals("clip checks failed", 0, ClipTest.run());
    }

    @Test
    public void mergedSoundAction() {
        assertEquals("merged sound checks failed", 0, MergeTest.run());
    }

    @Test
    public void batteryBoundaries() {
        assertEquals("battery boundary checks failed", 0, BoundaryTest.run());
    }
}
