package com.css.support;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;

/**
 * 部分接口测试只使用固定教师 ID、不创建教师行；鉴权现在要求账号真实存在，因此在生成令牌前补齐夹具。
 */
public final class TestAuthFixtures {

    private TestAuthFixtures() {
    }

    public static void ensureTeacher(TeacherMapper teacherMapper, long teacherId) {
        if (teacherMapper.selectExistingId(teacherId) != null) {
            return;
        }
        Teacher teacher = new Teacher();
        teacher.setId(teacherId);
        teacher.setPhone("199" + String.format("%08d", teacherId));
        teacher.setPasswordHash("x");
        teacher.setName("测试鉴权老师");
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
    }
}
