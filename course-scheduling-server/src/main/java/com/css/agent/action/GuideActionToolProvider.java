package com.css.agent.action;

import com.css.agent.action.payload.GuidePayload;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.policy.AgentArea;
import com.css.agent.policy.AgentGuideRouteRegistry;
import com.css.agent.policy.GuideIntent;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolProvider;
import com.css.agent.tool.AgentToolSchemas;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionVO;
import com.css.agent.vo.AgentGuideLinkVO;
import com.css.agent.vo.AgentGuideVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.billing.service.BillService;
import com.css.billing.service.RefundPendingService;
import com.css.billing.service.RefundService;
import com.css.billing.vo.BillDetailVO;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.service.LessonService;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.css.subject.service.SubjectService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/** 高风险引导工具：只生成 GUIDE_ONLY 站内入口，不产生可执行动作、不写业务表。 */
@Component
public class GuideActionToolProvider implements AgentToolProvider {

    private final AgentActionCreator creator;
    private final AgentActionService actionService;
    private final ObjectMapper objectMapper;
    private final AgentGuideRouteRegistry routeRegistry;
    private final AgentProperties properties;
    private final StudentService studentService;
    private final LessonService lessonService;
    private final BillService billService;
    private final RefundService refundService;
    private final RefundPendingService refundPendingService;
    private final SubjectService subjectService;

    public GuideActionToolProvider(AgentActionCreator creator, AgentActionService actionService,
                                   ObjectMapper objectMapper, AgentGuideRouteRegistry routeRegistry,
                                   AgentProperties properties, StudentService studentService,
                                   LessonService lessonService, BillService billService, RefundService refundService,
                                   RefundPendingService refundPendingService, SubjectService subjectService) {
        this.creator = creator;
        this.actionService = actionService;
        this.objectMapper = objectMapper;
        this.routeRegistry = routeRegistry;
        this.properties = properties;
        this.studentService = studentService;
        this.lessonService = lessonService;
        this.billService = billService;
        this.refundService = refundService;
        this.refundPendingService = refundPendingService;
        this.subjectService = subjectService;
    }

