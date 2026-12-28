package com.css.workbench;

import com.css.auth.entity.Teacher;
import com.css.common.log.entity.OperationLog;
import com.css.common.log.OperationLogMapper;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 月度上课情况：snapshot/汇总口径、结构化原因快照与顺延清单。 */
class WorkbenchAttendanceApiTest extends WorkbenchTestSupport {

    @Autowired
    OperationLogMapper operationLogMapper;

    @Test
    void attendanceAggregatesLiveLessonsReasonsAndDeferrals() throws Exception {
        Teacher teacher = createTeacher("考勤老师");
        long chinese = subject("语文").getId();
        Student studentA = createStudent("考勤甲");
        Student studentB = createStudent("考勤乙");
        var courseA = createCourse(teacher.getId(), studentA.getId(), chinese);
        var courseB = createCourse(teacher.getId(), studentB.getId(), chinese);
        YearMonth month = DateTimeUtil.currentMonth();
        String monthText = MonthUtil.format(month);

        Lesson completed = createLesson(teacher.getId(), courseA.getId(), "COMPLETED",
                month.atDay(2), false, LocalTime.of(9, 0), monthText);
        completed.setActualMinutes(120);
        completed.setShortMinutes(0);
        lessonMapper.updateById(completed);

        Lesson partialMakeup = createLesson(teacher.getId(), courseB.getId(), "PARTIAL",
                month.atDay(3), false, LocalTime.of(9, 0), monthText);
        partialMakeup.setOriginType("MAKEUP");
        partialMakeup.setActualMinutes(60);
        partialMakeup.setShortMinutes(60);
        lessonMapper.updateById(partialMakeup);

        Lesson leave = createLesson(teacher.getId(), courseA.getId(), "LEAVE",
                month.atDay(4), false, LocalTime.of(9, 0), monthText);
        log(teacher.getId(), studentA.getId(), leave.getId(), "LESSON_LEAVE",
                "ILLNESS", "感冒发烧", null, "家长电话请假");

        Lesson paused = createLesson(teacher.getId(), courseB.getId(), "PENDING",
                month.atDay(5), true, LocalTime.of(10, 0), monthText);
        OperationLog pauseMain = log(teacher.getId(), studentB.getId(), studentB.getId(), "STUDENT_PAUSE",
                "FAMILY", "家中有事", null, "家长申请暂停");
        log(teacher.getId(), studentB.getId(), paused.getId(), "LESSON_PAUSE_PENDING",
                "FAMILY", "家中有事", pauseMain.getId(), "学生暂停，标记暂停待排");

        createLesson(teacher.getId(), courseA.getId(), "PENDING",
                month.atDay(6), false, LocalTime.of(11, 0), monthText);
        createLesson(teacher.getId(), courseA.getId(), "RESCHEDULED",
                month.atDay(7), false, LocalTime.of(9, 0), monthText);
        createLesson(teacher.getId(), courseA.getId(), "CANCELLED",
                month.atDay(2), false, LocalTime.of(9, 0), monthText);

        Lesson deferPending = createLesson(teacher.getId(), courseA.getId(), "DEFERRED_PENDING",
                null, false, LocalTime.of(9, 0), monthText);
        deferPending.setOriginType("DEFER");
        deferPending.setOriginLessonId(leave.getId());
        deferPending.setDeferredFromDate(leave.getLessonDate());
        lessonMapper.updateById(deferPending);

        Lesson deferScheduled = createLesson(teacher.getId(), courseB.getId(), "DEFERRED_SCHEDULED",
                null, false, LocalTime.of(10, 0), monthText);
        deferScheduled.setOriginType("DEFER");
        deferScheduled.setOriginLessonId(paused.getId());
        deferScheduled.setDeferredFromDate(paused.getLessonDate());
        lessonMapper.updateById(deferScheduled);

        Lesson makeupDone = createLesson(teacher.getId(), courseB.getId(), "COMPLETED",
                month.atDay(10), false, LocalTime.of(10, 0), monthText);
        makeupDone.setOriginType("MAKEUP");
        makeupDone.setOriginLessonId(deferScheduled.getId());
        makeupDone.setActualMinutes(90);
        makeupDone.setShortMinutes(30);
        lessonMapper.updateById(makeupDone);
        YearMonth previousMonth = month.minusMonths(1);
        createLesson(teacher.getId(), courseA.getId(), "DEFERRED_PENDING",
                null, false, LocalTime.of(9, 0), MonthUtil.format(previousMonth));

        JsonNode data = dataOf(getResult(teacher.getId(), "/api/workbench/attendance", "month", monthText));
        assertEquals(monthText, data.path("month").asText());
        assertEquals(DateTimeUtil.today().toString(), data.path("today").asText());

        JsonNode slots = data.path("slots");
        assertEquals(3, slots.size(), "同一 name/start/end 快照去重，并按开始时间排序");
        assertEquals("09:00", slots.get(0).path("slotStart").asText());
        assertEquals("10:00", slots.get(1).path("slotStart").asText());
        assertEquals("11:00", slots.get(2).path("slotStart").asText());

        JsonNode lessons = data.path("lessons");
        assertEquals(8, lessons.size(), "包含死记录，供前端判断留痕是否被活课次覆盖");
        JsonNode leaveItem = item(lessons, leave.getId());
        assertEquals("STRUCTURED", leaveItem.path("reason").path("state").asText());
        assertEquals("生病", leaveItem.path("reason").path("typeLabel").asText());
        assertEquals("感冒发烧", leaveItem.path("reason").path("detail").asText());
        assertTrue(leaveItem.path("reason").path("attachments").isArray());
        assertEquals(0, leaveItem.path("reason").path("attachments").size());
        assertEquals("考勤老师", leaveItem.path("actorName").asText());
        assertEquals("请假", leaveItem.path("actionLabel").asText());

        JsonNode pausedItem = item(lessons, paused.getId());
        assertEquals("暂停待排", pausedItem.path("lesson").path("statusLabel").asText());
        assertEquals("FAMILY", pausedItem.path("reason").path("type").asText());
        assertEquals("家中有事", pausedItem.path("reason").path("detail").asText());

        JsonNode summary = data.path("summary");
        assertEquals(2, summary.path("completedCount").asInt(), "常规完成 + 已上补课");
        assertEquals(1, summary.path("partialCount").asInt());
        assertEquals(1, summary.path("leaveCount").asInt());
        assertEquals(1, summary.path("pausedPendingCount").asInt());
        assertEquals(1, summary.path("waitingCount").asInt());
        assertEquals(3, summary.path("attendedCount").asInt());
        assertEquals(2, summary.path("notAttendedCount").asInt());
        assertEquals(270, summary.path("actualMinutes").asInt());
        assertEquals(90, summary.path("shortMinutes").asInt());
        assertEquals(2, summary.path("makeupAttendedCount").asInt());

        JsonNode deferrals = data.path("deferrals");
        assertEquals(2, deferrals.path("items").size());
        assertEquals(1, deferrals.path("currentPendingCount").asInt());
        assertEquals(1, deferrals.path("currentScheduledCount").asInt());
        assertEquals(1, deferrals.path("historyPendingCount").asInt());
        assertEquals(MonthUtil.format(previousMonth),
                deferrals.path("historyPendingMonths").get(0).path("month").asText());
        assertEquals(1, deferrals.path("historyPendingMonths").get(0).path("count").asInt());
        JsonNode pendingItem = item(deferrals.path("items"), deferPending.getId());
        assertEquals(leave.getLessonDate().toString(), pendingItem.path("originalDate").asText());
        assertEquals("ILLNESS", pendingItem.path("reason").path("type").asText());
        assertTrue(pendingItem.path("makeup").isNull());
        JsonNode scheduledItem = item(deferrals.path("items"), deferScheduled.getId());
        assertEquals(paused.getLessonDate().toString(), scheduledItem.path("originalDate").asText());
        assertEquals(makeupDone.getId(), scheduledItem.path("makeup").path("lessonId").asLong());
        assertEquals("COMPLETED", scheduledItem.path("makeup").path("status").asText());
        assertEquals("FAMILY", scheduledItem.path("reason").path("type").asText());

        // 单学生筛选保留服务端汇总口径；其他学生的记录不出现。
        JsonNode onlyA = dataOf(getResult(teacher.getId(), "/api/workbench/attendance",
                "month", monthText, "studentId", String.valueOf(studentA.getId())));
        assertEquals(1, onlyA.path("summary").path("completedCount").asInt());
        assertFalse(containsLesson(onlyA.path("lessons"), partialMakeup.getId()));
        assertEquals(1, onlyA.path("deferrals").path("items").size());
        assertEquals(1, onlyA.path("deferrals").path("historyPendingCount").asInt());

        // 越权学生 ID 不返回该生数据。
        Teacher other = createTeacher("其他老师");
        Student outside = createStudent("外部学生");
        createCourse(other.getId(), outside.getId(), chinese);
        JsonNode denied = jsonOf(getResult(teacher.getId(), "/api/workbench/attendance",
                "month", monthText, "studentId", String.valueOf(outside.getId())));
        assertEquals(40401, denied.path("code").asInt());
        assertTrue(denied.path("data").isNull());
    }

