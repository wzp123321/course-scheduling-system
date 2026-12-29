package com.css.lesson.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

/**
 * 管理端历史遗留待上课列表：独立 Mapper，复用列表行结构，不改变既有课次 Mapper 的查询口径。
 */
@Mapper
public interface LessonLegacyMapper {

    @Select("""
            <script>
            SELECT l.id,
                   l.student_id,
                   s.name AS student_name,
                   c.subject_id,
                   sub.name AS subject_name,
                   l.course_id,
                   l.lesson_date,
                   l.slot_id,
                   l.slot_name,
                   l.slot_start,
                   l.slot_end,
                   l.planned_minutes,
                   l.actual_minutes,
                   l.short_minutes,
                   l.status,
                   l.paused_pending,
                   l.origin_type,
                   l.origin_lesson_id,
                   ol.lesson_date AS origin_lesson_date,
                   l.deferred_from_date,
                   l.bill_id,
                   b.month AS bill_month,
                   l.deduction_state,
                   l.deduction_amount,
                   l.belong_month,
                   l.remark,
                   n.id IS NOT NULL AS has_note,
                   l.create_time AS created_at,
                   l.update_time AS updated_at
            FROM css_lesson l
            JOIN css_student s ON s.id = l.student_id
            LEFT JOIN css_course c ON c.id = l.course_id
            LEFT JOIN css_subject sub ON sub.id = c.subject_id
            LEFT JOIN css_bill b ON b.id = l.bill_id
            LEFT JOIN css_lesson ol ON ol.id = l.origin_lesson_id
            LEFT JOIN css_lesson_note n ON n.lesson_id = l.id
            WHERE l.teacher_id = #{teacherId}
              AND l.status = 'PENDING'
              AND l.paused_pending = 0
              AND l.lesson_date IS NOT NULL
              AND l.lesson_date &lt; #{cutoff}
              <if test="studentId != null">
                  AND l.student_id = #{studentId}
              </if>
              <if test="subjectId != null">
                  AND c.subject_id = #{subjectId}
              </if>
              <if test="keyword != null and keyword != ''">
                  AND s.name LIKE CONCAT('%', #{keyword}, '%')
              </if>
            ORDER BY l.lesson_date ASC, l.id ASC
            </script>
            """)
    IPage<LessonListRow> selectLegacyPending(Page<LessonListRow> page,
                                             @Param("teacherId") Long teacherId,
                                             @Param("cutoff") LocalDate cutoff,
                                             @Param("studentId") Long studentId,
                                             @Param("subjectId") Long subjectId,
                                             @Param("keyword") String keyword);
}
