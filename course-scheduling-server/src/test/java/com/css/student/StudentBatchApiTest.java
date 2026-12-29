package com.css.student;

import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 学生批量操作：批量年级调整与批量暂停/恢复/结课，校验状态限制与整批回滚。
 */
@Transactional
class StudentBatchApiTest extends StudentStateTestSupport {

    @Test
    void batchGradeUpdatesActiveAndPausedAndRejectsInvalidStatus() throws Exception {
        Student active = createStudentWithCourse(TEACHER_A, "批量升年级在读", "ACTIVE", chineseId(), 20000);
        Student paused = createStudentWithCourse(TEACHER_A, "批量升年级暂停", "PAUSED", chineseId(), 20000);
        Student closed = createStudentWithCourse(TEACHER_A, "批量升年级结课", "CLOSED", chineseId(), 20000);

        JsonNode data = dataOf(postJson(TEACHER_A, "/api/students/batch/grade",
                Map.of("studentIds", List.of(active.getId(), paused.getId(), active.getId()),
                        "targetGradeCode", "SENIOR_2"), SOURCE));
        assertEquals(2, data.path("count").asInt());
        assertEquals("SENIOR_2", studentMapper.selectById(active.getId()).getGradeCode());
        assertEquals("SENIOR_2", studentMapper.selectById(paused.getId()).getGradeCode());

        assertCode(42206, postJson(TEACHER_A, "/api/students/batch/grade",
                Map.of("studentIds", List.of(active.getId(), closed.getId()),
                        "targetGradeCode", "SENIOR_3"), SOURCE));
        assertEquals("SENIOR_2", studentMapper.selectById(active.getId()).getGradeCode());
    }

    @Test
    void batchGradeRejectsUnknownGradeCrossTeacherAndTooManyStudents() throws Exception {
        Student student = createStudentWithCourse(TEACHER_A, "批量升年级校验", "ACTIVE", chineseId(), 20000);

        assertCode(40001, postJson(TEACHER_A, "/api/students/batch/grade",
                Map.of("studentIds", List.of(student.getId()), "targetGradeCode", "NOT_EXISTS"), SOURCE));
        assertCode(40401, postJson(TEACHER_B, "/api/students/batch/grade",
                Map.of("studentIds", List.of(student.getId()), "targetGradeCode", "SENIOR_2"), SOURCE));

        List<Long> tooMany = java.util.stream.LongStream.rangeClosed(1, 101).boxed().toList();
        assertCode(40001, postJson(TEACHER_A, "/api/students/batch/grade",
                Map.of("studentIds", tooMany, "targetGradeCode", "SENIOR_2"), SOURCE));
    }

    @Test
    void batchStatusPausesResumesClosesAndRollsBackOnFailure() throws Exception {
        Student first = createStudentWithCourse(TEACHER_A, "批量状态一", "ACTIVE", chineseId(), 20000);
        Student second = createStudentWithCourse(TEACHER_A, "批量状态二", "ACTIVE", chineseId(), 20000);

        JsonNode paused = dataOf(postJson(TEACHER_A, "/api/students/batch/status",
                Map.of("studentIds", List.of(first.getId(), second.getId()),
                        "action", "pause", "reasonType", "FAMILY", "reasonDetail", "测试批量暂停"), SOURCE));
        assertEquals(2, paused.path("count").asInt());
        assertEquals("PAUSED", studentMapper.selectById(first.getId()).getStatus());
        assertEquals("PAUSED", studentMapper.selectById(second.getId()).getStatus());

        assertCode(42206, postJson(TEACHER_A, "/api/students/batch/status",
                Map.of("studentIds", List.of(first.getId(), second.getId()),
                        "action", "pause", "reasonType", "FAMILY", "reasonDetail", "重复暂停"), SOURCE));
        assertEquals("PAUSED", studentMapper.selectById(first.getId()).getStatus());

        JsonNode resumed = dataOf(postJson(TEACHER_A, "/api/students/batch/status",
                Map.of("studentIds", List.of(first.getId(), second.getId()), "action", "resume"), SOURCE));
        assertEquals(2, resumed.path("count").asInt());
        assertEquals("ACTIVE", studentMapper.selectById(first.getId()).getStatus());
        assertEquals("ACTIVE", studentMapper.selectById(second.getId()).getStatus());

        JsonNode closed = dataOf(postJson(TEACHER_A, "/api/students/batch/status",
                Map.of("studentIds", List.of(second.getId()), "action", "close"), SOURCE));
        assertEquals(1, closed.path("count").asInt());
        assertEquals("CLOSED", studentMapper.selectById(second.getId()).getStatus());
        assertEquals("ACTIVE", studentMapper.selectById(first.getId()).getStatus());
    }
}
