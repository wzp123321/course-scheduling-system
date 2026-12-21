package com.css.lesson.dto;

import com.css.common.log.dto.LessonNoteCommand;
import jakarta.validation.constraints.Size;

/**
 * 课后记录请求体（api-contract.md §7.3 / §7.5）：内容、作业、反馈均选填，章节写在内容文字中。
 */
public record LessonNoteRequest(
        @Size(max = 500, message = "本节课内容不能超过 500 个字符") String content,
        @Size(max = 200, message = "作业不能超过 200 个字符") String homework,
        @Size(max = 300, message = "简要反馈不能超过 300 个字符") String feedback) {

    /** 转为状态服务使用的命令对象（三项均为 null/空白时 isBlank() 为 true）。 */
    public LessonNoteCommand toCommand() {
        return new LessonNoteCommand(content, homework, feedback);
    }
}
