package com.css.common.util;

/**
 * 金额工具：金额单位一律「分」，折价四舍五入到分（backend-design.md §4.5 / D4）。
 */
public final class MoneyUtil {

    private MoneyUtil() {
    }

    /**
     * 少上折价：deduction_amount = round_half_up(shortMinutes / plannedMinutes × unitPrice)。
     * 使用 long 防中间溢出：floor((2N + D) / (2D)) 等价于 floor(N/D + 0.5)（全正数）。
     *
     * @param shortMinutes   少上时长（分钟），>= 0
     * @param plannedMinutes 计划时长（分钟），> 0
     * @param unitPrice      单价（分/节），>= 0
     * @return 折价金额（分，四舍五入）
     */
    public static int deduction(int shortMinutes, int plannedMinutes, int unitPrice) {
        if (plannedMinutes <= 0) {
            throw new IllegalArgumentException("plannedMinutes must be > 0");
        }
        if (shortMinutes < 0) {
            throw new IllegalArgumentException("shortMinutes must be >= 0");
        }
        if (unitPrice < 0) {
            throw new IllegalArgumentException("unitPrice must be >= 0");
        }
        long n = (long) shortMinutes * unitPrice;
        long d = plannedMinutes;
        long result = (2L * n + d) / (2L * d);
        if (result > Integer.MAX_VALUE) {
            throw new ArithmeticException("deduction amount overflow: " + result);
        }
        return (int) result;
    }
}
