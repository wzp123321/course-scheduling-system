package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录请求体（api-contract.md §2.2）：phone、password 均必填。
 */
public record LoginRequest(

        @NotBlank(message = "手机号不能为空")
        String phone,

        @NotBlank(message = "密码不能为空")
        @Size(max = 20, message = "密码不能超过 20 个字符")
        String password
) {
}
