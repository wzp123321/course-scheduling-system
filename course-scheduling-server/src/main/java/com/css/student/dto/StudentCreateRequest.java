package com.css.student.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 新增学生请求体（api-contract.md §5.2）：档案字段 + 分学科收费标准列表 prices。
 * <ul>
 *   <li>name 1–20 字符必填；grade 1–10 字符必填；</li>
 *   <li>gender 为 gender code（MALE/FEMALE/UNKNOWN）或省略（落库空串）；</li>
 *   <li>address ≤60、parentName ≤20、school ≤30、remark ≤100；</li>
 *   <li>parentPhone 非空时须匹配 ^1\d{10}$；</li>
 *   <li>prices 至少 1 条，subjectId 不允许重复（重复 → 40902，含请求内重复）。</li>
 * </ul>
 */
public record StudentCreateRequest(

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
        String remark,

        @NotEmpty(message = "收费标准不能为空")
        List<@NotNull(message = "收费标准项不能为空") @Valid PriceItemRequest> prices
) {
}
