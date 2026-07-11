package com.cadence.api.common;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.cadence.api.common.RepeatCalculator.RepeatRule;

class RepeatRuleSafetyTest {

    private final RepeatCalculator calculator = new RepeatCalculator();

    @Test
    void rejectsUnknownModeAtConstruction() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new RepeatRule("unknown", "daily", 1, null, null, null));
    }

    @Test
    void rejectsUnknownFrequencyAtConstruction() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new RepeatRule("by_schedule", "unknown", 1, null, null, null));
    }

    @Test
    void rejectsInvalidWeekdaysAtConstruction() {
        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new RepeatRule("by_schedule", "weekly", 1, List.of(-1), null, null)),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new RepeatRule("by_schedule", "weekly", 1, List.of(7), null, null)));
    }

    @Test
    void rejectsInvalidMonthDaysAtConstruction() {
        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new RepeatRule("by_schedule", "monthly", 1, null, 0, null)),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new RepeatRule("by_schedule", "monthly", 1, null, 32, null)));
    }

    @Test
    void keepsDirectZeroIntervalClamp() {
        RepeatRule rule = new RepeatRule("after_completion", "daily", 0, null, null, null);

        assertEquals("2026-06-24", calculator.computeNextDueDate("2026-06-23", rule));
    }

    @Test
    void rejectsOverflowingYearlyInterval() {
        RepeatRule rule = new RepeatRule(
                "by_schedule",
                "yearly",
                Integer.MAX_VALUE,
                null,
                null,
                null);

        assertThrows(
                ArithmeticException.class,
                () -> calculator.computeNextDueDate("2026-06-23", rule));
    }
}
