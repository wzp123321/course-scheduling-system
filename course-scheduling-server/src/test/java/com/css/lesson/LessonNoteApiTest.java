package com.css.lesson;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.lesson.entity.LessonNote;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 课后记录集成测试（tasks 5.4 / api-contract.md §7.3、§7.5）：
 * 完成时跳过、完成/部分上课携带记录、后续补录、重复创建 40903、PUT 全量覆盖、状态限制与参数校验、跨教师隔离。
 */
class LessonNoteApiTest extends LessonTestSupport {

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

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(Teacher teacher, String name) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), chinese.getId());
        createPrice(student.getId(), chinese.getId(), 20000);
        return new Enrolled(student, course);
    }

    private Lesson lesson(Enrolled e, LocalDate date, String status) {
        return newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), date, slot, status);
    }

    private long noteCount(long lessonId) {
        return lessonNoteMapper.selectCount(new LambdaQueryWrapper<LessonNote>().eq(LessonNote::getLessonId, lessonId));
    }

    @Test
    void completeWithoutNoteThenBackfillAndRejectDuplicate() throws Exception {
        Enrolled e = enroll(teacherA, "张三");
        Lesson lesson = lesson(e, DateTimeUtil.today(), "PENDING");

        // 完成时跳过课后记录
        JsonNode completed = dataOf(postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/complete", "{\"remark\":\"先完成\"}"));
        assertFalse(completed.path("lesson").path("hasNote").asBoolean());
        assertTrue(completed.path("lesson").path("note").isNull());
        assertEquals(0, noteCount(lesson.getId()));

        // 后续补录
        JsonNode note = dataOf(postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/note",
                "{\"content\":\"第一章 文言文\",\"homework\":\"练习 1\",\"feedback\":\"状态不错\"}"));
        assertEquals(lesson.getId(), note.path("lessonId").asLong());
        assertEquals("第一章 文言文", note.path("content").asText());
        assertEquals("练习 1", note.path("homework").asText());
        assertEquals("状态不错", note.path("feedback").asText());
        assertFalse(note.path("createdAt").isNull());
        assertFalse(note.path("updatedAt").isNull());
        assertEquals(1, noteCount(lesson.getId()));

        JsonNode detail = dataOf(getReq(teacherA.getId(), "/api/lessons/" + lesson.getId()));
        assertTrue(detail.path("hasNote").asBoolean());
        assertEquals("第一章 文言文", detail.path("note").path("content").asText());
        assertEquals("练习 1", detail.path("note").path("homework").asText());
        assertEquals("状态不错", detail.path("note").path("feedback").asText());

        // 重复创建被拒 40903，原记录不变
        assertCode(40903, postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/note", "{\"content\":\"再写一条\"}"));
        assertEquals(1, noteCount(lesson.getId()));
        JsonNode afterDuplicate = dataOf(getReq(teacherA.getId(), "/api/lessons/" + lesson.getId()));
        assertEquals("第一章 文言文", afterDuplicate.path("note").path("content").asText());
    }

    @Test
    void completeOrPartialWithNoteCreatesRecordAndBlankNoteIsSkipped() throws Exception {
        LocalDate today = DateTimeUtil.today();
        Enrolled e = enroll(teacherA, "张三");

        // 完成时携带记录
        Lesson withNote = lesson(e, today, "PENDING");
        JsonNode completed = dataOf(postReq(teacherA.getId(), "/api/lessons/" + withNote.getId() + "/complete",
                "{\"note\":{\"content\":\"完成内容\",\"homework\":\"完成作业\",\"feedback\":\"完成反馈\"}}"));
        assertTrue(completed.path("lesson").path("hasNote").asBoolean());
        assertEquals("完成内容", completed.path("lesson").path("note").path("content").asText());
        assertEquals("完成作业", completed.path("lesson").path("note").path("homework").asText());
        assertEquals("完成反馈", completed.path("lesson").path("note").path("feedback").asText());

        // 部分上课携带记录
        Lesson partialLesson = lesson(e, today, "PENDING");
        JsonNode partial = dataOf(postReq(teacherA.getId(), "/api/lessons/" + partialLesson.getId() + "/partial",
                "{\"actualMinutes\":30,\"note\":{\"content\":\"部分内容\",\"homework\":\"部分作业\",\"feedback\":\"部分反馈\"}}"));
        assertTrue(partial.path("lesson").path("hasNote").asBoolean());
        assertEquals("部分内容", partial.path("lesson").path("note").path("content").asText());
        assertEquals("部分作业", partial.path("lesson").path("note").path("homework").asText());
        assertEquals("部分反馈", partial.path("lesson").path("note").path("feedback").asText());
        assertEquals(1, noteCount(partialLesson.getId()));

        // 三项均为空串/空白/省略 → 不创建课后记录
        Lesson blankPartial = lesson(e, today, "PENDING");
        JsonNode blankResult = dataOf(postReq(teacherA.getId(), "/api/lessons/" + blankPartial.getId() + "/partial",
                "{\"actualMinutes\":30,\"note\":{\"content\":\"\",\"homework\":\"   \",\"feedback\":null}}"));
        assertFalse(blankResult.path("lesson").path("hasNote").asBoolean());
        assertTrue(blankResult.path("lesson").path("note").isNull());
        assertEquals(0, noteCount(blankPartial.getId()));

        Lesson emptyNoteComplete = lesson(e, today, "PENDING");
        JsonNode emptyResult = dataOf(postReq(teacherA.getId(), "/api/lessons/" + emptyNoteComplete.getId() + "/complete",
                "{\"note\":{}}"));
        assertFalse(emptyResult.path("lesson").path("hasNote").asBoolean());
        assertEquals(0, noteCount(emptyNoteComplete.getId()));
    }

    @Test
    void createNoteValidatesStatusBodyLengthAndIsolation() throws Exception {
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));
        Enrolled e = enroll(teacherA, "张三");

        // 仅 COMPLETED / PARTIAL 可补录
        Lesson pending = lesson(e, today, "PENDING");
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + pending.getId() + "/note", "{\"content\":\"x\"}"));
        Lesson leave = lesson(e, today, "LEAVE");
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + leave.getId() + "/note", "{\"content\":\"x\"}"));
        Lesson cancelled = lesson(e, today, "CANCELLED");
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + cancelled.getId() + "/note", "{\"content\":\"x\"}"));
        Lesson deferred = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), null, slot,
                "DEFERRED_PENDING", month);
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + deferred.getId() + "/note", "{\"content\":\"x\"}"));
        Lesson completed = lesson(e, today, "COMPLETED");

        // PENDING 课次即便已有记录也先报状态不允许
        Lesson pendingWithNote = lesson(e, today, "PENDING");
        createNoteRow(pendingWithNote.getId(), "旧", "旧", "旧");
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + pendingWithNote.getId() + "/note", "{\"content\":\"x\"}"));

        // 至少一项非空
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note", "{}"));
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note", "{\"content\":\"   \"}"));
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note", null));

        // 字段长度上限
        String longContent = "内".repeat(501);
        String longHomework = "作".repeat(201);
        String longFeedback = "反".repeat(301);
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note",
                "{\"content\":\"" + longContent + "\"}"));
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note",
                "{\"homework\":\"" + longHomework + "\"}"));
        assertCode(40001, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note",
                "{\"feedback\":\"" + longFeedback + "\"}"));
        assertEquals(0, noteCount(completed.getId()));

        // 仅填一项也可创建
        JsonNode created = dataOf(postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note",
                "{\"homework\":\"只填作业\"}"));
        assertEquals("", created.path("content").asText());
        assertEquals("只填作业", created.path("homework").asText());
        assertEquals("", created.path("feedback").asText());

        // 跨教师 / 不存在 → 40401
        Lesson other = lesson(e, today, "COMPLETED");
        assertCode(40401, postReq(teacherB.getId(), "/api/lessons/" + other.getId() + "/note", "{\"content\":\"x\"}"));
        assertCode(40401, postReq(teacherA.getId(), "/api/lessons/99999999/note", "{\"content\":\"x\"}"));
        assertEquals(0, noteCount(other.getId()));
    }

    @Test
    void updateNoteOverwritesAllThreeFieldsAndValidates() throws Exception {
        LocalDate today = DateTimeUtil.today();
        Enrolled e = enroll(teacherA, "张三");

        // 已有记录：全量覆盖三项（未传按空串）
        Lesson completed = lesson(e, today, "COMPLETED");
        createNoteRow(completed.getId(), "旧内容", "旧作业", "旧反馈");
        JsonNode updated = dataOf(putReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note/update",
                "{\"content\":\"新内容\",\"homework\":\"新作业\"}"));
        assertEquals(completed.getId(), updated.path("lessonId").asLong());
        assertEquals("新内容", updated.path("content").asText());
        assertEquals("新作业", updated.path("homework").asText());
        assertEquals("", updated.path("feedback").asText());

        JsonNode updatedAgain = dataOf(putReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note/update",
                "{\"feedback\":\"只改反馈\"}"));
        assertEquals("", updatedAgain.path("content").asText());
        assertEquals("", updatedAgain.path("homework").asText());
        assertEquals("只改反馈", updatedAgain.path("feedback").asText());
        assertEquals(1, noteCount(completed.getId()));

        // 部分上课课次也可修改
        Lesson partial = lesson(e, today, "PARTIAL");
        createNoteRow(partial.getId(), "a", "b", "c");
        JsonNode partialUpdated = dataOf(putReq(teacherA.getId(), "/api/lessons/" + partial.getId() + "/note/update",
                "{\"content\":\"改后\"}"));
        assertEquals("改后", partialUpdated.path("content").asText());

        // 记录不存在 → 40401
        Lesson noNote = lesson(e, today, "COMPLETED");
        assertCode(40401, putReq(teacherA.getId(), "/api/lessons/" + noNote.getId() + "/note/update", "{\"content\":\"x\"}"));

        // 状态不允许 → 42201（已有记录但课次状态非 COMPLETED/PARTIAL）
        Lesson leaveWithNote = lesson(e, today, "LEAVE");
        createNoteRow(leaveWithNote.getId(), "a", "b", "c");
        assertCode(42201, putReq(teacherA.getId(), "/api/lessons/" + leaveWithNote.getId() + "/note/update", "{\"content\":\"x\"}"));

        // 三项全空 → 40001；超长 → 40001
        assertCode(40001, putReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note/update", "{}"));
        assertCode(40001, putReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note/update", "{\"content\":\"  \"}"));
        assertCode(40001, putReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/note/update",
                "{\"content\":\"" + "内".repeat(501) + "\"}"));

        // 跨教师 / 不存在 → 40401
        assertCode(40401, putReq(teacherB.getId(), "/api/lessons/" + completed.getId() + "/note/update", "{\"content\":\"x\"}"));
        assertCode(40401, putReq(teacherA.getId(), "/api/lessons/99999999/note", "{\"content\":\"x\"}"));
        LessonNote stored = lessonNoteMapper.selectOne(new LambdaQueryWrapper<LessonNote>()
                .eq(LessonNote::getLessonId, completed.getId()));
        assertNotNull(stored);
        assertEquals("只改反馈", stored.getFeedback());
    }
}
