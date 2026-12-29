package com.css.schedule;

import com.css.agent.action.AgentActionPreviewContext;
import com.css.agent.action.ScheduleSaveActionDefinition;
import com.css.agent.action.SlotActionDefinitions;
import com.css.agent.action.payload.ScheduleSavePayload;
import com.css.agent.action.payload.SlotSavePayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 教师维度时段重叠集成测试：模板维护、排课保存、助手预览与顺延补课共用同一约束。
 */
class TeacherOverlapApiTest extends ScheduleTestSupport {

    @Autowired
    private SlotActionDefinitions.SlotCreateDefinition slotCreateDefinition;

    @Autowired
    private ScheduleSaveActionDefinition scheduleSaveActionDefinition;

    private Teacher teacher;
    private Subject chinese;
    private Student studentA;
    private Student studentB;
    private Course courseA;
    private Course courseB;

    @BeforeEach
    void setUp() {
        teacher = createTeacher("重叠测试老师");
        chinese = chineseSubject();
        studentA = createStudent("学生甲");
        studentB = createStudent("学生乙");
        courseA = createCourse(teacher.getId(), studentA.getId(), chinese.getId());
        courseB = createCourse(teacher.getId(), studentB.getId(), chinese.getId());
        createPrice(studentA.getId(), chinese.getId(), 20000);
        createPrice(studentB.getId(), chinese.getId(), 20000);
    }

    private AgentActionPreviewContext previewContext() {
        return AgentActionPreviewContext.builder()
                .teacherId(teacher.getId())
                .area(AgentArea.ADMIN)
                .now(LocalDateTime.now())
                .today(DateTimeUtil.today())
                .build();
    }

    @Test
    void slotTemplateRejectsOverlapAllowsAdjacentAndExcludesSelfOnUpdate() throws Exception {
        Slot first = createSlot(teacher.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);

        assertCode(40001, postReq(teacher.getId(), SOURCE_ADMIN, "/api/slots/create",
                "{\"name\":\"重叠\",\"startTime\":\"10:00\",\"endTime\":\"12:00\"}"));
        BizException preview = assertThrows(BizException.class, () -> slotCreateDefinition.preview(
                previewContext(), new SlotSavePayload(null, "重叠", "10:00", "11:00")));
        assertEquals(40001, preview.getErrorCode().getCode());

        JsonNode adjacent = dataOf(postReq(teacher.getId(), SOURCE_ADMIN, "/api/slots/create",
                "{\"name\":\"中午\",\"startTime\":\"11:00\",\"endTime\":\"12:00\"}"));
        long secondId = adjacent.path("id").asLong();

        assertCode(40001, postReq(teacher.getId(), SOURCE_ADMIN, "/api/slots/" + first.getId(),
                "{\"name\":\"上午\",\"startTime\":\"10:30\",\"endTime\":\"11:30\"}"));
        assertEquals(LocalTime.of(9, 0), slotMapper.selectById(first.getId()).getStartTime());
        assertEquals(LocalTime.of(11, 0), slotMapper.selectById(first.getId()).getEndTime());

        JsonNode edited = dataOf(postReq(teacher.getId(), SOURCE_ADMIN, "/api/slots/" + first.getId(),
                "{\"name\":\"上午早\",\"startTime\":\"09:30\",\"endTime\":\"10:30\"}"));
        assertEquals("上午早", edited.path("name").asText());
        assertEquals("09:30", edited.path("startTime").asText());
        assertEquals(LocalTime.of(11, 0), slotMapper.selectById(secondId).getStartTime());
    }

