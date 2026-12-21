package com.css.common.log.dto;

/**
 * 课后记录三项内容（内容/作业/反馈均选填），用于 OperationLogger 写入 extra。
 */
public record LessonNoteCommand(String content, String homework, String feedback) {

    /** 三项均为 null 或空白串时为 true。 */
    public boolean isBlank() {
        return isBlankText(content) && isBlankText(homework) && isBlankText(feedback);
    }

    private static boolean isBlankText(String text) {
        return text == null || text.isBlank();
    }
}
