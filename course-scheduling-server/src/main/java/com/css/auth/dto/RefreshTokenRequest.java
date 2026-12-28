package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/auth/refresh 请求体：携带已过期的 JWT，验签与账号状态通过后换发新令牌。 */
public record RefreshTokenRequest(@NotBlank(message = "token 不能为空") String token) {
}
