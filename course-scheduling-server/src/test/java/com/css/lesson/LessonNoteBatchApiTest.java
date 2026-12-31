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

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 批量取课后记录接口（api-contract.md §7.2.1 POST /api/lessons/notes/batch）：
 * 仅返回当前教师名下已有记录的课次、按 lessonId 升序、跨教师与不存在课次静默忽略、参数校验。
 */
class LessonNoteBatchApiTest extends LessonTestSupport {

    private Teacher teacherA;
    private Teacher teacherB;
    private Subject chinese;
    private Slot slot;

    @BeforeEach
    void setUp() {
        teacherA = createTeacher("王老师");
        teacherB = createTeacher("李老师");
        chinese = chineseSubject();
        slot = createSlot(teacherA.getId(), "晚辅");
    }

    private Lesson lessonOf(Teacher teacher, String name, LocalDate date, String status) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), chinese.getId());
        return newLesson(teacher.getId(), student.getId(), course.getId(), date, slot, status);
    }

    @Test
    void batchReturnsOwnedNotesSortedAndIgnoresForeignOrMissing() throws Exception {
        LocalDate today = DateTimeUtil.today();
        Lesson first = lessonOf(teacherA, "张三", today.minusDays(2), "COMPLETED");
        Lesson second = lessonOf(teacherA, "李四", today.minusDays(1), "COMPLETED");
        Lesson noNote = lessonOf(teacherA, "王五", today, "COMPLETED");
        Lesson foreign = lessonOf(teacherB, "赵六", today, "COMPLETED");
        createNoteRow(first.getId(), "第一条正文", "作业一", "反馈一");
        createNoteRow(second.getId(), "第二条正文", "作业二", "反馈二");
        createNoteRow(foreign.getId(), "别人的记录", "", "");

        // 入参乱序且混入无记录课次、陌生课次
        String body = "{\"lessonIds\":[" + second.getId() + "," + noNote.getId() + "," + foreign.getId()
                + "," + first.getId() + ",99999999]}";
        JsonNode data = dataOf(postReq(teacherA.getId(), "/api/lessons/notes/batch", body));

        assertEquals(2, data.size(), "只返回本人名下有记录的课次");
        assertEquals(first.getId(), data.get(0).path("lessonId").asLong(), "按 lessonId 升序");
        assertEquals("第一条正文", data.get(0).path("content").asText());
        assertEquals("作业一", data.get(0).path("homework").asText());
        assertEquals("反馈一", data.get(0).path("feedback").asText());
        assertEquals(second.getId(), data.get(1).path("lessonId").asLong());
        assertEquals("第二条正文", data.get(1).path("content").asText());

        // 跨教师：仅含他人课次 → 空数组，不泄漏
        JsonNode empty = dataOf(postReq(teacherA.getId(), "/api/lessons/notes/batch",
                "{\"lessonIds\":[" + foreign.getId() + "]}"));
        assertEquals(0, empty.size());
    }

    @Test
    void batchValidatesLessonIds() throws Exception {
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/notes/batch", "{\"lessonIds\":[]}"));
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/notes/batch", "{}"));
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/notes/batch", "{\"lessonIds\":[null]}"));

        StringBuilder tooMany = new StringBuilder("{\"lessonIds\":[");
        for (int i = 0; i < 101; i++) {
            if (i > 0) {
                tooMany.append(',');
            }
            tooMany.append(i + 1);
        }
        tooMany.append("]}");
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/notes/batch", tooMany.toString()));
    }
}