    @Override
    public List<AgentTool> tools() {
        List<AgentTool> list = new ArrayList<>();
        Set<AgentArea> admin = Set.of(AgentArea.ADMIN);
        Set<AgentArea> both = Set.of(AgentArea.ADMIN, AgentArea.WORKBENCH);
        list.add(tool("guide_switch_area", "引导打开目标页面", "生成跨区域站内入口；不能提供任意 URL。",
                AgentToolGroup.GUIDANCE, both, switchSchema(), this::switchArea));
        list.add(tool("guide_student_price_update", "引导修改收费标准", "高风险：仅生成修改已有收费标准的站内入口。",
                AgentToolGroup.GUIDANCE, admin, idSchema("studentId"), (ctx, a) ->
                        studentGuide(ctx, ActionKind.STUDENT_PRICE_UPDATE, GuideIntent.STUDENT_PRICE_UPDATE,
                                requiredLong(a, "studentId"), null, "修改学生收费标准")));
        list.add(studentStateTool(ActionKind.STUDENT_PAUSE, GuideIntent.STUDENT_PAUSE, "guide_student_pause",
                "引导暂停学生", "仅 ACTIVE 学生可暂停", "ACTIVE", "暂停学生"));
        list.add(studentStateTool(ActionKind.STUDENT_RESUME, GuideIntent.STUDENT_RESUME, "guide_student_resume",
                "引导恢复学生", "仅 PAUSED 学生可恢复", "PAUSED", "恢复学生"));
        list.add(studentStateTool(ActionKind.STUDENT_CLOSE, GuideIntent.STUDENT_CLOSE, "guide_student_close",
                "引导学生结课", "仅 ACTIVE 学生可结课", "ACTIVE", "学生结课"));
        list.add(studentStateTool(ActionKind.STUDENT_WITHDRAW, GuideIntent.STUDENT_WITHDRAW, "guide_student_withdraw",
                "引导学生退课", "仅 ACTIVE/PAUSED 学生可退课", "ACTIVE_OR_PAUSED", "学生退课"));
        list.add(studentStateTool(ActionKind.STUDENT_REOPEN, GuideIntent.STUDENT_REOPEN, "guide_student_reopen",
                "引导学生复课", "仅 WITHDRAWN 学生可复课", "WITHDRAWN", "学生复课"));

        list.add(tool("guide_bill_revoke_paid", "引导撤销收费单已收", "高风险：仅已收收费单可撤销收款；只生成站内入口。",
                AgentToolGroup.GUIDANCE, admin, idSchema("billId"), (ctx, a) -> {
                    Long billId = requiredLong(a, "billId");
                    BillDetailVO bill = billService.detail(ctx.getTeacherId(), billId);
                    if (!"PAID".equals(bill.status())) {
                        throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅已收收费单可撤销收款");
                    }
                    return guided(ctx, ActionKind.BILL_REVOKE_PAID, GuideIntent.BILL_REVOKE_PAID, "撤销收费单已收",
                            "收费单 #" + billId + " 当前已收；撤销收款需在管理后台原页面确认。",
                            Map.of("billId", billId), List.of(billId), "BILL", billId,
                            "收费单 #" + billId + " · " + bill.studentName() + " · " + bill.month(), null);
                }));
        list.add(tool("guide_refund_mark_refunded", "引导标记退费已退", "高风险：仅 PENDING_REFUND 退费单可标记已退；只生成站内入口。",
                AgentToolGroup.GUIDANCE, admin, idSchema("refundId"), (ctx, a) -> {
                    Long refundId = requiredLong(a, "refundId");
                    com.css.billing.entity.Refund refund = refundService.assertOwned(ctx.getTeacherId(), refundId);
                    if (!"PENDING_REFUND".equals(refund.getStatus())) {
                        throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅待退费的退费单可标记已退");
                    }
                    return guided(ctx, ActionKind.REFUND_MARK_REFUNDED, GuideIntent.REFUND_MARK_REFUNDED,
                            "标记退费已退", "退费单 #" + refundId + " 待退费；请在管理后台原页面确认并标记已退。",
                            Map.of("refundId", refundId), List.of(refundId), "REFUND", refundId,
                            "退费单 #" + refundId, null);
                }));
        list.add(tool("guide_refund_pending_mark_transferred", "引导标记未挂账退款已转账",
                "高风险：仅 PENDING 未挂账退款可标记已转账；只生成站内入口。", AgentToolGroup.GUIDANCE, admin,
                idSchema("refundPendingId"), (ctx, a) -> {
                    Long id = requiredLong(a, "refundPendingId");
                    com.css.billing.entity.RefundPending pending = refundPendingService.assertOwned(ctx.getTeacherId(), id);
                    if (!"PENDING".equals(pending.getStatus())) {
                        throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅待处理的未挂账退款可标记已转账");
                    }
                    return guided(ctx, ActionKind.REFUND_PENDING_MARK_TRANSFERRED,
                            GuideIntent.REFUND_PENDING_MARK_TRANSFERRED, "标记未挂账退款已转账",
                            "未挂账退款 #" + id + " 待处理；请在管理后台原页面确认并标记已转账。",
                            Map.of("refundPendingId", id), List.of(id), "REFUND_PENDING", id,
                            "未挂账退款 #" + id, null);
                }));

        list.add(tool("guide_batch_finance", "批量收费单引导", "批量资金请求只生成逐张入口，不产生可执行动作。",
                AgentToolGroup.GUIDANCE, admin, batchFinanceSchema(), this::batchFinance));
        list.add(tool("guide_batch_student_status", "批量学生状态引导", "批量学生状态请求只生成逐人入口，不产生可执行动作。",
                AgentToolGroup.GUIDANCE, admin, batchStudentSchema(), this::batchStudents));
        return list;
    }

