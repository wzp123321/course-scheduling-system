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

    /** 教师维度写事务的第一把业务锁（为 null 表示该教师不存在）。 */
    @Select("SELECT id FROM css_teacher WHERE id = #{teacherId} FOR UPDATE")
    Long selectIdForUpdate(@Param("teacherId") Long teacherId);
}
