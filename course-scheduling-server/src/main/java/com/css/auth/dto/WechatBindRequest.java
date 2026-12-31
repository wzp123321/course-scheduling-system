package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 小程序微信绑定请求体（api-contract.md §2.2b）：
 * code 为 wx.login 拿到的临时登录凭证，phone / password 复用 Web 端账号密码口径。
 */
public record WechatBindRequest(

        @NotBlank(message = "微信授权凭证不能为空")
        @Size(max = 128, message = "微信授权凭证不合法")
        String code,

        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = "^1\\d{10}$", message = "手机号格式不正确，须为 11 位且以 1 开头")
        String phone,

        @NotBlank(message = "密码不能为空")
        @Size(max = 20, message = "密码不能超过 20 个字符")
        String password
) {
}
