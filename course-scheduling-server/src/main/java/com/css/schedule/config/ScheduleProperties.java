package com.css.schedule.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * 排课可编辑范围配置（app.schedule.*）。
 *
 * <p>默认保持“当月今天及之后 + 下月整月可排课”的既有规则；
 * 可按部署需要向前/向后放宽可编辑月份，或允许修改当月已过日期。</p>
 */
@Data
@Component
@Validated
@ConfigurationProperties(prefix = "app.schedule")
public class ScheduleProperties {

    /** 允许编辑的过去月份数（相对当前月，0 表示不允许上月及更早）。 */
    @Min(value = 0, message = "app.schedule.editable-months-before 不能小于 0")
    @Max(value = 24, message = "app.schedule.editable-months-before 不能超过 24")
    private int editableMonthsBefore = 0;

    /** 允许编辑的未来月份数（相对当前月，默认 1 表示仅下月；0 表示仅当月）。 */
    @Min(value = 0, message = "app.schedule.editable-months-ahead 不能小于 0")
    @Max(value = 24, message = "app.schedule.editable-months-ahead 不能超过 24")
    private int editableMonthsAhead = 1;

    /** 是否允许编辑当月今天之前的日期；默认 false，历史补排仍走课次纠错。 */
    private boolean allowPastDatesInCurrentMonth = false;
}
