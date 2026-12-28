package com.css.dashboard.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 看板统计 SQL（backend-design §3.8）：四条查询均限定 teacher_id。
 * 课次状态集合由 service 从 {@link com.css.lesson.service.LessonQuery} 传入，本类不硬编码状态列表。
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
}
