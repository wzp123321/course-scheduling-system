package com.css.student.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.student.entity.Student;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * student 表 Mapper。
 */
@Mapper
public interface StudentMapper extends BaseMapper<Student> {

    /** 锁定学生主键行（学生可同时属于多位教师，学生行锁是教师锁之外的必要第二层）。 */
    @Select("SELECT *, create_time AS created_at, update_time AS updated_at FROM css_student "
            + "WHERE id = #{studentId} FOR UPDATE")
    Student selectForUpdate(@Param("studentId") Long studentId);
}
