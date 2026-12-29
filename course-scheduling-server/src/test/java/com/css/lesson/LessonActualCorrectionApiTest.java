package com.css.lesson;

import com.css.auth.entity.Teacher;
import com.css.common.log.entity.OperationLog;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实上时长纠错：已完成 ↔ 部分上课与部分上课重算，不影响原请假互改接口和顺延记录。
 */
class LessonActualCorrectionApiTest extends LessonTestSupport {

    private Teacher teacherA;
    private Teacher teacherB;
    private Subject chinese;
    private Slot slot;

    @BeforeEach
    void setUp() {
        teacherA = createTeacher("实上纠错老师");
        teacherB = createTeacher("实上纠错其他老师");
        chinese = chineseSubject();
        slot = createSlot(teacherA.getId(), "晚辅");
    }

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(String name, int unitPrice) {
        Student student = createStudent(name);
        Course course = createCourse(teacherA.getId(), student.getId(), chinese.getId());
        createPrice(student.getId(), chinese.getId(), unitPrice);
        return new Enrolled(student, course);
    }

    private Lesson lesson(Enrolled e, String status) {
        return newLesson(teacherA.getId(), e.student().getId(), e.course().getId(),
                LocalDate.now().minusDays(1), slot, status);
    }

    private String path(Lesson lesson) {
        return "/api/lessons/" + lesson.getId() + "/correct-actual";
    }

