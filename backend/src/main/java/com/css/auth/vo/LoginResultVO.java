package com.css.auth.vo;

/**
 * 注册 / 登录响应 data（api-contract.md §2.1、§2.2）：{ token, teacher }。
 */
public record LoginResultVO(
        String token,
        TeacherVO teacher
) {
}
