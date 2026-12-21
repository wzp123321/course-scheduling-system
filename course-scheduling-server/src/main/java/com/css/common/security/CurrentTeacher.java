package com.css.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 注入当前登录教师：{@code @CurrentTeacher LoginTeacher teacher}。
 * 教师身份只来自 JWT，不接受请求参数/请求体中的 teacherId。
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CurrentTeacher {
}
