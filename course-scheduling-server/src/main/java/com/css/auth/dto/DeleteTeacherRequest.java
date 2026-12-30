package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 注销教师账号请求体：需校验登录密码，防止误操作或他人操作已登录会话。
 */
public record DeleteTeacherRequest(

        @NotBlank(message = "密码不能为空")
        @Size(max = 20, message = "密码不能超过 20 个字符")
        String password
) {
}
