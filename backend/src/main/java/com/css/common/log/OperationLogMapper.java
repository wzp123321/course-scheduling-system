package com.css.common.log;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.common.log.entity.OperationLog;
import com.css.common.log.vo.OperationLogRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * operation_log 表 Mapper。
 * <p>分层约束：common 不依赖业务包，学生归属校验（student 经 course.teacher_id 反查）在此用自定义 SQL 完成。</p>
 */
@Mapper
public interface OperationLogMapper extends BaseMapper<OperationLog> {

    /**
     * 查询操作记录行（LEFT JOIN teacher 取 actor_name），按 teacher_id 隔离，倒序 created_at DESC, id DESC。
     * 所有过滤条件均可空：studentId → 学生维度；objectType/objectId → 对象维度；limit → 分页（offset 从 0 起）。
     */
    @Select("""
            <script>
            SELECT l.id, l.teacher_id, l.student_id, l.object_type, l.object_id, l.action,
                   l.from_status, l.to_status, l.remark, l.extra, l.actor_id,
                   t.name AS actor_name, l.source_client, l.created_at
            FROM operation_log l
            LEFT JOIN teacher t ON t.id = l.actor_id
            WHERE l.teacher_id = #{teacherId}
            <if test="studentId != null"> AND l.student_id = #{studentId}</if>
            <if test="objectType != null and objectType != ''"> AND l.object_type = #{objectType}</if>
            <if test="objectId != null"> AND l.object_id = #{objectId}</if>
            ORDER BY l.created_at DESC, l.id DESC
            <if test="limit != null"> LIMIT #{offset}, #{limit}</if>
            </script>
            """)
    List<OperationLogRow> selectRows(@Param("teacherId") Long teacherId,
                                     @Param("studentId") Long studentId,
                                     @Param("objectType") String objectType,
                                     @Param("objectId") Long objectId,
                                     @Param("offset") Integer offset,
                                     @Param("limit") Integer limit);

    /**
     * 统计操作记录数（过滤条件与 {@link #selectRows} 一致，不含分页）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM operation_log l
            WHERE l.teacher_id = #{teacherId}
            <if test="studentId != null"> AND l.student_id = #{studentId}</if>
            <if test="objectType != null and objectType != ''"> AND l.object_type = #{objectType}</if>
            <if test="objectId != null"> AND l.object_id = #{objectId}</if>
            </script>
            """)
    long countRows(@Param("teacherId") Long teacherId,
                   @Param("studentId") Long studentId,
                   @Param("objectType") String objectType,
                   @Param("objectId") Long objectId);

    /**
     * 学生存在性与归属校验：student 无 teacher_id，经 course.teacher_id 反查（与 StudentService.assertOwned 同口径）。
     * 返回 0 表示学生不存在或不属于当前教师（统一 40401）。
     */
    @Select("SELECT COUNT(*) FROM student s JOIN course c ON c.student_id = s.id "
            + "WHERE s.id = #{studentId} AND c.teacher_id = #{teacherId}")
    long countOwnedStudent(@Param("studentId") Long studentId, @Param("teacherId") Long teacherId);
}
