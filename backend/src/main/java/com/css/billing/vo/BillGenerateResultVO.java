package com.css.billing.vo;

import java.util.List;

/**
 * BillingService.generateForMonth 返回值（backend-design §5.1）。
 * <p>entries 的字段形状与契约 §8.2 保存响应 bills[] 一致，schedule 泳道直接复用。</p>
 */
public record BillGenerateResultVO(List<BillGenerateEntryVO> entries) {

    public static BillGenerateResultVO empty() {
        return new BillGenerateResultVO(List.of());
    }

    /** bills[] 别名，便于排课保存响应直接取用。 */
    public List<BillGenerateEntryVO> bills() {
        return entries == null ? List.of() : entries;
    }
}
