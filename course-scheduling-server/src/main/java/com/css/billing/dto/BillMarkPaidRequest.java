package com.css.billing.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * 标记已收请求体（api-contract.md §9.3）。
 */
public record BillMarkPaidRequest(
        @NotNull(message = "收款日期不能为空") LocalDate paidDate,
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds) {

    /** 转操作记录附加信息。 */
    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds);
    }
}
