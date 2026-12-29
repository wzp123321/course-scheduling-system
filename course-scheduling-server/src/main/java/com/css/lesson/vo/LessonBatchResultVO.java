package com.css.lesson.vo;

import java.util.List;

/** 批量办理结果：事务内全部成功时返回成功数量与办理课次。 */
public record LessonBatchResultVO(int successCount, List<Long> lessonIds) {
}