    @Test
    void saveAndPreviewRejectTeacherOverlapWhileAdjacentSlotIsAllowed() throws Exception {
        YearMonth month = YearMonth.from(DateTimeUtil.today()).plusMonths(1);
        String monthText = MonthUtil.format(month);
        LocalDate day = month.atDay(10);
        Slot morning = createSlot(teacher.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        Slot overlapping = createSlot(teacher.getId(), "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0), 2);
        Slot adjacent = createSlot(teacher.getId(), "中午", LocalTime.of(11, 0), LocalTime.of(12, 0), 3);
        newLesson(teacher.getId(), studentA.getId(), courseA.getId(), day, morning, "PENDING");

        AgentActionPreviewVO preview = scheduleSaveActionDefinition.preview(previewContext(),
                new ScheduleSavePayload(chinese.getId(), monthText, List.of(
                        new ScheduleSavePayload.Change("p1", "ADD", studentB.getId(), day.toString(),
                                overlapping.getId(), null, null, null, null))));
        assertEquals("TEACHER_TIME_OVERLAP", preview.getSchedule().getConflicts().get(0).getReason());
        assertEquals("教师同日已有时间重叠的课次",
                preview.getSchedule().getConflicts().get(0).getReasonLabel());

        JsonNode conflict = dataOf(save(teacher.getId(), chinese.getId(), monthText, List.of(
                addChange("c1", studentB.getId(), day, overlapping.getId()))));
        assertEquals("TEACHER_TIME_OVERLAP", conflict.path("conflicts").get(0).path("reason").asText());
        assertEquals("教师同日已有时间重叠的课次",
                conflict.path("conflicts").get(0).path("reasonLabel").asText());
        assertEquals(1, lessonCountOf(teacher.getId()));

        AgentActionPreviewVO adjacentPreview = scheduleSaveActionDefinition.preview(previewContext(),
                new ScheduleSavePayload(chinese.getId(), monthText, List.of(
                        new ScheduleSavePayload.Change("p2", "ADD", studentB.getId(), day.toString(),
                                adjacent.getId(), null, null, null, null))));
        assertTrue(adjacentPreview.getSchedule().getConflicts().isEmpty());

        JsonNode saved = dataOf(save(teacher.getId(), chinese.getId(), monthText, List.of(
                addChange("c2", studentB.getId(), day, adjacent.getId()))));
        assertTrue(saved.path("conflicts").isEmpty());
        assertEquals(1, saved.path("saved").size());
        assertEquals("ADD", saved.path("saved").get(0).path("type").asText());
    }

    @Test
    void moveRejectsTeacherOverlapAndUpdateExcludesCurrentLesson() throws Exception {
        YearMonth month = YearMonth.from(DateTimeUtil.today()).plusMonths(1);
        String monthText = MonthUtil.format(month);
        LocalDate day1 = month.atDay(10);
        LocalDate day2 = month.atDay(11);
        LocalDate day3 = month.atDay(12);
        Slot morning = createSlot(teacher.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        Slot overlapping = createSlot(teacher.getId(), "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0), 2);
        newLesson(teacher.getId(), studentA.getId(), courseA.getId(), day1, morning, "PENDING");
        Lesson movable = newLesson(teacher.getId(), studentB.getId(), courseB.getId(), day2, morning, "PENDING");

        JsonNode conflict = dataOf(save(teacher.getId(), chinese.getId(), monthText, List.of(
                moveChange("m1", movable.getId(), day1, overlapping.getId()))));
        assertEquals("TEACHER_TIME_OVERLAP", conflict.path("conflicts").get(0).path("reason").asText());
        assertEquals(day2, reload(movable.getId()).getLessonDate());

        Lesson own = newLesson(teacher.getId(), studentB.getId(), courseB.getId(), day3, morning, "PENDING");
        JsonNode saved = dataOf(save(teacher.getId(), chinese.getId(), monthText, List.of(
                updateChange("u1", own.getId(), null, day3, overlapping.getId()))));
        assertTrue(saved.path("conflicts").isEmpty());
        assertEquals(1, saved.path("saved").size());
        assertEquals("UPDATE", saved.path("saved").get(0).path("type").asText());
    }

    @Test
    void deferredMakeupRejectsTeacherOverlapAndKeepsOriginPending() throws Exception {
        YearMonth month = YearMonth.from(DateTimeUtil.today()).plusMonths(1);
        String monthText = MonthUtil.format(month);
        LocalDate day = month.atDay(10);
        Slot morning = createSlot(teacher.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        Slot overlapping = createSlot(teacher.getId(), "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0), 2);
        newLesson(teacher.getId(), studentA.getId(), courseA.getId(), day, morning, "PENDING");
        Lesson origin = newLesson(teacher.getId(), studentB.getId(), courseB.getId(), null, null,
                "DEFERRED_PENDING");

        JsonNode result = dataOf(save(teacher.getId(), chinese.getId(), monthText, List.of(
                deferMakeupChange("d1", origin.getId(), day, overlapping.getId()))));
        assertEquals("TEACHER_TIME_OVERLAP", result.path("conflicts").get(0).path("reason").asText());
        assertEquals(origin.getId(), result.path("conflicts").get(0).path("originLessonId").asLong());
        assertEquals("CONFLICT", result.path("deferredSummary").path("items").get(0).path("outcome").asText());
        assertEquals("TEACHER_TIME_OVERLAP",
                result.path("deferredSummary").path("items").get(0).path("reason").asText());
        assertEquals("DEFERRED_PENDING", reload(origin.getId()).getStatus());
    }
}
