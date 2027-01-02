package com.css.common.log.dto;

import jakarta.validation.constraints.Size;

/**
 * 课后记录三项内容（内容/作业/反馈均选填），用于 OperationLogger 写入 extra。
 */
public record LessonNoteCommand(
        @Size(max = 500, message = "课后内容不能超过 500 个字符") String content,
        @Size(max = 200, message = "作业不能超过 200 个字符") String homework,
        @Size(max = 300, message = "反馈不能超过 300 个字符") String feedback) {

    /** 三项均为 null 或空白串时为 true。 */
    public boolean isBlank() {
        return isBlankText(content) && isBlankText(homework) && isBlankText(feedback);
    }

    private static boolean isBlankText(String text) {
        return text == null || text.isBlank();
    }
}
