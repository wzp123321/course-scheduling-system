package com.css.schedule;

import com.css.lesson.entity.Lesson;
import com.css.schedule.service.ScheduleConflictChecker;
import com.css.schedule.service.ScheduleConflictChecker.ScheduleState;
import com.css.schedule.vo.ConflictOccupantVO;
import com.css.slot.entity.Slot;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 纯 JUnit（不起 Spring）覆盖 6.1 冲突规则：
 * 同格占用（含跨学科）、同学生同日跨学科时间区间相交、端点相邻不重叠、时段模板删除后回退课次快照、顺序增量更新。
 */
class ScheduleConflictCheckerTest {

    private static final LocalDate DATE = LocalDate.of(2027, 2, 10);

    private final ScheduleConflictChecker checker = new ScheduleConflictChecker();

    private static Slot slot(long id, String name, LocalTime start, LocalTime end) {
        Slot slot = new Slot();
        slot.setId(id);
        slot.setName(name);
        slot.setStartTime(start);
        slot.setEndTime(end);
        slot.setSortOrder(0);
        return slot;
    }

    private static Lesson lesson(long id, long studentId, LocalDate date, Slot slot) {
        Lesson lesson = new Lesson();
        lesson.setId(id);
        lesson.setStudentId(studentId);
        lesson.setLessonDate(date);
        lesson.setSlotId(slot.getId());
        lesson.setSlotName(slot.getName());
        lesson.setSlotStart(slot.getStartTime());
        lesson.setSlotEnd(slot.getEndTime());
        lesson.setStatus("PENDING");
        return lesson;
    }

    // ------------------------------------------------------------------ 同格占用

    @Test
    void sameCellOccupiedRegardlessOfSubjectAndExcludesSelf() {
        Slot morning = slot(1L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0));
        ScheduleState state = new ScheduleState(List.of(morning));

        // 校验器不区分学科：同一 (日期, 时段) 上只要存在有日期活课次即占用。
        // 一条数学课次占格后，另一学科的排课同样会被拦截。
        Lesson mathLesson = lesson(101L, 1L, DATE, morning);
        state.addLesson(mathLesson, "张三");

        Optional<ConflictOccupantVO> occupant = checker.checkCellOccupied(state, DATE, morning.getId(), null);
        assertTrue(occupant.isPresent(), "同一格已有课次时应返回占用者");
        assertEquals(101L, occupant.get().lessonId());
        assertEquals(1L, occupant.get().studentId());
        assertEquals("张三", occupant.get().studentName());
        assertEquals(DATE, occupant.get().lessonDate());
        assertEquals(morning.getId(), occupant.get().slotId());
        assertEquals("上午", occupant.get().slotName());
        assertEquals(LocalTime.of(9, 0), occupant.get().slotStart());
        assertEquals(LocalTime.of(11, 0), occupant.get().slotEnd());

