package com.css.common.file.vo;

/**
 * 图片上传结果（api-contract.md §12.1）。
 *
 * @param id           附件 ID（写操作记录时放入 attachmentIds）
 * @param url          相对访问路径，如 /uploads/2026/12/5e1c...png
 * @param originalName 原始文件名（仅用于展示）
 * @param sizeBytes    文件大小（字节）
 */
public record UploadResultVO(Long id, String url, String originalName, Long sizeBytes) {
}
