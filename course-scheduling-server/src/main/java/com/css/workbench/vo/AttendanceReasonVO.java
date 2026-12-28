package com.css.workbench.vo;

import com.css.common.log.vo.AttachmentVO;

import java.util.List;

/**
 * 原因展示模型：
 * STRUCTURED=新结构化原因；LEGACY=历史用户原备注（未分类历史说明）；
 * MISSING=应为空但历史无说明；NONE=该结果不需要原因。
 */
public record AttendanceReasonVO(
        String state,
        String type,
        String typeLabel,
        String detail,
        List<AttachmentVO> attachments) {

    public static AttendanceReasonVO none() {
        return new AttendanceReasonVO("NONE", null, null, null, List.of());
    }
}
