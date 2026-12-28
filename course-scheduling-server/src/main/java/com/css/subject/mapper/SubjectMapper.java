package com.css.subject.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.subject.entity.Subject;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * subject 表 Mapper。
 */
@Mapper
public interface SubjectMapper extends BaseMapper<Subject> {

    /**
     * 按学科统计当前教师名下「在读/暂停」学生的修读人数与单价区间（分）。
     * 归属根：course.teacher_id；仅统计 ACTIVE 课程；priceMin/priceMax 无数据时由 SQL 返回 NULL。
     */
    @Select("""
            SELECT c.subject_id          AS subjectId,
                   COUNT(DISTINCT c.student_id) AS studentCount,
                   MIN(sp.unit_price)    AS priceMin,
                   MAX(sp.unit_price)    AS priceMax
            FROM css_course c
            JOIN css_student s ON s.id = c.student_id
            LEFT JOIN css_student_price sp ON sp.student_id = c.student_id AND sp.subject_id = c.subject_id
            WHERE c.teacher_id = #{teacherId}
              AND c.status = 'ACTIVE'
              AND s.status IN ('ACTIVE', 'PAUSED')
            GROUP BY c.subject_id
            """)
    List<SubjectStatRow> selectStatsByTeacher(@Param("teacherId") Long teacherId);
}
