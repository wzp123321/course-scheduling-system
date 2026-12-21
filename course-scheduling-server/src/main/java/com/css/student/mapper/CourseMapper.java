package com.css.student.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.student.entity.Course;
import org.apache.ibatis.annotations.Mapper;

/**
 * course 表 Mapper。
 */
@Mapper
public interface CourseMapper extends BaseMapper<Course> {
}
