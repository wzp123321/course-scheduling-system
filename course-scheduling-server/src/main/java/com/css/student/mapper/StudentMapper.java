package com.css.student.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.student.entity.Student;
import org.apache.ibatis.annotations.Mapper;

/**
 * student 表 Mapper。
 */
@Mapper
public interface StudentMapper extends BaseMapper<Student> {
}
