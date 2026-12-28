package com.css.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.css.lesson.entity.Lesson;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * lesson 表 Mapper。
 */
@Mapper
public interface LessonMapper extends BaseMapper<Lesson> {

    /** 列表/详情查询公共 SELECT 与 WHERE（动态条件见 {@link LessonListQuery}）。 */
    String ROW_SELECT = """
            SELECT l.id, l.student_id, s.name AS student_name, c.subject_id, sub.name AS subject_name, l.course_id,
                   l.lesson_date, l.slot_id, l.slot_name, l.slot_start, l.slot_end, l.planned_minutes,
                   l.actual_minutes, l.short_minutes, l.status, l.paused_pending, l.origin_type, l.origin_lesson_id,
                   ol.lesson_date AS origin_lesson_date, l.deferred_from_date, l.bill_id, b.month AS bill_month,
                   l.deduction_state, l.deduction_amount, l.belong_month, l.remark,
                   l.create_time AS created_at, l.update_time AS updated_at,
                   (n.id IS NOT NULL) AS has_note
            FROM css_lesson l
            JOIN css_student s ON s.id = l.student_id
            JOIN css_course c ON c.id = l.course_id
            LEFT JOIN css_subject sub ON sub.id = c.subject_id
            LEFT JOIN css_bill b ON b.id = l.bill_id
            LEFT JOIN css_lesson ol ON ol.id = l.origin_lesson_id
            LEFT JOIN css_lesson_note n ON n.lesson_id = l.id
            WHERE l.teacher_id = #{q.teacherId}
            <if test="q.lessonId != null"> AND l.id = #{q.lessonId}</if>
            <if test="q.monthStart != null"> AND l.lesson_date &gt;= #{q.monthStart} AND l.lesson_date &lt;= #{q.monthEnd}</if>
            <if test="q.startDate != null"> AND l.lesson_date &gt;= #{q.startDate}</if>
            <if test="q.endDate != null"> AND l.lesson_date &lt;= #{q.endDate}</if>
            <if test="q.studentId != null"> AND l.student_id = #{q.studentId}</if>
            <if test="q.belongMonth != null and q.belongMonth != ''"> AND l.belong_month = #{q.belongMonth}</if>
            <if test="q.belongMonthBefore != null and q.belongMonthBefore != ''"> AND l.belong_month &lt; #{q.belongMonthBefore}</if>
            <if test="q.keyword != null and q.keyword != ''"> AND s.name LIKE CONCAT('%', #{q.keyword}, '%')</if>
            <if test="q.subjectId != null"> AND c.subject_id = #{q.subjectId}</if>
            <if test="q.statusCode != null"> AND l.status = #{q.statusCode}</if>
            <if test="q.statuses != null and q.statuses.size() > 0"> AND l.status IN
                <foreach collection="q.statuses" item="st" open="(" separator="," close=")">#{st}</foreach>
            </if>
            <if test="q.pausedOnly"> AND l.paused_pending = 1</if>
            <if test="q.liveOnly"> AND l.status IN
                <foreach collection="q.liveStatuses" item="st" open="(" separator="," close=")">#{st}</foreach>
            </if>
            """;

    /** 排序：有日期在前（lesson_date DESC, slot_start DESC, id DESC），无日期的顺延待排在最后（id DESC）。 */
    String ROW_ORDER = """
            ORDER BY CASE WHEN l.lesson_date IS NULL THEN 1 ELSE 0 END ASC,
                     l.lesson_date DESC,
                     CASE WHEN l.lesson_date IS NULL THEN NULL ELSE l.slot_start END DESC,
                     l.id DESC
            """;

    /**
     * 课次分页查询（JOIN 学生/课程/学科/收费单/来源课次/课后记录）。
     */
    @Select("<script>" + ROW_SELECT + ROW_ORDER + "</script>")
    IPage<LessonListRow> selectPageRows(IPage<LessonListRow> page, @Param("q") LessonListQuery q);

    /**
     * 课次查询（不分页；详情用 lessonId 精确命中，最多一条）。
     */
    @Select("<script>" + ROW_SELECT + ROW_ORDER + "</script>")
    List<LessonListRow> selectRows(@Param("q") LessonListQuery q);

    /**
     * 锁定并重新读取当前课次行：必须在持有教师锁之后调用，读到的是锁内最新状态。
     */
    @Select("SELECT *, create_time AS created_at, update_time AS updated_at FROM css_lesson "
            + "WHERE id = #{lessonId} AND teacher_id = #{teacherId} FOR UPDATE")
    Lesson selectForUpdate(@Param("lessonId") Long lessonId, @Param("teacherId") Long teacherId);
}
