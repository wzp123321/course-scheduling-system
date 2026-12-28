package com.css.common.security;

/**
 * 当前登录教师（JWT 载荷 sub=teacherId、phone、tv=tokenVersion）。
 */
public record LoginTeacher(Long id, String phone, int tokenVersion) {

    public LoginTeacher(Long id, String phone) {
        this(id, phone, 0);
    }
}
