package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 注册请求体（api-contract.md §2.1）：
 * phone 11 位手机号（^1\d{10}$）、password 8–20 位、name/city 可空且 ≤20 字符。
 */
public record RegisterRequest(

        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = "^1\\d{10}$", message = "手机号格式不正确，须为 11 位且以 1 开头")
        String phone,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 20, message = "密码长度须为 8-20 位")
        String password,

        @Size(max = 20, message = "姓名不能超过 20 个字符")
        String name,

        @Size(max = 20, message = "城市不能超过 20 个字符")
        String city
) {
}
