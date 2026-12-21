package com.css.student.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 编辑学生档案请求体（api-contract.md §5.3）：字段同 §5.2 的档案字段（name/grade 必填）。
 * 不含 prices（由改单价接口维护）与 status（由学生状态操作维护）；未知字段忽略。
 */
public record StudentUpdateRequest(

        @NotBlank(message = "学生姓名不能为空")
        @Size(min = 1, max = 20, message = "学生姓名长度须为 1–20 个字符")
        String name,

        @Pattern(regexp = "^$|^(MALE|FEMALE|UNKNOWN)$", message = "性别取值非法")
        String gender,

        @NotBlank(message = "年级不能为空")
        @Size(min = 1, max = 10, message = "年级长度须为 1–10 个字符")
        String grade,

        @Size(max = 60, message = "家庭住址不能超过 60 个字符")
        String address,

        @Size(max = 20, message = "家长联系人不能超过 20 个字符")
        String parentName,

        @Pattern(regexp = "^$|^1\\d{10}$", message = "家长电话格式不正确，须为 1 开头的 11 位手机号")
        String parentPhone,

        @Size(max = 30, message = "就读学校不能超过 30 个字符")
        String school,

        @Size(max = 100, message = "备注不能超过 100 个字符")
        String remark
) {
}
