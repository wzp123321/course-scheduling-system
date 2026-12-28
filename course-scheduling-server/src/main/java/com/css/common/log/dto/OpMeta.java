package com.css.common.log.dto;

import java.util.List;

/**
 * 写操作记录时业务侧传入的附加信息：备注 + 图片附件 ID 列表（详情见 backend-design §2.4）。
 *
 * @param remark        备注（可空，落库前截断到 500 字符）
 * @param attachmentIds 先调用 /api/files/upload 得到的附件 ID（去重后最多 3 个）
 */
public record OpMeta(String remark, List<Long> attachmentIds,
                     String reasonType, String reasonDetail, Long reasonSourceLogId) {

    /** 兼容仅有通用备注/附件的既有调用方。 */
    public OpMeta(String remark, List<Long> attachmentIds) {
        this(remark, attachmentIds, null, null, null);
    }

    /** 空附加信息：无备注、无附件。 */
    public static OpMeta empty() {
        return new OpMeta("", List.of(), null, null, null);
    }
}
