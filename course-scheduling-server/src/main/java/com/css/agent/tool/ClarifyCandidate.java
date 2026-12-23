package com.css.agent.tool;

/**
 * 澄清候选（由服务端只读工具生成，禁止包含完整电话/地址等敏感信息）。
 *
 * @param type  对象类型：STUDENT / LESSON / BILL / REFUND / REFUND_PENDING
 * @param id    对象 ID
 * @param label 区分用短标签（不含敏感原文）
 * @param hint  补充提示（可为空）
 */
public record ClarifyCandidate(String type, Long id, String label, String hint) {
}