    private OperationLog log(Long teacherId, Long studentId, Long objectId, String action,
                             String reasonType, String detail, Long sourceId, String remark) {
        OperationLog log = new OperationLog();
        log.setTeacherId(teacherId);
        log.setStudentId(studentId);
        log.setObjectType("LESSON".equals(action) || action.startsWith("LESSON_") ? "LESSON" : "STUDENT");
        log.setObjectId(objectId);
        log.setAction(action);
        log.setFromStatus(null);
        log.setToStatus(null);
        log.setRemark(remark);
        log.setReasonType(reasonType);
        log.setReasonDetail(detail);
        log.setReasonSourceLogId(sourceId);
        log.setExtra(null);
        log.setActorId(teacherId);
        log.setSourceClient("web-workbench");
        log.setTraceId(null);
        log.setCreatedAt(LocalDateTime.now());
        operationLogMapper.insert(log);
        assertTrue(log.getId() != null && log.getId() > 0);
        return log;
    }

    private static JsonNode item(JsonNode items, long id) {
        for (JsonNode item : items) {
            if (item.path("lesson").path("id").asLong() == id) return item;
        }
        throw new AssertionError("未找到课次 " + id + ": " + items);
    }

    private static boolean containsLesson(JsonNode items, long id) {
        for (JsonNode item : items) {
            if (item.path("lesson").path("id").asLong() == id) return true;
        }
        return false;
    }
}
