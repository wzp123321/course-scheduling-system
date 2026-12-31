package com.css.dashboard.mapper;

import com.css.dashboard.vo.DashboardTrendAggregateRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 看板统计 SQL（backend-design §3.8 / design-detail §1.1）：所有查询均限定 teacher_id。
 * 课次状态集合由 service 从 {@link com.css.lesson.service.LessonQuery} 与
 * {@link com.css.common.enums.BillStatus} 传入，本类不硬编码状态列表。
 */
@Mapper
public interface DashboardMapper {

    /** 本月排课节数：belong_month = month 且 status ∈ LIVE。 */
    @Select("""
            <script>
            SELECT COUNT(*) FROM css_lesson
            WHERE teacher_id = #{teacherId}
              AND belong_month = #{month}
              AND status IN
              <foreach collection="statuses" item="st" open="(" separator="," close=")">#{st}</foreach>
            </script>
            """)
    long scheduledLessonCount(@Param("teacherId") Long teacherId,
                              @Param("month") String month,
                              @Param("statuses") List<String> statuses);

    /** 本月已完成节数：belong_month = month 且 status ∈ TAUGHT（部分上课计 1 节）。 */
    @Select("""
            <script>
            SELECT COUNT(*) FROM css_lesson
            WHERE teacher_id = #{teacherId}
              AND belong_month = #{month}
              AND status IN
              <foreach collection="statuses" item="st" open="(" separator="," close=")">#{st}</foreach>
            </script>
            """)
    long completedLessonCount(@Param("teacherId") Long teacherId,
                              @Param("month") String month,
                              @Param("statuses") List<String> statuses);

    /** 本月实际收入：已收且收款日落在 [月初, 月末] 的收费单总额之和；撤销后 status != PAID 不计。 */
    @Select("""
            SELECT COALESCE(SUM(total_amount), 0) FROM css_bill
            WHERE teacher_id = #{teacherId}
              AND status = #{status}
              AND paid_date BETWEEN #{firstDay} AND #{lastDay}
            """)
    long actualIncome(@Param("teacherId") Long teacherId,
                      @Param("status") String status,
                      @Param("firstDay") LocalDate firstDay,
                      @Param("lastDay") LocalDate lastDay);

    /** 在读学生数：当前教师名下 ACTIVE 学生去重（与 month 无关）。 */
    @Select("""
            SELECT COUNT(DISTINCT c.student_id) FROM css_course c
            JOIN css_student s ON s.id = c.student_id
            WHERE c.teacher_id = #{teacherId}
              AND s.status = #{studentStatus}
            """)
    long activeStudentCount(@Param("teacherId") Long teacherId,
                            @Param("studentStatus") String studentStatus);

    /** 近 6 个月趋势：单条 SQL 一次查出指定月份区间的课次与实收聚合。 */
    @Select("""
            <script>
            SELECT month,
                   SUM(scheduled) AS scheduledLessons,
                   SUM(completed) AS completedLessons,
                   SUM(income)    AS actualIncome
            FROM (
              SELECT belong_month AS month,
                     CASE WHEN status IN
                     <foreach collection="liveStatuses" item="st" open="(" separator="," close=")">#{st}</foreach>
                     THEN 1 ELSE 0 END AS scheduled,
                     CASE WHEN status IN
                     <foreach collection="taughtStatuses" item="st" open="(" separator="," close=")">#{st}</foreach>
                     THEN 1 ELSE 0 END AS completed,
                     0 AS income
              FROM css_lesson
              WHERE teacher_id = #{teacherId}
                AND belong_month BETWEEN #{startMonth} AND #{endMonth}
                AND status IN
                <foreach collection="liveStatuses" item="st" open="(" separator="," close=")">#{st}</foreach>
              UNION ALL
              SELECT DATE_FORMAT(paid_date, '%Y-%m') AS month,
                     0, 0, COALESCE(total_amount, 0) AS income
              FROM css_bill
              WHERE teacher_id = #{teacherId}
                AND status = #{paidStatus}
                AND paid_date BETWEEN #{startDay} AND #{endDay}
            ) t
            GROUP BY month
            </script>
            """)
    List<DashboardTrendAggregateRow> selectTrendAggregate(@Param("teacherId") Long teacherId,
                                                          @Param("startMonth") String startMonth,
                                                          @Param("endMonth") String endMonth,
                                                          @Param("startDay") LocalDate startDay,
                                                          @Param("endDay") LocalDate endDay,
                                                          @Param("liveStatuses") List<String> liveStatuses,
                                                          @Param("taughtStatuses") List<String> taughtStatuses,
                                                          @Param("paidStatus") String paidStatus);
}
