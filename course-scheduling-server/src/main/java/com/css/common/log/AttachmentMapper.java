package com.css.common.log;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.common.log.entity.Attachment;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * attachment 表 Mapper。
 */
@Mapper
public interface AttachmentMapper extends BaseMapper<Attachment> {

    /**
     * 绑定附件到操作记录：仅更新「属于该教师且尚未绑定」的附件。
     * <p>SQL: UPDATE css_attachment SET log_id=#{logId} WHERE id IN (...) AND teacher_id=#{teacherId} AND log_id IS NULL</p>
     * 调用方比较影响行数与去重后的 id 数：不相等说明存在不存在/非本人/已绑定的附件 → 40401 并回滚外层事务。
     *
     * @return 实际绑定成功的行数
     */
    @Update("""
            <script>
            UPDATE css_attachment
            SET log_id = #{logId}
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
              AND teacher_id = #{teacherId}
              AND log_id IS NULL
            </script>
            """)
    int bindToLog(@Param("logId") Long logId,
                  @Param("teacherId") Long teacherId,
                  @Param("ids") List<Long> ids);

    /**
     * 按操作记录 ID 批量查询已绑定附件（调用方保证 logIds 非空），按 id 升序。
     */
    @Select("""
            <script>
            SELECT id, teacher_id, log_id, url, original_name, content_type, size_bytes, create_time AS created_at
            FROM css_attachment
            WHERE log_id IN
            <foreach collection="logIds" item="logId" open="(" separator="," close=")">#{logId}</foreach>
            ORDER BY id ASC
            </script>
            """)
    List<Attachment> selectByLogIds(@Param("logIds") List<Long> logIds);
}
