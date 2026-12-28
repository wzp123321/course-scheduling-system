package com.css.agent.action;

import com.css.agent.action.payload.LessonCompletePayload;
import com.css.agent.action.payload.LessonCorrectPayload;
import com.css.agent.action.payload.LessonPartialPayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentFieldChangeVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.agent.vo.AgentResultFieldVO;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.lesson.entity.Lesson;
import com.css.lesson.service.LessonService;
import com.css.lesson.service.LessonTransitionRules;
import com.css.lesson.vo.LessonDetailVO;
import com.css.schedule.service.ScheduleService;
import com.css.schedule.vo.ScheduleSaveResultVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 预览/结果文案回归：完成课次不出现伪折价与 null 文案；排课结果列去重后的重算月份。 */
class ActionPreviewMetadataTest {

    private static final long TEACHER = 1L;
    private static final long LESSON_ID = 10L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 23, 10, 0);

    @Test
    void completePreviewHasNoFakeZeroOrNullDeductionImpact() {
        LessonService lessonService = mock(LessonService.class);
        LessonTransitionRules rules = mock(LessonTransitionRules.class);
        Lesson lesson = mock(Lesson.class);
        when(lessonService.assertOwned(TEACHER, LESSON_ID)).thenReturn(lesson);
        when(rules.plannedMinutes(lesson)).thenReturn(120);
        when(lessonService.detail(TEACHER, LESSON_ID)).thenReturn(detail("PENDING", "待上课", null, null, null));

        AgentActionPreviewVO preview = new LessonActionDefinitions.LessonCompleteDefinition(lessonService, rules)
                .preview(ctx(), new LessonCompletePayload(LESSON_ID, null, null));

        assertFalse(hasDeductionImpact(preview), "完成课次不应生成无意义的少上折价影响");
        assertNull(preview.getLesson().getUnitPrice());
        assertNull(preview.getLesson().getDeductionAmount());
        assertEquals(0, preview.getLesson().getShortMinutes());
        assertNoNullText(preview);
    }

    @Test
    void correctToCompletedPreviewHasNoFakeZeroOrNullDeductionImpact() {
        LessonService lessonService = mock(LessonService.class);
        LessonTransitionRules rules = mock(LessonTransitionRules.class);
        Lesson lesson = mock(Lesson.class);
        when(lessonService.assertOwned(TEACHER, LESSON_ID)).thenReturn(lesson);
        when(rules.plannedMinutes(lesson)).thenReturn(120);
        when(lessonService.detail(TEACHER, LESSON_ID)).thenReturn(detail("LEAVE", "请假", null, null, null));

        AgentActionPreviewVO preview = new LessonActionDefinitions.LessonCorrectDefinition(lessonService, rules, null)
                .preview(ctx(), new LessonCorrectPayload(LESSON_ID, "COMPLETED", null, null, null));

        assertFalse(hasDeductionImpact(preview), "改判 COMPLETED 不应生成无意义的少上折价影响");
        assertNull(preview.getLesson().getUnitPrice());
        assertNull(preview.getLesson().getDeductionAmount());
        assertTrue(preview.getChanges().stream().noneMatch(c -> "deductionAmount".equals(c.getField())));
        assertNoNullText(preview);
    }

    @Test
    void partialPreviewStillDisplaysRealRulePriceAndDeduction() {
        LessonService lessonService = mock(LessonService.class);
        LessonTransitionRules rules = mock(LessonTransitionRules.class);
        Lesson lesson = mock(Lesson.class);
        when(lessonService.assertOwned(TEACHER, LESSON_ID)).thenReturn(lesson);
        when(lessonService.detail(TEACHER, LESSON_ID)).thenReturn(detail("PENDING", "待上课", null, null, null));
        when(rules.calculatePartial(lesson, 90))
                .thenReturn(new LessonTransitionRules.PartialLessonCalculation(120, 90, 30, 12000, 3000));

        AgentActionPreviewVO preview = new LessonActionDefinitions.LessonPartialDefinition(lessonService, rules)
                .preview(ctx(), new LessonPartialPayload(LESSON_ID, 90, null, null));

        AgentImpactVO deduction = preview.getImpacts().stream()
                .filter(i -> "DEDUCTION".equals(i.getType())).findFirst().orElseThrow();
        assertTrue(deduction.getDescription().contains("12000"));
        assertTrue(deduction.getDescription().contains("3000"));
        assertFalse(deduction.getDescription().contains("null"));
        assertNoNullText(preview);
    }

    @Test
    void scheduleResultShowsDistinctBillMonthsAndHandlesEmptyList() {
        ScheduleSaveActionDefinition definition = new ScheduleSaveActionDefinition(
                (com.css.schedule.service.SchedulePlanner) null, (ScheduleService) null);
        List<BillGenerateEntryVO> bills = List.of(
                bill("2026-12"), bill("2027-01"), bill("2026-12"));
        ScheduleSaveResultVO result = new ScheduleSaveResultVO(List.of(), List.of(), bills, null);

        AgentActionResultVO out = definition.result(result, null, null);
        assertEquals("2026-12、2027-01", field(out, "账单重算月份"));

        AgentActionResultVO empty = definition.result(
                new ScheduleSaveResultVO(List.of(), List.of(), List.of(), null), null, null);
        assertEquals("无", field(empty, "账单重算月份"));
    }

    private static BillGenerateEntryVO bill(String month) {
        return new BillGenerateEntryVO(1L, 2L, "学生", month, "CREATED", "新建", 10000, "UNPAID");
    }

    private static String field(AgentActionResultVO out, String label) {
        return out.getFields().stream().filter(f -> label.equals(f.getLabel())).findFirst()
                .map(AgentResultFieldVO::getValue).orElse(null);
    }

    private static boolean hasDeductionImpact(AgentActionPreviewVO preview) {
        return preview.getImpacts().stream().anyMatch(i -> "DEDUCTION".equals(i.getType()));
    }

    private static void assertNoNullText(AgentActionPreviewVO preview) {
        List<String> texts = new ArrayList<>();
        texts.add(preview.getTitle());
        texts.add(preview.getSummary());
        texts.add(preview.getTargetLabel());
        for (AgentImpactVO impact : preview.getImpacts()) {
            texts.add(impact.getLabel());
            texts.add(impact.getDescription());
        }
        for (AgentFieldChangeVO change : preview.getChanges()) {
            texts.add(change.getLabel());
            texts.add(change.getBefore());
            texts.add(change.getAfter());
        }
        texts.addAll(preview.getWarnings());
        for (String text : texts) {
            assertFalse(text != null && text.contains("null"), "预览文案不应出现 null: " + text);
        }
    }

    private static AgentActionPreviewContext ctx() {
        return AgentActionPreviewContext.builder().teacherId(TEACHER).area(AgentArea.WORKBENCH)
                .now(NOW).today(NOW.toLocalDate()).build();
    }

    private static LessonDetailVO detail(String status, String statusLabel, Integer actual, Integer shortMinutes,
                                         Integer deduction) {
        return new LessonDetailVO(LESSON_ID, 20L, "预览学生", 30L, "数学", 40L,
                LocalDate.of(2026, 12, 23), 50L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 120,
                actual, shortMinutes, status, statusLabel, false,
                null, null, false, null, null, null, null, null, null, null, deduction, "原备注", false,
                NOW, NOW, null, List.of());
    }
}
