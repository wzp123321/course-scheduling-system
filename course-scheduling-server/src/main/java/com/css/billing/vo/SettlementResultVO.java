package com.css.billing.vo;

import java.util.List;

/**
 * 月初结算结果（backend-design §5.2 / tasks 6.6）。
 *
 * @param deductionMonth 被结算的折价发生月 YYYY-MM
 * @param scannedCount   扫描到的待入账折价课次数
 * @param createdCount   实际生成的未挂账退款条数
 * @param createdIds     生成的未挂账退款 ID（升序）
 */
public record SettlementResultVO(String deductionMonth, int scannedCount, int createdCount, List<Long> createdIds) {
}
