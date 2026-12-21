package com.css.common.security;

/**
 * 当前登录教师（JWT 载荷 sub=teacherId、phone）。
 */
public record LoginTeacher(Long id, String phone) {
}
