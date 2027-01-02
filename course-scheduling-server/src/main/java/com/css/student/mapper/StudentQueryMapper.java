package com.css.student.mapper;

import com.css.student.entity.Student;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 学生归属/分页/汇总自定义查询（student 包专用，避免改动共享的 LessonMapper 等文件）。
 * <p>归属根：student 无 teacher_id，经 course.teacher_id 反查；同一学生同一教师多门课程用 DISTINCT 去重。</p>
 */
@Mapper
public interface StudentQueryMapper {

    /**
     * 当前教师名下学生分页（api-contract.md §5.1）：按 id DESC；
     * keyword 为已转义的姓名模糊条件（可空）、grade 精确（可空）、status 精确（可空）。
     */
    @Select("""
            <script>
            SELECT DISTINCT s.*, s.create_time AS created_at, s.update_time AS updated_at
            FROM css_student s
            JOIN css_course c ON c.student_id = s.id
            WHERE c.teacher_id = #{teacherId}
            <if test="keyword != null"> AND s.name LIKE CONCAT('%', #{keyword}, '%')</if>
            <if test="gradeCode != null"> AND s.grade_code = #{gradeCode}</if>
            <if test="status != null"> AND s.status = #{status}</if>
            ORDER BY s.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Student> selectPageByTeacher(@Param("teacherId") Long teacherId,
                                      @Param("keyword") String keyword,
                                      @Param("gradeCode") String gradeCode,
                                      @Param("status") String status,
                                      @Param("offset") long offset,
                                      @Param("limit") int limit);

    /**
     * 当前教师名下按姓名模糊匹配的学生 ID（keyword 已转义），用于收费单等按学生姓名筛选，
     * 归属经 course.teacher_id 收口，禁止跨教师扫描。
     */
    @Select("""
            <script>
            SELECT DISTINCT s.id
            FROM css_student s
            JOIN css_course c ON c.student_id = s.id
            WHERE c.teacher_id = #{teacherId}
            <if test="keyword != null"> AND s.name LIKE CONCAT('%', #{keyword}, '%')</if>
            ORDER BY s.id ASC
            </script>
            """)
    List<Long> selectIdsByTeacherAndName(@Param("teacherId") Long teacherId,
                                         @Param("keyword") String keyword);

    /**
     * 当前教师名下学生总数（过滤条件与 {@link #selectPageByTeacher} 一致）。
     */
    @Select("""
            <script>
            SELECT COUNT(DISTINCT s.id)
            FROM css_student s
            JOIN css_course c ON c.student_id = s.id
            WHERE c.teacher_id = #{teacherId}
            <if test="keyword != null"> AND s.name LIKE CONCAT('%', #{keyword}, '%')</if>
            <if test="gradeCode != null"> AND s.grade_code = #{gradeCode}</if>
            <if test="status != null"> AND s.status = #{status}</if>
            </script>
            """)
    long countByTeacher(@Param("teacherId") Long teacherId,
                        @Param("keyword") String keyword,
                        @Param("gradeCode") String gradeCode,
                        @Param("status") String status);

    /**
     * 学生详情活课次汇总（api-contract.md §5.4 summary，实时统计不落表）：
     * 限定 teacher_id + student_id，且仅计活记录；状态集合与单状态均由调用方传入
     * {@code LessonQuery.LIVE/TAUGHT} 与 {@code LessonStatus} 常量，避免在 SQL 中重复手写状态串。
     */
    @Select("""
            <script>
            SELECT COALESCE(SUM(CASE WHEN status IN
                       <foreach collection="taughtStatuses" item="s" open="(" separator="," close=")">#{s}</foreach>
                       THEN 1 ELSE 0 END), 0) AS taughtCount,
                   COALESCE(SUM(CASE WHEN status = #{completedStatus} THEN 1 ELSE 0 END), 0) AS completedCount,
                   COALESCE(SUM(CASE WHEN status = #{partialStatus} THEN 1 ELSE 0 END), 0) AS partialCount,
                   COALESCE(SUM(CASE WHEN status = #{pendingStatus} THEN 1 ELSE 0 END), 0) AS pendingCount,
                   COALESCE(SUM(CASE WHEN status = #{pendingStatus} AND paused_pending = 1 THEN 1 ELSE 0 END), 0) AS pausedPendingCount,
                   COALESCE(SUM(CASE WHEN status = #{deferredPendingStatus} THEN 1 ELSE 0 END), 0) AS deferredPendingCount,
                   COUNT(*) AS liveLessonCount
            FROM css_lesson
            WHERE teacher_id = #{teacherId}
              AND student_id = #{studentId}
              AND status IN
                  <foreach collection="liveStatuses" item="s" open="(" separator="," close=")">#{s}</foreach>
            </script>
            """)
    StudentSummaryRow selectSummary(@Param("teacherId") Long teacherId,
                                    @Param("studentId") Long studentId,
                                    @Param("liveStatuses") List<String> liveStatuses,
                                    @Param("taughtStatuses") List<String> taughtStatuses,
                                    @Param("completedStatus") String completedStatus,
                                    @Param("partialStatus") String partialStatus,
                                    @Param("pendingStatus") String pendingStatus,
                                    @Param("deferredPendingStatus") String deferredPendingStatus);
}