        assertTrue(checker.checkCellOccupied(state, DATE, morning.getId(), 101L).isEmpty(),
                "排除自身后（MOVE/UPDATE 原格）不应报占用");
        assertTrue(checker.checkCellOccupied(state, DATE.plusDays(1), morning.getId(), null).isEmpty(),
                "不同日期同一时段不算同格占用");
        assertTrue(checker.checkCellOccupied(state, DATE, 2L, null).isEmpty(),
                "同日不同时段不算同格占用");
    }

    // ------------------------------------------------------------------ 同学生区间

    @Test
    void studentOverlapAcrossSubjectsBlocksIntersectingIntervals() {
        Slot first = slot(1L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0));
        Slot second = slot(2L, "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0));
        ScheduleState state = new ScheduleState(List.of(first, second));

        Lesson chineseLesson = lesson(101L, 1L, DATE, first);
        state.addLesson(chineseLesson, "张三");

        Optional<ConflictOccupantVO> overlap = checker.checkStudentOverlap(state, 1L, DATE, second, null);
        assertTrue(overlap.isPresent(), "同学生同日跨学科区间相交应被拦截（校验器不看学科）");
        assertEquals(101L, overlap.get().lessonId());
        assertEquals(first.getId(), overlap.get().slotId());

        assertTrue(checker.checkStudentOverlap(state, 2L, DATE, second, null).isEmpty(),
                "不同学生区间相交不构成学生时间冲突");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE.plusDays(1), second, null).isEmpty(),
                "不同日期的区间不相交");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, second, 101L).isEmpty(),
                "排除自身后不报时间重叠");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, first, 101L).isEmpty(),
                "排除自身后与原区间相同也不报重叠");
    }

    @Test
    void adjacentEndpointsDoNotOverlap() {
        Slot morning = slot(1L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0));
        Slot noon = slot(2L, "午间", LocalTime.of(11, 0), LocalTime.of(13, 0));
        Slot before = slot(3L, "早间", LocalTime.of(7, 0), LocalTime.of(9, 0));
        ScheduleState state = new ScheduleState(List.of(morning, noon, before));

        state.addLesson(lesson(101L, 1L, DATE, morning), "张三");

        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, noon, null).isEmpty(),
                "09:00–11:00 与 11:00–13:00 端点相邻不算重叠");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, before, null).isEmpty(),
                "07:00–09:00 与 09:00–11:00 端点相邻不算重叠");

        assertFalse(ScheduleConflictChecker.overlaps(
                LocalTime.of(9, 0), LocalTime.of(11, 0), LocalTime.of(11, 0), LocalTime.of(13, 0)));
        assertFalse(ScheduleConflictChecker.overlaps(
                LocalTime.of(11, 0), LocalTime.of(13, 0), LocalTime.of(9, 0), LocalTime.of(11, 0)));
        assertTrue(ScheduleConflictChecker.overlaps(
                LocalTime.of(9, 0), LocalTime.of(11, 0), LocalTime.of(10, 0), LocalTime.of(12, 0)));
        assertTrue(ScheduleConflictChecker.overlaps(
                LocalTime.of(9, 0), LocalTime.of(11, 0), LocalTime.of(9, 0), LocalTime.of(11, 0)),
                "完全相同区间重叠");
        assertFalse(ScheduleConflictChecker.overlaps(null, LocalTime.of(11, 0),
                LocalTime.of(9, 0), LocalTime.of(10, 0)));
    }

    // ------------------------------------------------------------------ 模板删除回退快照

    @Test
    void deletedTemplateFallsBackToLessonSnapshot() {
        // 当前模板只剩「上午二」，课次引用的「上午」模板已被删除（slotId 不在 currentSlots 中）。
        Slot remaining = slot(2L, "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0));
        ScheduleState state = new ScheduleState(List.of(remaining));

        Lesson deletedTemplateLesson = lesson(101L, 1L, DATE,
                slot(99L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0)));
        LocalTime[] range = state.intervalOf(deletedTemplateLesson);
        assertEquals(LocalTime.of(9, 0), range[0], "模板已删除时应回退课次快照开始时间");
        assertEquals(LocalTime.of(11, 0), range[1], "模板已删除时应回退课次快照结束时间");

        state.addLesson(deletedTemplateLesson, "张三");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, remaining, null).isPresent(),
                "快照区间 09:00–11:00 与目标 10:00–12:00 相交，应拦截");
        assertTrue(checker.checkCellOccupied(state, DATE, 99L, null).isPresent(),
                "课次仍占用其原 slot_id 对应的格键");
    }

    @Test
    void currentTemplateTakesPrecedenceOverSnapshot() {
        // 模板 7 修改为 08:00–09:30，课次快照仍是 09:00–11:00；区间应按当前模板计算。
        Slot current = slot(7L, "上午", LocalTime.of(8, 0), LocalTime.of(9, 30));
        ScheduleState state = new ScheduleState(List.of(current));

        Lesson lesson = lesson(101L, 1L, DATE, slot(7L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0)));
        LocalTime[] range = state.intervalOf(lesson);
        assertEquals(LocalTime.of(8, 0), range[0]);
        assertEquals(LocalTime.of(9, 30), range[1]);

        state.addLesson(lesson, "张三");
        Slot target = slot(8L, "上午二", LocalTime.of(9, 30), LocalTime.of(10, 30));
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, target, null).isEmpty(),
                "按当前模板 08:00–09:30 计算时，09:30–10:30 端点相邻不重叠；若误用旧快照才会相交");
    }

    // ------------------------------------------------------------------ 顺序增量

    @Test
    void sequentiallyAcceptedChangesParticipateInLaterChecks() {
        Slot morning = slot(1L, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0));
        Slot second = slot(2L, "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0));
        ScheduleState state = new ScheduleState(List.of(morning, second));

        Lesson first = lesson(101L, 1L, DATE, morning);
        state.addLesson(first, "张三");
        assertTrue(checker.checkCellOccupied(state, DATE, morning.getId(), null).isPresent());

        // 前序已接受的第二条变更立即写入内存态，参与后续校验。
        Lesson secondLesson = lesson(102L, 2L, DATE, second);
        state.addLesson(secondLesson, "李四");
        assertTrue(checker.checkCellOccupied(state, DATE, second.getId(), null).isPresent());
        assertEquals(102L, checker.checkCellOccupied(state, DATE, second.getId(), null).get().lessonId());

        // 后一条同学生（张三）落在 10:00–12:00 的变更会看到第一条课次的区间。
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, second, null).isPresent(),
                "后序校验应看到前序新增的张三 09:00–11:00 区间");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE.plusDays(1), second, null).isEmpty());

        // 移除已接受课次后内存态同步释放，后续变更不再被其阻塞。
        state.removeLesson(first);
        assertTrue(checker.checkCellOccupied(state, DATE, morning.getId(), null).isEmpty(),
                "移除后原格释放");
        assertTrue(checker.checkStudentOverlap(state, 1L, DATE, second, null).isEmpty(),
                "移除后张三的区间释放");
    }
}
