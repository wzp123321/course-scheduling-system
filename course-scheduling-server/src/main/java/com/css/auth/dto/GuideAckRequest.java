package com.css.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 引导已读标记请求体（api-contract.md §2.8 / design.md D2）：
 * scene 仅接受 ADMIN_CHECKLIST / WORKBENCH / MINIAPP，非法值按 40001 参数校验失败返回。
 */
public record GuideAckRequest(

        @NotBlank(message = "scene 不能为空")
        @Pattern(regexp = "ADMIN_CHECKLIST|WORKBENCH|MINIAPP",
                message = "scene 仅支持 ADMIN_CHECKLIST / WORKBENCH / MINIAPP")
        String scene
) {
}
