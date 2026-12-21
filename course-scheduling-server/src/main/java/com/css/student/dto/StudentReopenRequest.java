package com.css.student.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 复课请求体（api-contract.md §5.6 reopen）：按复课当天各学科单价重新建档收费。
 *
 * @param prices        至少 1 条 {subjectId, unitPrice}，逐学科 upsert 学生单价并新建 round+1 课程
 * @param remark        备注（≤500）
 * @param attachmentIds 图片附件 ID（≤3）
 */
public record StudentReopenRequest(

        @Valid
        @NotEmpty(message = "收费标准不能为空")
        List<PriceItemRequest> prices,

        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,

        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds) {

    /** 转操作记录附加信息（remark 缺省空串、附件缺省空列表）。 */
    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark,
                attachmentIds == null ? List.of() : attachmentIds);
    }
}
