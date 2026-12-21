package com.css.common.util;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 金额折价与月份解析工具单测（backend-design.md §4.5 / MonthUtil 40002）。
 */
class MoneyUtilTest {

    @Test
    void deductionRoundsHalfUpToCent() {
        // 30/120 × 20000 = 5000 分
        assertEquals(5000, MoneyUtil.deduction(30, 120, 20000));
        // 90/120 × 20000 = 15000 分
        assertEquals(15000, MoneyUtil.deduction(90, 120, 20000));
        // 1/3 × 10000 = 3333.33 → 3333
        assertEquals(3333, MoneyUtil.deduction(1, 3, 10000));
        // 2/3 × 10000 = 6666.67 → 6667
        assertEquals(6667, MoneyUtil.deduction(2, 3, 10000));
        // 恰好 .5 进位：1/8 × 4 = 0.5 → 1
        assertEquals(1, MoneyUtil.deduction(1, 8, 4));
        // 1/2 × 1 = 0.5 → 1
        assertEquals(1, MoneyUtil.deduction(1, 2, 1));
        // 3/8 × 4 = 1.5 → 2
        assertEquals(2, MoneyUtil.deduction(3, 8, 4));
        // 小于 .5 舍去：1/8 × 3 = 0.375 → 0
        assertEquals(0, MoneyUtil.deduction(1, 8, 3));
        // 边界：0 与全额
        assertEquals(0, MoneyUtil.deduction(0, 120, 20000));
        assertEquals(20000, MoneyUtil.deduction(120, 120, 20000));
    }

    @Test
    void deductionHandlesLargeValuesWithoutOverflow() {
        // 119/120 × 2,000,000 = 1,983,333.33 → 1,983,333
        assertEquals(1_983_333, MoneyUtil.deduction(119, 120, 2_000_000));
        // 119/120 × 2,000,000,000 = 1,983,333,333.33 → 1,983,333,333（仍在 int 范围内）
        assertEquals(1_983_333_333, MoneyUtil.deduction(119, 120, 2_000_000_000));
    }

    @Test
    void deductionRejectsIllegalArguments() {
        assertThrows(IllegalArgumentException.class, () -> MoneyUtil.deduction(1, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> MoneyUtil.deduction(-1, 120, 100));
        assertThrows(IllegalArgumentException.class, () -> MoneyUtil.deduction(1, 120, -1));
    }

    @Test
    void monthUtilParsesAndFormats() {
        YearMonth month = MonthUtil.parseMonth("2026-12");
        assertEquals(YearMonth.of(2026, 12), month);
        assertEquals(YearMonth.of(2027, 1), MonthUtil.parse("2027-01"));
        assertEquals("2026-12", MonthUtil.format(month));
        assertNull(MonthUtil.format(null));
        assertTrue(MonthUtil.isValid("2026-01"));
        assertFalse(MonthUtil.isValid("2026-1"));
    }

    @Test
    void monthUtilRejectsIllegalMonthWith40002() {
        for (String illegal : new String[]{null, "", " ", "2026-1", "2026-13", "2026-00", "2026/12", "202612",
                "abcd-ef", " 2026-12", "2026-12 ", "2026-12-01"}) {
            BizException ex = assertThrows(BizException.class, () -> MonthUtil.parseMonth(illegal),
                    "应拒绝非法月份: [" + illegal + "]");
            assertEquals(ErrorCode.DATE_FORMAT_INVALID, ex.getErrorCode());
            assertEquals(40002, ex.getErrorCode().getCode());
        }
    }

    @Test
    void dateTimeUtilUsesShanghaiZone() {
        assertEquals("Asia/Shanghai", DateTimeUtil.ZONE.getId());
        assertEquals("Asia/Shanghai", DateTimeUtil.ZONE_ID);
        LocalDate today = DateTimeUtil.today();
        assertEquals(YearMonth.from(today), DateTimeUtil.currentMonth());
        assertEquals(YearMonth.of(2026, 2).atEndOfMonth(), DateTimeUtil.monthEnd(YearMonth.of(2026, 2)));
        assertEquals(LocalDate.of(2028, 2, 29), DateTimeUtil.monthEnd(YearMonth.of(2028, 2)));
    }
}
