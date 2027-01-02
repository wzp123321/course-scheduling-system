package com.css.auth.service;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.common.security.TeacherAuthLookup;
import org.springframework.stereotype.Component;

/** TeacherAuthLookup 的 auth 包实现，隔离 common 与教师表的直接依赖。 */
@Component
public class TeacherAuthLookupImpl implements TeacherAuthLookup {

    private final TeacherMapper teacherMapper;

    public TeacherAuthLookupImpl(TeacherMapper teacherMapper) {
        this.teacherMapper = teacherMapper;
    }

    @Override
    public AuthTeacherSnapshot findById(Long teacherId) {
        Teacher teacher = teacherMapper.selectById(teacherId);
        return teacher == null ? null
                : new AuthTeacherSnapshot(teacher.getTokenVersion(), teacher.getDeletedAt());
    }

    @Override
    public void lockForUpdate(Long teacherId) {
        teacherMapper.selectIdForUpdate(teacherId);
    }
}
