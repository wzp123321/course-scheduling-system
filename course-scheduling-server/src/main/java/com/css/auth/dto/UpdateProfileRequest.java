package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 保存画像请求体（api-contract.md §2.4）：name、city 必填 1–20 字符。
 */
public record UpdateProfileRequest(

        @NotBlank(message = "姓名不能为空")
        @Size(max = 20, message = "姓名不能超过 20 个字符")
        String name,

        @NotBlank(message = "城市不能为空")
        @Size(max = 20, message = "城市不能超过 20 个字符")
        String city
) {
}
