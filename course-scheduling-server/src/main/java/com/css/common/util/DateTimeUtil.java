package com.css.common.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * 东八区（Asia/Shanghai）时间工具：today()/now() 直接取东八区，不依赖 JVM 默认时区。
 */
public final class DateTimeUtil {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final String ZONE_ID = "Asia/Shanghai";

    private DateTimeUtil() {
    }

    /** 东八区今天。 */
    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** 东八区当前时间；截断到秒，与 DATETIME(0) 落库精度及 JSON 秒级格式一致（避免亚秒进位导致回读与内存值不一致）。 */
    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE).withNano(0);
    }

    /** 东八区当前月份。 */
    public static YearMonth currentMonth() {
        return YearMonth.now(ZONE);
    }

    /** 转入所在月份。 */
    public static YearMonth toMonth(LocalDate date) {
        return date == null ? null : YearMonth.from(date);
    }

    /** 月末日期。 */
    public static LocalDate monthEnd(YearMonth month) {
        return month.atEndOfMonth();
    }
}
