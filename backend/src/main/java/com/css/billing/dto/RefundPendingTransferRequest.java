package com.css.billing.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 未挂账退款标记已转账请求体（api-contract.md §11.2），请求体可为空。
 */
public record RefundPendingTransferRequest(
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds) {

    public static RefundPendingTransferRequest empty() {
        return new RefundPendingTransferRequest("", List.of());
    }

    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds);
    }
}