    @Test
    void completedToPartialCreatesPendingDeductionAndLogs() throws Exception {
        Enrolled e = enroll("已完成改部分", 10000);
        Lesson lesson = lesson(e, "COMPLETED");
        int planned = lesson.getPlannedMinutes();

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, path(lesson),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":" + (planned - 30)
                        + ",\"remark\":\"复核后改为部分\"}"));
        assertEquals("PARTIAL", action.path("lesson").path("status").asText());
        assertTrue(action.path("deferredLessonId").isNull());
        assertTrue(action.path("cancelledDeferredLessonId").isNull());

        Lesson db = reload(lesson.getId());
        assertEquals("PARTIAL", db.getStatus());
        assertEquals(planned - 30, db.getActualMinutes());
        assertEquals(30, db.getShortMinutes());
        assertEquals("PENDING", db.getDeductionState());
        assertTrue(db.getDeductionAmount() > 0);
        OperationLog log = singleLog(lesson.getId(), "LESSON_CORRECT_TO_PARTIAL");
        assertEquals("COMPLETED", log.getFromStatus());
        assertEquals("PARTIAL", log.getToStatus());
    }

    @Test
    void partialToCompletedClearsActualAndPendingDeduction() throws Exception {
        Enrolled e = enroll("部分改已完成", 10000);
        Lesson lesson = lesson(e, "PARTIAL");
        lesson.setActualMinutes(lesson.getPlannedMinutes() - 30);
        lesson.setShortMinutes(30);
        lesson.setDeductionState("PENDING");
        lesson.setDeductionAmount(3333);
        lessonMapper.updateById(lesson);

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, path(lesson),
                "{\"targetStatus\":\"COMPLETED\",\"remark\":\"实际已上完\"}"));
        assertEquals("COMPLETED", action.path("lesson").path("status").asText());

        Lesson db = reload(lesson.getId());
        assertEquals("COMPLETED", db.getStatus());
        assertEquals(db.getPlannedMinutes(), db.getActualMinutes());
        assertEquals(0, db.getShortMinutes());
        assertNull(db.getDeductionState());
        assertEquals(0, db.getDeductionAmount());
        OperationLog log = singleLog(lesson.getId(), "LESSON_CORRECT_TO_COMPLETED");
        assertEquals("PARTIAL", log.getFromStatus());
        assertEquals("COMPLETED", log.getToStatus());
    }

    @Test
    void partialAdjustmentRecalculatesActualAndDeduction() throws Exception {
        Enrolled e = enroll("调整实上时长", 10000);
        Lesson lesson = lesson(e, "PARTIAL");
        int planned = lesson.getPlannedMinutes();
        lesson.setActualMinutes(planned - 60);
        lesson.setShortMinutes(60);
        lesson.setDeductionState("PENDING");
        lesson.setDeductionAmount(1);
        lessonMapper.updateById(lesson);

        dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, path(lesson),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":" + (planned - 20)
                        + ",\"remark\":\"补记实际时长\"}"));

        Lesson db = reload(lesson.getId());
        assertEquals("PARTIAL", db.getStatus());
        assertEquals(planned - 20, db.getActualMinutes());
        assertEquals(20, db.getShortMinutes());
        assertEquals("PENDING", db.getDeductionState());
        assertTrue(db.getDeductionAmount() > 1);
        OperationLog log = singleLog(lesson.getId(), "LESSON_CORRECT_TO_PARTIAL");
        assertEquals("PARTIAL", log.getFromStatus());
        assertEquals("PARTIAL", log.getToStatus());
    }

    @Test
    void billedOrUnbilledRefundDeductionCannotBeChanged() throws Exception {
        Enrolled e = enroll("折价已入账", 10000);
        Lesson billed = lesson(e, "PARTIAL");
        billed.setActualMinutes(billed.getPlannedMinutes() - 30);
        billed.setShortMinutes(30);
        billed.setDeductionState("BILLED");
        billed.setDeductionAmount(5000);
        lessonMapper.updateById(billed);

        assertCode(42208, postReq(teacherA.getId(), SOURCE_ADMIN, path(billed),
                "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(42208, postReq(teacherA.getId(), SOURCE_ADMIN, path(billed),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertEquals("BILLED", reload(billed.getId()).getDeductionState());

        Lesson unbilled = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(),
                LocalDate.now().minusDays(2), slot, "PARTIAL");
        unbilled.setActualMinutes(unbilled.getPlannedMinutes() - 30);
        unbilled.setShortMinutes(30);
        unbilled.setDeductionState("UNBILLED_REFUND");
        unbilled.setDeductionAmount(5000);
        lessonMapper.updateById(unbilled);
        assertCode(42208, postReq(teacherA.getId(), SOURCE_ADMIN, path(unbilled),
                "{\"targetStatus\":\"COMPLETED\"}"));
        assertEquals("UNBILLED_REFUND", reload(unbilled.getId()).getDeductionState());
    }

    @Test
    void rejectsLeavePendingAndInvalidActualMinutes() throws Exception {
        Enrolled e = enroll("非法实上纠错", 10000);
        Lesson completed = lesson(e, "COMPLETED");
        int planned = completed.getPlannedMinutes();

        assertCode(42207, postReq(teacherA.getId(), SOURCE_ADMIN, path(completed),
                "{\"targetStatus\":\"LEAVE\"}"));
        assertCode(42207, postReq(teacherA.getId(), SOURCE_ADMIN, path(completed),
                "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(40001, postReq(teacherA.getId(), SOURCE_ADMIN, path(completed),
                "{\"targetStatus\":\"PARTIAL\"}"));
        assertCode(40001, postReq(teacherA.getId(), SOURCE_ADMIN, path(completed),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":" + planned + "}"));

        Lesson pending = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(),
                LocalDate.now().minusDays(2), slot, "PENDING");
        assertCode(42207, postReq(teacherA.getId(), SOURCE_ADMIN, path(pending),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));

        Lesson leave = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(),
                LocalDate.now().minusDays(3), slot, "LEAVE");
        assertCode(42207, postReq(teacherA.getId(), SOURCE_ADMIN, path(leave),
                "{\"targetStatus\":\"COMPLETED\"}"));

        assertCode(40401, postReq(teacherB.getId(), SOURCE_ADMIN, path(completed),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertNotNull(reload(completed.getId()));
        assertEquals("COMPLETED", reload(completed.getId()).getStatus());
    }
}
