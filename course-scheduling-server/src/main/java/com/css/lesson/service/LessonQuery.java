package com.css.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.lesson.entity.Lesson;

import java.time.LocalDate;
import java.util.List;

/**
 * 课次统一查询口径（backend-design §3.5.1，对应 Risks）：活/死/未上/已上记录的状态集合与查询构造。
 * <p>所有读取课次的入口（列表、统计、计费、退课、看板、工作台、排课网格）必须经本类过滤，
 * 不得手写状态字符串列表。</p>
 */
public final class LessonQuery {

    /** 活记录：待上课、已完成、部分上课、顺延待排（暂停待排 = PENDING + paused_pending=1 属活记录）。 */
    public static final List<String> LIVE = List.of("PENDING", "COMPLETED", "PARTIAL", "DEFERRED_PENDING");

    /** 有日期的活记录（参与格占用与同学生同日区间冲突）。 */
    public static final List<String> DATED_ACTIVE = List.of("PENDING", "COMPLETED", "PARTIAL");

    /** 已上（计入进度与计费）。 */
    public static final List<String> TAUGHT = List.of("COMPLETED", "PARTIAL");

    /** 未上（待上课含暂停待排 + 顺延待排）。 */
    public static final List<String> UNTAUGHT = List.of("PENDING", "DEFERRED_PENDING");

    /** 死记录（留痕/作废，不参与统计、计费与进度）。 */
    public static final List<String> DEAD = List.of("DEFERRED_SCHEDULED", "RESCHEDULED", "LEAVE", "CANCELLED");

    private LessonQuery() {
    }

    /** 追加活记录条件：status IN LIVE。 */
    public static <W extends LambdaQueryWrapper<Lesson>> W live(W w) {
        w.in(Lesson::getStatus, LIVE);
        return w;
    }

    /** 追加死记录条件：status IN DEAD。 */
    public static <W extends LambdaQueryWrapper<Lesson>> W dead(W w) {
        w.in(Lesson::getStatus, DEAD);
        return w;
    }

    /** 追加有日期的活记录条件：status IN DATED_ACTIVE。 */
    public static <W extends LambdaQueryWrapper<Lesson>> W datedActive(W w) {
        w.in(Lesson::getStatus, DATED_ACTIVE);
        return w;
    }

    /** 追加已上条件：status IN TAUGHT。 */
    public static <W extends LambdaQueryWrapper<Lesson>> W taught(W w) {
        w.in(Lesson::getStatus, TAUGHT);
        return w;
    }

    /** 追加未上条件：status IN UNTAUGHT。 */
    public static <W extends LambdaQueryWrapper<Lesson>> W untaught(W w) {
        w.in(Lesson::getStatus, UNTAUGHT);
        return w;
    }

    /** 排课格占用：同一教师、同一日期、同一时段的有日期活课次（跨学科）。 */
    public static LambdaQueryWrapper<Lesson> occupyingCell(Long teacherId, LocalDate date, Long slotId) {
        return datedActive(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getLessonDate, date)
                .eq(Lesson::getSlotId, slotId));
    }

    /** 同一教师同一学生同一天的有日期活课次（跨学科区间重叠校验用）。 */
    public static LambdaQueryWrapper<Lesson> studentOnDate(Long teacherId, Long studentId, LocalDate date) {
        return datedActive(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getLessonDate, date));
    }

    /** 某收费单归属的活课次。 */
    public static LambdaQueryWrapper<Lesson> byBillLive(Long billId) {
        return live(new LambdaQueryWrapper<Lesson>().eq(Lesson::getBillId, billId));
    }

    /** 是否活记录。 */
    public static boolean isLive(String status) {
        return status != null && LIVE.contains(status);
    }

    /** 是否已上（已完成/部分上课）。 */
    public static boolean isTaught(String status) {
        return status != null && TAUGHT.contains(status);
    }

    /** 是否有日期的活记录。 */
    public static boolean isDatedActive(String status) {
        return status != null && DATED_ACTIVE.contains(status);
    }

    /** 是否死记录（留痕/作废）。 */
    public static boolean isDead(String status) {
        return status != null && DEAD.contains(status);
    }
}
