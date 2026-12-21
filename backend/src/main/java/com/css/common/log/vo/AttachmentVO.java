package com.css.common.log.vo;

/**
 * 操作记录中的图片附件（api-contract.md §1.6）。
 *
 * @param id  附件 ID
 * @param url 相对访问路径，如 /uploads/2026/12/5e1c...png
 */
public record AttachmentVO(Long id, String url) {
}
