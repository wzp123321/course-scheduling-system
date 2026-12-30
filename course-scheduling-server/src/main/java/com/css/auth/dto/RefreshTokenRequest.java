package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** POST /api/auth/refresh 请求体：携带已过期的 JWT，验签与账号状态通过后换发新令牌。 */
public record RefreshTokenRequest(
        @NotBlank(message = "token 不能为空")
        @Size(max = 2048, message = "token 过长")
        String token) {
}
