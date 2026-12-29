package com.css.lesson;

import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批量办理：多节课统一完成/请假，任一失败整批回滚。
 */
class LessonBatchApiTest extends LessonTestSupport {

    private Teacher teacher;
    private Subject chinese;
    private Slot slot;
    private Student student;
    private Course course;

    @BeforeEach
    void setUp() {
        teacher = createTeacher("批量办理老师");
        chinese = chineseSubject();
        slot = createSlot(teacher.getId(), "批量时段");
        student = createStudent("批量学生");
        course = createCourse(teacher.getId(), student.getId(), chinese.getId());
    }

    private Lesson pending() {
        return newLesson(teacher.getId(), student.getId(), course.getId(), DateTimeUtil.today(), slot, "PENDING");
    }

    @Test
    void batchCompletesAllLessonsAndWritesLogs() throws Exception {
        Lesson a = pending();
        Lesson b = pending();

        JsonNode data = dataOf(postReq(teacher.getId(), SOURCE_WORKBENCH, "/api/lessons/batch",
                "{\"lessonIds\":[" + a.getId() + "," + b.getId() + "],\"action\":\"COMPLETED\",\"remark\":\"统一完成\"}"));

        assertEquals(2, data.path("successCount").asInt());
        assertEquals("COMPLETED", reload(a.getId()).getStatus());
        assertEquals("COMPLETED", reload(b.getId()).getStatus());
        assertEquals(1, logsOfAction(a.getId(), "LESSON_COMPLETE").size());
        assertEquals(1, logsOfAction(b.getId(), "LESSON_COMPLETE").size());
    }

    @Test
    void batchLeaveCreatesDeferredForEachLesson() throws Exception {
        Lesson a = pending();
        Lesson b = pending();

        JsonNode data = dataOf(postReq(teacher.getId(), SOURCE_WORKBENCH, "/api/lessons/batch",
                "{\"lessonIds\":[" + a.getId() + "," + b.getId() + "],\"action\":\"LEAVE\","
                        + "\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"统一病假\",\"remark\":\"批量请假\"}"));

        assertEquals(2, data.path("successCount").asInt());
        assertEquals("LEAVE", reload(a.getId()).getStatus());
        assertEquals("LEAVE", reload(b.getId()).getStatus());
        assertEquals(1, logsOfAction(a.getId(), "LESSON_LEAVE").size());
        assertEquals(1, logsOfAction(b.getId(), "LESSON_LEAVE").size());
        assertTrue(logsOfAction(a.getId(), "LESSON_DEFER_PENDING").isEmpty());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void anyFailureRollsBackWholeBatch() throws Exception {
        Lesson valid = pending();
        Lesson invalid = newLesson(teacher.getId(), student.getId(), course.getId(), DateTimeUtil.today(), slot,
                "COMPLETED");

        assertCode(42201, postReq(teacher.getId(), SOURCE_WORKBENCH, "/api/lessons/batch",
                "{\"lessonIds\":[" + valid.getId() + "," + invalid.getId() + "],\"action\":\"COMPLETED\"}"));

        assertEquals("PENDING", reload(valid.getId()).getStatus());
        assertEquals("COMPLETED", reload(invalid.getId()).getStatus());
        assertTrue(logsOfAction(valid.getId(), "LESSON_COMPLETE").isEmpty());
    }

    @Test
    void rejectsUnsupportedActionAndEmptySelection() throws Exception {
        Lesson lesson = pending();
        assertCode(40001, postReq(teacher.getId(), SOURCE_WORKBENCH, "/api/lessons/batch",
                "{\"lessonIds\":[" + lesson.getId() + "],\"action\":\"PARTIAL\"}"));
        assertCode(40001, postReq(teacher.getId(), SOURCE_WORKBENCH, "/api/lessons/batch",
                "{\"lessonIds\":[],\"action\":\"COMPLETED\"}"));
        assertEquals("PENDING", reload(lesson.getId()).getStatus());
    }
}
