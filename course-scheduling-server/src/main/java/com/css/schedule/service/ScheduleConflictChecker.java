package com.css.schedule.service;

import com.css.lesson.entity.Lesson;
import com.css.schedule.vo.ConflictOccupantVO;
import com.css.slot.entity.Slot;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 排课冲突校验器（backend-design §3.6 / §4.2）：一格一人（跨学科）+ 同学生同日时段区间相交 +
 * 同教师同日时段区间相交。
 * <p>{@link ScheduleState} 为内存态，按 changes 顺序逐条增量维护：前序已接受的变更立即写入，
 * 参与后续校验。区间按当前时段模板起止计算，模板已删除回退课次快照。端点相邻不重叠。</p>
 */
@Component
public class ScheduleConflictChecker {

    /** 格键：日期 + 时段模板 ID。 */
    public record CellKey(LocalDate date, Long slotId) {
    }

    /** 同学生同日已有区间。 */
    public record Interval(LocalTime start, LocalTime end, ConflictOccupantVO occupant) {
    }

    /**
     * 处理中的内存态。
     */
    public static class ScheduleState {

        private final Map<CellKey, ConflictOccupantVO> cells = new LinkedHashMap<>();
        private final Map<Long, List<Interval>> studentIntervals = new LinkedHashMap<>();
        private final Map<Long, List<Interval>> teacherIntervals = new LinkedHashMap<>();
        private final Map<Long, Slot> currentSlots = new LinkedHashMap<>();

        public ScheduleState(List<Slot> slots) {
            if (slots != null) {
                for (Slot slot : slots) {
                    currentSlots.put(slot.getId(), slot);
                }
            }
        }

        public Map<Long, Slot> currentSlots() {
            return currentSlots;
        }

        /** 已有课次区间：优先当前模板起止，模板已删除回退课次快照。 */
        public LocalTime[] intervalOf(Lesson lesson) {
            Slot slot = lesson.getSlotId() == null ? null : currentSlots.get(lesson.getSlotId());
            LocalTime start = slot != null && slot.getStartTime() != null ? slot.getStartTime() : lesson.getSlotStart();
            LocalTime end = slot != null && slot.getEndTime() != null ? slot.getEndTime() : lesson.getSlotEnd();
            return new LocalTime[]{start, end};
        }

        /** 占用者信息（有日期活课次）。 */
        public ConflictOccupantVO occupantOf(Lesson lesson, String studentName) {
            LocalTime[] range = intervalOf(lesson);
            return new ConflictOccupantVO(
                    lesson.getStudentId(), studentName, lesson.getId(), lesson.getLessonDate(),
                    lesson.getSlotId(), lesson.getSlotName(), range[0], range[1]);
        }

        /** 加入一条已接受的有日期活课次（新增/调课新建/补课新建）。 */
        public void addLesson(Lesson lesson, String studentName) {
            if (lesson == null || lesson.getLessonDate() == null || lesson.getSlotId() == null) {
                return;
            }
            ConflictOccupantVO occupant = occupantOf(lesson, studentName);
            cells.put(new CellKey(lesson.getLessonDate(), lesson.getSlotId()), occupant);
            LocalTime[] range = intervalOf(lesson);
            if (range[0] != null && range[1] != null) {
                studentIntervals.computeIfAbsent(lesson.getStudentId(), k -> new ArrayList<>())
                        .add(new Interval(range[0], range[1], occupant));
                teacherIntervals.computeIfAbsent(lesson.getTeacherId(), k -> new ArrayList<>())
                        .add(new Interval(range[0], range[1], occupant));
            }
        }

