package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改密码请求体（api-contract.md §2.5）：
 * oldPassword 必填；newPassword 必填 8–20 位，且不得与 oldPassword 相同（同一性由服务层校验 → 40001）。
 */
public record ChangePasswordRequest(

        @NotBlank(message = "原密码不能为空")
        String oldPassword,

        @NotBlank(message = "新密码不能为空")
        @Size(min = 8, max = 20, message = "新密码长度须为 8-20 位")
        String newPassword
) {
}
