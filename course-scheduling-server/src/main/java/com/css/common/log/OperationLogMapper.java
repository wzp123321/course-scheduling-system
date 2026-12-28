package com.css.common.log;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.common.log.entity.OperationLog;
import com.css.common.log.vo.OperationLogRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * operation_log 表 Mapper。
 * <p>分层约束：common 不依赖业务包，学生归属校验（student 经 course.teacher_id 反查）在此用自定义 SQL 完成。</p>
 */
@Mapper
public interface OperationLogMapper extends BaseMapper<OperationLog> {

    /**
     * 查询操作记录行（LEFT JOIN css_teacher 取 actor_name、LEFT JOIN css_student 取 student_name），
     * 按 teacher_id 隔离，倒序 create_time DESC, id DESC；所有过滤条件均可空。
     */
    @Select("""
            <script>
            SELECT l.id, l.teacher_id, l.student_id, s.name AS student_name,
                   l.object_type, l.object_id, l.action,
                   l.from_status, l.to_status, l.remark, l.reason_type, l.reason_detail,
                   l.reason_source_log_id, l.extra, l.actor_id,
                   t.name AS actor_name, l.source_client, l.trace_id, l.create_time AS created_at
            FROM css_operation_log l
            LEFT JOIN css_teacher t ON t.id = l.actor_id
            LEFT JOIN css_student s ON s.id = l.student_id
            WHERE l.teacher_id = #{teacherId}
            <if test="studentId != null"> AND l.student_id = #{studentId}</if>
            <if test="objectType != null and objectType != ''"> AND l.object_type = #{objectType}</if>
            <if test="objectId != null"> AND l.object_id = #{objectId}</if>
            <if test="action != null and action != ''"> AND l.action = #{action}</if>
            <if test="sourceClient != null and sourceClient != ''"> AND l.source_client = #{sourceClient}</if>
            <if test="actorId != null"> AND l.actor_id = #{actorId}</if>
            <if test="fromDate != null"> AND l.create_time &gt;= #{fromDate}</if>
            <if test="toDate != null"> AND l.create_time &lt;= #{toDate}</if>
            <if test="keyword != null and keyword != ''"> AND l.remark LIKE CONCAT('%', #{keyword}, '%') ESCAPE '\\\\'</if>
            ORDER BY l.create_time DESC, l.id DESC
            <if test="limit != null"> LIMIT #{offset}, #{limit}</if>
            </script>
            """)
    List<OperationLogRow> selectRowsFiltered(@Param("teacherId") Long teacherId,
                                             @Param("studentId") Long studentId,
                                             @Param("objectType") String objectType,
                                             @Param("objectId") Long objectId,
                                             @Param("action") String action,
                                             @Param("sourceClient") String sourceClient,
                                             @Param("actorId") Long actorId,
                                             @Param("fromDate") LocalDateTime fromDate,
                                             @Param("toDate") LocalDateTime toDate,
                                             @Param("keyword") String keyword,
                                             @Param("offset") Integer offset,
                                             @Param("limit") Integer limit);

    /**
     * 统计操作记录数（过滤条件与 {@link #selectRowsFiltered} 一致，不含分页）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM css_operation_log l
            WHERE l.teacher_id = #{teacherId}
            <if test="studentId != null"> AND l.student_id = #{studentId}</if>
            <if test="objectType != null and objectType != ''"> AND l.object_type = #{objectType}</if>
            <if test="objectId != null"> AND l.object_id = #{objectId}</if>
            <if test="action != null and action != ''"> AND l.action = #{action}</if>
            <if test="sourceClient != null and sourceClient != ''"> AND l.source_client = #{sourceClient}</if>
            <if test="actorId != null"> AND l.actor_id = #{actorId}</if>
            <if test="fromDate != null"> AND l.create_time &gt;= #{fromDate}</if>
            <if test="toDate != null"> AND l.create_time &lt;= #{toDate}</if>
            <if test="keyword != null and keyword != ''"> AND l.remark LIKE CONCAT('%', #{keyword}, '%') ESCAPE '\\\\'</if>
            </script>
            """)
    long countRowsFiltered(@Param("teacherId") Long teacherId,
                           @Param("studentId") Long studentId,
                           @Param("objectType") String objectType,
                           @Param("objectId") Long objectId,
                           @Param("action") String action,
                           @Param("sourceClient") String sourceClient,
                           @Param("actorId") Long actorId,
                           @Param("fromDate") LocalDateTime fromDate,
                           @Param("toDate") LocalDateTime toDate,
                           @Param("keyword") String keyword);

    /** 对象/学生维度查询：委托统一过滤实现，保持既有调用签名不变。 */
    default List<OperationLogRow> selectRows(Long teacherId, Long studentId, String objectType,
                                             Long objectId, Integer offset, Integer limit) {
        return selectRowsFiltered(teacherId, studentId, objectType, objectId,
                null, null, null, null, null, null, offset, limit);
    }

    /** 对象/学生维度计数：委托统一过滤实现，保持既有调用签名不变。 */
    default long countRows(Long teacherId, Long studentId, String objectType, Long objectId) {
        return countRowsFiltered(teacherId, studentId, objectType, objectId,
                null, null, null, null, null, null);
    }

    /**
     * 学生存在性与归属校验：student 无 teacher_id，经 course.teacher_id 反查（与 StudentService.assertOwned 同口径）。
     * 返回 0 表示学生不存在或不属于当前教师（统一 40401）。
     */
    @Select("SELECT COUNT(*) FROM css_student s JOIN css_course c ON c.student_id = s.id "
            + "WHERE s.id = #{studentId} AND c.teacher_id = #{teacherId}")
    long countOwnedStudent(@Param("studentId") Long studentId, @Param("teacherId") Long teacherId);

    /** 出勤月度读取：按一组课上对象 ID 批量取留痕（含操作人姓名与结构化原因），避免逐课次查询。 */
    @Select("""
            <script>
            SELECT l.id, l.teacher_id, l.student_id, s.name AS student_name,
                   l.object_type, l.object_id, l.action,
                   l.from_status, l.to_status, l.remark, l.reason_type, l.reason_detail,
                   l.reason_source_log_id, l.extra, l.actor_id,
                   t.name AS actor_name, l.source_client, l.trace_id, l.create_time AS created_at
            FROM css_operation_log l
            LEFT JOIN css_teacher t ON t.id = l.actor_id
            LEFT JOIN css_student s ON s.id = l.student_id
            WHERE l.teacher_id = #{teacherId}
              AND l.object_type = #{objectType}
              AND l.object_id IN
              <foreach collection="objectIds" item="objectId" open="(" separator="," close=")">#{objectId}</foreach>
            <if test="action != null and action != ''"> AND l.action = #{action}</if>
            ORDER BY l.create_time ASC, l.id ASC
            </script>
            """)
    List<OperationLogRow> selectRowsByObjectIds(@Param("teacherId") Long teacherId,
                                                @Param("objectType") String objectType,
                                                @Param("objectIds") List<Long> objectIds,
                                                @Param("action") String action);
}
