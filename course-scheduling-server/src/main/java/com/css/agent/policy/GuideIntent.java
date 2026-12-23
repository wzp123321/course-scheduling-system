package com.css.agent.policy;

import java.util.List;
import java.util.Set;

/**
 * 引导意图（design-detail 6.5）：稳定的 intent → 站内路由映射。
 * <p>route 与 query 均由服务端 {@link AgentGuideRouteRegistry} 生成，模型不能提供任意 URL。</p>
 */
public enum GuideIntent {

    STUDENT_CREATE(AgentArea.ADMIN, "/admin/students", "create", List.of(), Set.of()),
    STUDENT_EDIT(AgentArea.ADMIN, "/admin/students", "edit", List.of("studentId"), Set.of()),
    STUDENT_PRICE_UPDATE(AgentArea.ADMIN, "/admin/students", "price", List.of("studentId"), Set.of()),
    STUDENT_PAUSE(AgentArea.ADMIN, "/admin/students", "pause", List.of("studentId"), Set.of()),
    STUDENT_RESUME(AgentArea.ADMIN, "/admin/students", "resume", List.of("studentId"), Set.of()),
    STUDENT_CLOSE(AgentArea.ADMIN, "/admin/students", "close", List.of("studentId"), Set.of()),
    STUDENT_WITHDRAW(AgentArea.ADMIN, "/admin/students", "withdraw", List.of("studentId"), Set.of()),
    STUDENT_REOPEN(AgentArea.ADMIN, "/admin/students", "reopen", List.of("studentId"), Set.of()),
    SCHEDULE_EDIT(AgentArea.ADMIN, "/admin/schedule", "schedule", List.of(), Set.of("subjectId", "month")),
    SLOT_MANAGE(AgentArea.ADMIN, "/admin/slots", "slots", List.of(), Set.of()),
    LESSON_CORRECT(AgentArea.ADMIN, "/admin/lessons", "correct", List.of("lessonId"), Set.of()),
    LESSON_NOTE(AgentArea.ADMIN, "/admin/lessons", "note", List.of("lessonId"), Set.of()),
    BILLING(AgentArea.ADMIN, "/admin/bills", "list", List.of(), Set.of("billId", "studentId", "month")),
    BILL_MARK_PAID(AgentArea.ADMIN, "/admin/bills", "mark-paid", List.of("billId"), Set.of()),
    BILL_REVOKE_PAID(AgentArea.ADMIN, "/admin/bills", "revoke-paid", List.of("billId"), Set.of()),
    REFUND_LIST(AgentArea.ADMIN, "/admin/refunds", "list", List.of(), Set.of("refundId", "refundPendingId", "studentId")),
    REFUND_MARK_REFUNDED(AgentArea.ADMIN, "/admin/refunds", "mark-refunded", List.of("refundId"), Set.of()),
    REFUND_PENDING_MARK_TRANSFERRED(AgentArea.ADMIN, "/admin/refunds", "mark-transferred", List.of("refundPendingId"), Set.of()),
    LESSON_DAILY(AgentArea.WORKBENCH, "/workbench", "daily", List.of("lessonId"), Set.of("date"));

    private final AgentArea targetArea;
    private final String route;
    private final String queryIntentValue;
    private final List<String> requiredParams;
    private final Set<String> optionalParams;

    GuideIntent(AgentArea targetArea, String route, String queryIntentValue,
                List<String> requiredParams, Set<String> optionalParams) {
        this.targetArea = targetArea;
        this.route = route;
        this.queryIntentValue = queryIntentValue;
        this.requiredParams = requiredParams;
        this.optionalParams = optionalParams;
    }

    public String code() {
        return name();
    }

    public AgentArea targetArea() {
        return targetArea;
    }

    public String route() {
        return route;
    }

    public String queryIntentValue() {
        return queryIntentValue;
    }

    public List<String> requiredParams() {
        return requiredParams;
    }

    public Set<String> optionalParams() {
        return optionalParams;
    }

    public static GuideIntent fromCode(String code) {
        if (code != null) {
            for (GuideIntent value : values()) {
                if (value.name().equals(code)) {
                    return value;
                }
            }
        }
        return null;
    }
}