    private AgentTool studentStateTool(ActionKind kind, GuideIntent intent, String name, String title,
                                       String description, String allowedStatus, String actionLabel) {
        return tool(name, title, description, AgentToolGroup.GUIDANCE, Set.of(AgentArea.ADMIN), idSchema("studentId"),
                (ctx, a) -> {
                    Long id = requiredLong(a, "studentId");
                    StudentDetailVO s = studentService.detail(ctx.getTeacherId(), id);
                    if (!statusAllowed(allowedStatus, s.status())) {
                        throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生当前状态「" + s.statusLabel()
                                + "」不允许" + actionLabel);
                    }
                    return guided(ctx, kind, intent, title.replace("引导", ""),
                            "学生 " + s.name() + "（当前" + s.statusLabel() + "）的" + actionLabel
                                    + "属于高风险操作，请在管理后台原页面确认。",
                            Map.of("studentId", id), List.of(id), "STUDENT", id, s.name(), allowedStatus);
                });
    }

    private static boolean statusAllowed(String allowed, String status) {
        if ("ACTIVE_OR_PAUSED".equals(allowed)) {
            return "ACTIVE".equals(status) || "PAUSED".equals(status);
        }
        return allowed.equals(status);
    }

    // ------------------------------------------------------------------ switch/batch

    private ToolOutcome switchArea(AgentToolContext rawCtx, JsonNode a) {
        AgentToolContext ctx = normalized(rawCtx);
        AgentArea targetArea;
        try {
            targetArea = AgentArea.fromCode(requiredStr(a, "targetArea"));
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("targetArea 必须为 admin 或 workbench");
        }
        if (targetArea == null) {
            throw new IllegalArgumentException("targetArea 必须为 admin 或 workbench");
        }
        if (targetArea == ctx.getArea()) {
            throw new IllegalArgumentException("引导切换区域仅用于跨区域目标，目标区域必须与当前区域不同");
        }
        GuideIntent intent = routeRegistry.parseIntent(requiredStr(a, "intent"));
        if (intent == null) {
            throw new IllegalArgumentException("未知的引导意图");
        }
        if (intent.targetArea() != targetArea) {
            throw new IllegalArgumentException("引导意图与目标区域不匹配");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        for (String key : List.of("studentId", "lessonId", "billId", "refundId", "refundPendingId", "subjectId",
                "month", "date")) {
            if (!has(a, key)) {
                continue;
            }
            if (key.endsWith("Id")) {
                params.put(key, requiredLong(a, key));
            } else {
                params.put(key, requiredStr(a, key));
            }
        }
        // 用当前教师重新校验目标 ID 归属，防止模型猜 ID / 跨区域泄露。
        if (params.containsKey("studentId")) {
            studentService.detail(ctx.getTeacherId(), (Long) params.get("studentId"));
        }
        if (params.containsKey("lessonId")) {
            lessonService.assertOwned(ctx.getTeacherId(), (Long) params.get("lessonId"));
        }
        if (params.containsKey("billId")) {
            billService.detail(ctx.getTeacherId(), (Long) params.get("billId"));
        }
        if (params.containsKey("refundId")) {
            refundService.assertOwned(ctx.getTeacherId(), (Long) params.get("refundId"));
        }
        if (params.containsKey("refundPendingId")) {
            refundPendingService.assertOwned(ctx.getTeacherId(), (Long) params.get("refundPendingId"));
        }
        if (params.containsKey("subjectId")) {
            subjectService.getExistingOrThrow((Long) params.get("subjectId"));
        }
        String targetType = "GUIDE";
        Long targetId = null;
        if (params.get("studentId") instanceof Long id) {
            targetType = "STUDENT";
            targetId = id;
        } else if (params.get("lessonId") instanceof Long id) {
            targetType = "LESSON";
            targetId = id;
        } else if (params.get("billId") instanceof Long id) {
            targetType = "BILL";
            targetId = id;
        } else if (params.get("refundId") instanceof Long id) {
            targetType = "REFUND";
            targetId = id;
        } else if (params.get("refundPendingId") instanceof Long id) {
            targetType = "REFUND_PENDING";
            targetId = id;
        }
        String label = routeRegistry.defaultLabel(intent);
        return guided(ctx, ActionKind.AREA_REDIRECT, intent, "打开目标页面",
                "该操作需要在" + (targetArea == AgentArea.WORKBENCH ? "工作台" : "管理后台") + "原页面完成：" + label,
                params, targetId == null ? List.of() : List.of(targetId), targetType, targetId,
                label, null, true);
    }

    private ToolOutcome batchFinance(AgentToolContext rawCtx, JsonNode a) {
        AgentToolContext ctx = normalized(rawCtx);
        String operation = requiredStr(a, "operation");
        if (!"BILL_MARK_PAID".equals(operation) && !"BILL_REVOKE_PAID".equals(operation)) {
            throw new IllegalArgumentException("operation 非法");
        }
        List<Long> ids = longList(a, "billIds");
        GuideIntent intent = "BILL_MARK_PAID".equals(operation) ? GuideIntent.BILL_MARK_PAID
                : GuideIntent.BILL_REVOKE_PAID;
        for (Long id : ids) {
            BillDetailVO bill = billService.detail(ctx.getTeacherId(), id);
            boolean ok = "BILL_MARK_PAID".equals(operation) ? "UNPAID".equals(bill.status())
                    : "PAID".equals(bill.status());
            if (!ok) {
                throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "收费单 #" + id + " 当前状态不允许该操作");
            }
        }
        int max = Math.max(1, properties.getMaxGuideLinks());
        List<AgentGuideLinkVO> links = new ArrayList<>();
        for (int i = 0; i < Math.min(ids.size(), max); i++) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("billId", ids.get(i));
            links.add(link(intent, params));
        }
        List<String> warnings = new ArrayList<>();
        if (ids.size() > max) {
            warnings.add("共 " + ids.size() + " 张收费单，仅生成前 " + max + " 条站内入口；请缩小范围后重新发起");
        }
        Map<String, Object> payloadParams = new LinkedHashMap<>();
        payloadParams.put("operation", operation);
        payloadParams.put("billIds", ids);
        PreviewAndPayload pp = buildPreview(ctx, ActionKind.BATCH_BILLS, "批量收费单引导",
                "批量操作仅生成 " + ids.size() + " 张收费单的站内入口，不会直接写入任何收费单", "BATCH_BILLS",
                null, "批量收费单（" + ids.size() + " 张）", links, warnings, ids);
        return persist(ctx, ActionKind.BATCH_BILLS, intent.code(), payloadParams, ids, pp);
    }

    private ToolOutcome batchStudents(AgentToolContext rawCtx, JsonNode a) {
        AgentToolContext ctx = normalized(rawCtx);
        String operation = requiredStr(a, "operation");
        Map<String, String> allowed = new LinkedHashMap<>();
        allowed.put("PAUSE", "ACTIVE");
        allowed.put("RESUME", "PAUSED");
        allowed.put("CLOSE", "ACTIVE");
        allowed.put("WITHDRAW", "ACTIVE_OR_PAUSED");
        allowed.put("REOPEN", "WITHDRAWN");
        if (!allowed.containsKey(operation)) {
            throw new IllegalArgumentException("operation 非法");
        }
        List<Long> ids = longList(a, "studentIds");
        for (Long id : ids) {
            StudentDetailVO s = studentService.detail(ctx.getTeacherId(), id);
            if (!statusAllowed(allowed.get(operation), s.status())) {
                throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生 #" + id + " 当前状态不允许该操作");
            }
        }
        GuideIntent intent = GuideIntent.valueOf("STUDENT_" + operation);
        int max = Math.max(1, properties.getMaxGuideLinks());
        List<AgentGuideLinkVO> links = new ArrayList<>();
        for (int i = 0; i < Math.min(ids.size(), max); i++) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("studentId", ids.get(i));
            links.add(link(intent, params));
        }
        List<String> warnings = new ArrayList<>();
        if (ids.size() > max) {
            warnings.add("共 " + ids.size() + " 名学生，仅生成前 " + max + " 条站内入口；请缩小范围后重新发起");
        }
        Map<String, Object> payloadParams = new LinkedHashMap<>();
        payloadParams.put("operation", operation);
        payloadParams.put("studentIds", ids);
        PreviewAndPayload pp = buildPreview(ctx, ActionKind.BATCH_STUDENTS, "批量学生状态引导",
                "批量操作仅生成 " + ids.size() + " 名学生的站内入口，不会直接改变任何学生状态", "BATCH_STUDENTS",
                null, "批量学生（" + ids.size() + " 人）", links, warnings, ids);
        return persist(ctx, ActionKind.BATCH_STUDENTS, intent.code(), payloadParams, ids, pp);
    }

    // ------------------------------------------------------------------ common guided creation

    private record PreviewAndPayload(AgentActionPreviewVO preview, String summary, Map<String, Object> params) {
    }

    private ToolOutcome studentGuide(AgentToolContext ctx, ActionKind kind, GuideIntent intent, Long id,
                                     String ignored, String actionLabel) {
        StudentDetailVO s = studentService.detail(ctx.getTeacherId(), id);
        return guided(ctx, kind, intent, actionLabel,
                "学生 " + s.name() + "（当前" + s.statusLabel() + "）的" + actionLabel
                        + "属于高风险操作，请在管理后台原页面确认。",
                Map.of("studentId", id), List.of(id), "STUDENT", id, s.name(), null);
    }

    private ToolOutcome guided(AgentToolContext rawCtx, ActionKind kind, GuideIntent intent, String title,
                               String summary, Map<String, Object> params, List<Long> objectIds,
                               String targetType, Long targetId, String targetLabel, String unused) {
        return guided(rawCtx, kind, intent, title, summary, params, objectIds, targetType, targetId, targetLabel,
                unused, false);
    }

    private ToolOutcome guided(AgentToolContext rawCtx, ActionKind kind, GuideIntent intent, String title,
                               String summary, Map<String, Object> params, List<Long> objectIds,
                               String targetType, Long targetId, String targetLabel, String unused,
                               boolean switchArea) {
        AgentToolContext ctx = normalized(rawCtx);
        AgentGuideLinkVO link = link(intent, params);
        AgentActionPreviewVO preview = buildPreview(ctx, kind, title, summary, targetType, targetId, targetLabel,
                List.of(link), new ArrayList<>(), objectIds).preview();
        return persist(ctx, kind, intent.code(), new LinkedHashMap<>(params), objectIds,
                new PreviewAndPayload(preview, summary, new LinkedHashMap<>(params)));
    }

    private PreviewAndPayload buildPreview(AgentToolContext ctx, ActionKind kind, String title, String summary,
                                           String targetType, Long targetId, String targetLabel,
                                           List<AgentGuideLinkVO> links, List<String> warnings, List<Long> objectIds) {
        List<AgentImpactVO> impacts = new ArrayList<>();
        impacts.add(AgentImpactVO.builder().type("GUIDE").label("仅引导，不直接执行")
                .description("不会直接写入业务数据；需在目标页面由用户确认完成").count(links.size()).build());
        AgentGuideVO guide = AgentGuideVO.builder().summary(summary).links(links).build();
        AgentActionPreviewVO preview = AgentActionPreviewVO.builder().title(title).summary(summary)
                .targetType(targetType).targetId(targetId).targetLabel(targetLabel).changes(new ArrayList<>())
                .impacts(impacts).warnings(new ArrayList<>(warnings)).guide(guide).build();
        return new PreviewAndPayload(preview, summary, new LinkedHashMap<>());
    }

    private ToolOutcome persist(AgentToolContext ctx, ActionKind kind, String intentCode, Map<String, Object> params,
                                List<Long> objectIds, PreviewAndPayload pp) {
        GuidePayload payload = new GuidePayload(intentCode, params, objectIds, pp.summary());
        AgentAction action = creator.createGuided(ctx, kind, payload, pp.preview());
        AgentActionVO vo = actionService.toVO(action);
        JsonNode node = objectMapper.valueToTree(vo);
        if (node instanceof ObjectNode object) {
            object.put("actionId", action.getId());
        }
        return ToolOutcome.success(node);
    }

    private AgentGuideLinkVO link(GuideIntent intent, Map<String, Object> params) {
        return AgentGuideLinkVO.fromRegistryLink(routeRegistry.buildLink(intent, params));
    }

    private AgentToolContext normalized(AgentToolContext ctx) {
        LocalDateTime now = ctx.getNow() == null ? DateTimeUtil.now() : ctx.getNow();
        LocalDate today = ctx.getToday() == null ? now.toLocalDate() : ctx.getToday();
        return AgentToolContext.builder().runId(ctx.getRunId()).conversationId(ctx.getConversationId())
                .teacherId(ctx.getTeacherId()).area(ctx.getArea()).today(today).now(now).step(ctx.getStep())
                .pageContext(ctx.getPageContext()).activeCandidates(ctx.getActiveCandidates()).build();
    }

    // ------------------------------------------------------------------ argument helpers

    private static boolean has(JsonNode n, String field) {
        return n != null && n.has(field) && !n.get(field).isNull();
    }

    private static String requiredStr(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || !v.isTextual()) {
            throw new IllegalArgumentException(field + " 必须为字符串");
        }
        return v.textValue();
    }

    private static Long requiredLong(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || !v.isIntegralNumber()) {
            throw new IllegalArgumentException(field + " 必须为整数");
        }
        return v.asLong();
    }

    private static List<Long> longList(JsonNode a, String field) {
        JsonNode n = a.get(field);
        if (n == null || !n.isArray()) {
            throw new IllegalArgumentException(field + " 必须为数组");
        }
        List<Long> list = new ArrayList<>();
        for (JsonNode x : n) {
            if (!x.isIntegralNumber()) {
                throw new IllegalArgumentException(field + " 项必须为整数 ID");
            }
            list.add(x.asLong());
        }
        return list;
    }

    // ------------------------------------------------------------------ schemas

    private static class P extends ObjectNode {
        P() {
            super(JsonNodeFactory.instance);
        }

        @Override
        public P set(String name, JsonNode value) {
            super.set(name, value);
            return this;
        }
    }

    private static P props() {
        return new P();
    }

    private static ObjectNode schema(ObjectNode p, String... required) {
        return AgentToolSchemas.schema(p, required);
    }

    private static ObjectNode idSchema(String field) {
        return schema(props().set(field, AgentToolSchemas.id()), field);
    }

    private static ObjectNode switchSchema() {
        List<String> intents = new ArrayList<>();
        for (GuideIntent intent : GuideIntent.values()) {
            intents.add(intent.name());
        }
        ObjectNode p = props().set("targetArea", AgentToolSchemas.enumeration("admin", "workbench"))
                .set("intent", AgentToolSchemas.enumeration(intents.toArray(new String[0])))
                .set("studentId", AgentToolSchemas.id()).set("lessonId", AgentToolSchemas.id())
                .set("billId", AgentToolSchemas.id()).set("refundId", AgentToolSchemas.id())
                .set("refundPendingId", AgentToolSchemas.id()).set("subjectId", AgentToolSchemas.id())
                .set("month", AgentToolSchemas.month()).set("date", AgentToolSchemas.date());
        return schema(p, "targetArea", "intent");
    }

    private static ObjectNode batchFinanceSchema() {
        return schema(props().set("operation", AgentToolSchemas.enumeration("BILL_MARK_PAID", "BILL_REVOKE_PAID"))
                .set("billIds", AgentToolSchemas.array(AgentToolSchemas.id(), 1, 100)), "operation", "billIds");
    }

    private static ObjectNode batchStudentSchema() {
        return schema(props().set("operation",
                        AgentToolSchemas.enumeration("PAUSE", "RESUME", "CLOSE", "WITHDRAW", "REOPEN"))
                .set("studentIds", AgentToolSchemas.array(AgentToolSchemas.id(), 1, 100)), "operation", "studentIds");
    }

    private static AgentTool tool(String name, String title, String description, AgentToolGroup group,
                                  Set<AgentArea> areas, ObjectNode schema,
                                  BiFunction<AgentToolContext, JsonNode, ToolOutcome> handler) {
        return new AgentTool(name, title, description, group, ToolType.GUIDE, areas, schema, handler);
    }
}
