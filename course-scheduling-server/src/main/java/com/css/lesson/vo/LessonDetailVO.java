package com.css.lesson.vo;

import com.css.common.log.vo.OperationLogVO;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 课次详情（api-contract.md §1.6 LessonDetailVO）= LessonListItemVO 全部字段 + note + operationLogs（倒序）。
 */
public record LessonDetailVO(
        Long id,
        Long studentId,
        String studentName,
        Long subjectId,
        String subjectName,
        Long courseId,
        LocalDate lessonDate,
        Long slotId,
        String slotName,
        LocalTime slotStart,
        LocalTime slotEnd,
        Integer plannedMinutes,
        Integer actualMinutes,
        Integer shortMinutes,
        String status,
        String statusLabel,
        boolean pausedPending,
        String originType,
        String originTypeLabel,
        @JsonProperty("isMakeup") boolean isMakeup,
        Long originLessonId,
        LocalDate originLessonDate,
        LocalDate deferredFromDate,
        Long billId,
        String billMonth,
        String deductionState,
        String deductionStateLabel,
        Integer deductionAmount,
        String remark,
        @JsonProperty("hasNote") boolean hasNote,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LessonNoteVO note,
        List<OperationLogVO> operationLogs) {

    /** 由列表项 + 课后记录 + 操作记录组装详情。 */
    public static LessonDetailVO of(LessonListItemVO item, LessonNoteVO note, List<OperationLogVO> operationLogs) {
        return new LessonDetailVO(
                item.id(), item.studentId(), item.studentName(), item.subjectId(), item.subjectName(), item.courseId(),
                item.lessonDate(), item.slotId(), item.slotName(), item.slotStart(), item.slotEnd(),
                item.plannedMinutes(), item.actualMinutes(), item.shortMinutes(),
                item.status(), item.statusLabel(), item.pausedPending(),
                item.originType(), item.originTypeLabel(), item.isMakeup(),
                item.originLessonId(), item.originLessonDate(), item.deferredFromDate(), item.billId(), item.billMonth(),
                item.deductionState(), item.deductionStateLabel(), item.deductionAmount(),
                item.remark(), item.hasNote(), item.createdAt(), item.updatedAt(),
                note, operationLogs == null ? List.of() : operationLogs);
    }
}
