package com.css.schedule;

import com.css.schedule.config.ScheduleProperties;
import com.css.schedule.service.ScheduleEditablePolicy;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 排课范围配置：默认保持当月今天起与下月，可配置向前/向后月份及当月已过日期。
 */
class ScheduleEditablePolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 2, 15);

    private ScheduleEditablePolicy policy(int before, int ahead, boolean allowPast) {
        ScheduleProperties properties = new ScheduleProperties();
        properties.setEditableMonthsBefore(before);
        properties.setEditableMonthsAhead(ahead);
        properties.setAllowPastDatesInCurrentMonth(allowPast);
        return new ScheduleEditablePolicy(properties);
    }

    @Test
    void defaultPolicyKeepsCurrentMonthTodayOnwardsAndNextMonth() {
        ScheduleEditablePolicy policy = policy(0, 1, false);

        ScheduleEditablePolicy.EditableRange current = policy.monthRange(YearMonth.of(2027, 2), TODAY);
        assertEquals(LocalDate.of(2027, 2, 15), current.from());
        assertEquals(LocalDate.of(2027, 2, 28), current.to());
        assertEquals(LocalDate.of(2027, 3, 1), policy.monthRange(YearMonth.of(2027, 3), TODAY).from());
        assertNull(policy.monthRange(YearMonth.of(2027, 1), TODAY));
        assertNull(policy.monthRange(YearMonth.of(2027, 4), TODAY));

        assertFalse(policy.isDateEditable(YearMonth.of(2027, 2), LocalDate.of(2027, 2, 14), TODAY));
        assertTrue(policy.isDateEditable(YearMonth.of(2027, 2), TODAY, TODAY));
        assertFalse(policy.isDateEditable(YearMonth.of(2027, 2), LocalDate.of(2027, 3, 1), TODAY));
    }

    @Test
    void configuredAheadAllowsMoreFutureMonths() {
        ScheduleEditablePolicy policy = policy(0, 2, false);

        assertTrue(policy.isMonthEditable(YearMonth.of(2027, 4), TODAY));
        assertTrue(policy.isDateEditable(YearMonth.of(2027, 4), LocalDate.of(2027, 4, 30), TODAY));
        assertNull(policy.monthRange(YearMonth.of(2027, 5), TODAY));
    }

    @Test
    void configuredBeforeAndPastDatesAllowHistoricalScheduling() {
        ScheduleEditablePolicy policy = policy(1, 0, true);

        assertTrue(policy.isMonthEditable(YearMonth.of(2027, 1), TODAY));
        assertFalse(policy.isMonthEditable(YearMonth.of(2027, 3), TODAY));
        ScheduleEditablePolicy.EditableRange current = policy.monthRange(YearMonth.of(2027, 2), TODAY);
        assertEquals(LocalDate.of(2027, 2, 1), current.from());
        assertEquals(LocalDate.of(2027, 2, 28), current.to());
    }

    @Test
    void previousMonthAllowedButCurrentMonthPastStillReadOnlyWhenConfigured() {
        ScheduleEditablePolicy policy = policy(1, 1, false);

        assertTrue(policy.isDateEditable(YearMonth.of(2027, 1), LocalDate.of(2027, 1, 31), TODAY));
        assertFalse(policy.isDateEditable(YearMonth.of(2027, 2), LocalDate.of(2027, 2, 14), TODAY));
    }
}