        /** 移除一条课次（调课/取消/换学生时排除自身）。 */
        public void removeLesson(Lesson lesson) {
            if (lesson == null) {
                return;
            }
            cells.values().removeIf(o -> o != null && java.util.Objects.equals(o.lessonId(), lesson.getId()));
            List<Interval> list = studentIntervals.get(lesson.getStudentId());
            if (list != null) {
                list.removeIf(iv -> java.util.Objects.equals(iv.occupant().lessonId(), lesson.getId()));
                if (list.isEmpty()) {
                    studentIntervals.remove(lesson.getStudentId());
                }
            }
            List<Interval> teacherList = teacherIntervals.get(lesson.getTeacherId());
            if (teacherList != null) {
                teacherList.removeIf(iv -> java.util.Objects.equals(iv.occupant().lessonId(), lesson.getId()));
                if (teacherList.isEmpty()) {
                    teacherIntervals.remove(lesson.getTeacherId());
                }
            }
        }
    }

    /** 同格占用（一格一人，跨学科）；排除自身（MOVE/UPDATE）。 */
    public Optional<ConflictOccupantVO> checkCellOccupied(ScheduleState state, LocalDate date, Long slotId,
                                                           Long excludeLessonId) {
        if (date == null || slotId == null) {
            return Optional.empty();
        }
        ConflictOccupantVO occupant = state.cells.get(new CellKey(date, slotId));
        if (occupant == null || (excludeLessonId != null && java.util.Objects.equals(occupant.lessonId(), excludeLessonId))) {
            return Optional.empty();
        }
        return Optional.of(occupant);
    }

    /**
     * 同学生同日时间重叠（跨学科）：目标区间 [start,end) 与已有区间相交 → 返回重叠占用者。
     */
    public Optional<ConflictOccupantVO> checkStudentOverlap(ScheduleState state, Long studentId, LocalDate date,
                                                             Slot targetSlot, Long excludeLessonId) {
        if (studentId == null || date == null || targetSlot == null
                || targetSlot.getStartTime() == null || targetSlot.getEndTime() == null) {
            return Optional.empty();
        }
        List<Interval> intervals = state.studentIntervals.get(studentId);
        if (intervals == null || intervals.isEmpty()) {
            return Optional.empty();
        }
        LocalTime aStart = targetSlot.getStartTime();
        LocalTime aEnd = targetSlot.getEndTime();
        for (Interval interval : intervals) {
            ConflictOccupantVO occupant = interval.occupant();
            if (excludeLessonId != null && java.util.Objects.equals(occupant.lessonId(), excludeLessonId)) {
                continue;
            }
            if (!date.equals(occupant.lessonDate())) {
                continue;
            }
            if (overlaps(aStart, aEnd, interval.start(), interval.end())) {
                return Optional.of(occupant);
            }
        }
        return Optional.empty();
    }

    /**
     * 同教师同日时间重叠：目标区间 [start,end) 与已有区间相交 → 返回重叠占用者。
     */
    public Optional<ConflictOccupantVO> checkTeacherOverlap(ScheduleState state, Long teacherId, LocalDate date,
                                                             Slot targetSlot, Long excludeLessonId) {
        if (teacherId == null || date == null || targetSlot == null
                || targetSlot.getStartTime() == null || targetSlot.getEndTime() == null) {
            return Optional.empty();
        }
        List<Interval> intervals = state.teacherIntervals.get(teacherId);
        if (intervals == null || intervals.isEmpty()) {
            return Optional.empty();
        }
        LocalTime aStart = targetSlot.getStartTime();
        LocalTime aEnd = targetSlot.getEndTime();
        for (Interval interval : intervals) {
            ConflictOccupantVO occupant = interval.occupant();
            if (excludeLessonId != null && java.util.Objects.equals(occupant.lessonId(), excludeLessonId)) {
                continue;
            }
            if (!date.equals(occupant.lessonDate())) {
                continue;
            }
            if (overlaps(aStart, aEnd, interval.start(), interval.end())) {
                return Optional.of(occupant);
            }
        }
        return Optional.empty();
    }

    /** 半开区间相交：a.start < b.end && b.start < a.end（相邻端点不重叠）。 */
    public static boolean overlaps(LocalTime aStart, LocalTime aEnd, LocalTime bStart, LocalTime bEnd) {
        if (aStart == null || aEnd == null || bStart == null || bEnd == null) {
            return false;
        }
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }
}
