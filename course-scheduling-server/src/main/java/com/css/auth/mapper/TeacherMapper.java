package com.css.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.auth.entity.Teacher;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * teacher 表 Mapper。
 */
@Mapper
public interface TeacherMapper extends BaseMapper<Teacher> {

    /** JWT 鉴权时确认令牌对应的教师账号仍然存在（仅返回主键，避免读取密码哈希）。 */
    @Select("SELECT id FROM css_teacher WHERE id = #{teacherId}")
    Long selectExistingId(@Param("teacherId") Long teacherId);

    /** 教师维度写事务的第一把业务锁（为 null 表示该教师不存在）。 */
    @Select("SELECT id FROM css_teacher WHERE id = #{teacherId} FOR UPDATE")
    Long selectIdForUpdate(@Param("teacherId") Long teacherId);
}
