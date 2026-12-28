package com.css.student.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 学生状态操作请求体（api-contract.md §5.6）：close / pause / resume / withdraw 共用。
 * 备注与图片附件均可选，仅绑定主对象（学生）那条操作记录。
 */
public record StudentStateRequest(

        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,

        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds,
        String reasonType,
        String reasonDetail) {

    /** 兼容不需要结构化原因的既有构造调用（close/resume/withdraw 等）。 */
    public StudentStateRequest(String remark, List<Long> attachmentIds) {
        this(remark, attachmentIds, null, null);
    }

    /** 转操作记录附加信息（remark 缺省空串、附件缺省空列表）。 */
    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark,
                attachmentIds == null ? List.of() : attachmentIds);
    }

    /** 仅暂停使用：结构化原因必填，暂停主记录保存原因与附件。 */
    public OpMeta toPauseMeta() {
        return new OpMeta(remark == null ? "" : remark,
                attachmentIds == null ? List.of() : attachmentIds,
                reasonType, reasonDetail, null);
    }

    /** 请求体缺省（无备注/无附件）时的空实例。 */
    public static StudentStateRequest empty() {
        return new StudentStateRequest("", List.of(), null, null);
    }
}
