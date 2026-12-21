package com.css.common.util;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * 月份（YYYY-MM）解析与格式化；非法一律抛 40002。
 */
public final class MonthUtil {

    private static final Pattern MONTH_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM");

    private MonthUtil() {
    }

    /**
     * 解析 "YYYY-MM" 为 YearMonth；null、空串、格式或月份非法均抛 BizException(40002)。
     */
    public static YearMonth parseMonth(String text) {
        if (text == null || !MONTH_PATTERN.matcher(text).matches()) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, "月份格式非法，须为 YYYY-MM");
        }
        try {
            return YearMonth.parse(text, MONTH_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, "月份格式非法，须为 YYYY-MM");
        }
    }

    /** parseMonth 的简写别名。 */
    public static YearMonth parse(String text) {
        return parseMonth(text);
    }

    /** 格式化为 "YYYY-MM"；null 返回 null。 */
    public static String format(YearMonth month) {
        return month == null ? null : month.format(MONTH_FORMATTER);
    }

    /** 是否为合法的 "YYYY-MM"。 */
    public static boolean isValid(String text) {
        return text != null && MONTH_PATTERN.matcher(text).matches();
    }
}
