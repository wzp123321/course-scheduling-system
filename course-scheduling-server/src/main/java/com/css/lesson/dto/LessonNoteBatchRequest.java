package com.css.lesson.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * POST /api/lessons/notes/batch 请求体（api-contract.md §7.2.1）：
 * 按月批量取多节课的课后记录（月度上课情况展开用），一次最多 100 个课次。
 */
public record LessonNoteBatchRequest(
        @NotEmpty(message = "lessonIds 不能为空")
        @Size(max = 100, message = "lessonIds 最多 100 个")
        List<@NotNull(message = "lessonId 不能为空") Long> lessonIds) {
}
