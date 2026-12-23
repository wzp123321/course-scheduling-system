package com.css.agent.tool.read;

import com.css.agent.policy.AgentDataEgressPolicy;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolProvider;
import com.css.agent.tool.AgentToolSchemas;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.billing.dto.BillQuery;
import com.css.billing.dto.RefundPendingQuery;
import com.css.billing.dto.RefundQuery;
import com.css.billing.service.BillService;
import com.css.billing.service.RefundPendingService;
import com.css.billing.service.RefundService;
import com.css.billing.vo.BillDetailVO;
import com.css.billing.vo.BillListItemVO;
import com.css.billing.vo.RefundDetailVO;
import com.css.billing.vo.RefundListItemVO;
import com.css.billing.vo.RefundPendingVO;
import com.css.common.web.PageResult;
import com.css.dashboard.service.DashboardService;
import com.css.dashboard.vo.DashboardStatsVO;
import com.css.student.service.StudentService;
import com.css.workbench.service.WorkbenchService;
import com.css.workbench.vo.WorkbenchLessonVO;
import com.css.workbench.vo.WorkbenchOverviewVO;
import com.css.workbench.vo.WorkbenchStatsVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * 账务与经营只读工具（tasks 3.4）：收费单列表/详情及明细、退费单列表/详情、未挂账退款、实际收入/看板、工作台概览。
 * 金额全部取既有 Service 计算字段（单位：分），不自行计算/改写金额口径。
 */
@Component
public class FinanceReadToolProvider extends ReadToolSupport implements AgentToolProvider {

    private static final Set<com.css.agent.policy.AgentArea> BOTH = Set.of(
            com.css.agent.policy.AgentArea.ADMIN, com.css.agent.policy.AgentArea.WORKBENCH);

    private final BillService billService;
    private final RefundService refundService;
    private final RefundPendingService refundPendingService;
    private final DashboardService dashboardService;
    private final WorkbenchService workbenchService;
    private final StudentService studentService;

    public FinanceReadToolProvider(BillService billService, RefundService refundService,
                                   RefundPendingService refundPendingService, DashboardService dashboardService,
                                   WorkbenchService workbenchService, StudentService studentService,
                                   ObjectMapper objectMapper, AgentDataEgressPolicy egressPolicy) {
        super(objectMapper, egressPolicy);
        this.billService = billService;
        this.refundService = refundService;
        this.refundPendingService = refundPendingService;
        this.dashboardService = dashboardService;
        this.workbenchService = workbenchService;
        this.studentService = studentService;
    }

    @Override
    public List<AgentTool> tools() {
        return List.of(
                tool("bill_list", "查询收费单列表",
                        "按月份/学生/状态/学生姓名关键字分页查询当前教师收费单；返回明细与扣减，金额单位分，未收与已收以 status 区分。",
                        AgentToolGroup.FINANCE, billListSchema(), this::billList),
                tool("bill_get", "查看收费单详情",
                        "按收费单 ID 返回当前教师收费单详情、明细/扣减与操作记录（不含备注原文）；金额以服务端字段为准。",
                        AgentToolGroup.FINANCE, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "billId", AgentToolSchemas.id()), "billId"), this::billGet),
                tool("refund_list", "查询退费单列表",
                        "按状态/学生分页查询当前教师退费单（含退费明细）；金额单位分。",
                        AgentToolGroup.FINANCE, refundListSchema(), this::refundList),
                tool("refund_get", "查看退费单详情",
                        "按退费单 ID 返回当前教师退费单详情、退费明细与操作记录（不含备注原文）。",
                        AgentToolGroup.FINANCE, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "refundId", AgentToolSchemas.id()), "refundId"), this::refundGet),
                tool("refund_pending_list", "查询未挂账退款",
                        "按状态/学生分页查询当前教师未挂账退款待办（金额单位分）；默认返回全部状态。",
                        AgentToolGroup.FINANCE, refundPendingSchema(), this::refundPendingList),
                tool("finance_summary", "查看实际收入与看板",
                        "返回指定月份（默认当月）看板：实际收入（本月已收收费单口径，分）、排课/完成节数、在读学生数；强制带期间与口径。",
                        AgentToolGroup.FINANCE, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "month", AgentToolSchemas.month())), this::financeSummary),
                tool("workbench_overview", "查看工作台概览",
                        "返回指定日期/月份的工作台指标、当日课次（含可操作标记）与待办未挂账退款（不含备注原文）。",
                        AgentToolGroup.FINANCE, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(props(), "date", AgentToolSchemas.date()),
                                        "month", AgentToolSchemas.month())),
                        this::workbenchOverview)
        );
    }

    private static ObjectNode props() {
        return obj();
    }

    private static ObjectNode billListSchema() {
        ObjectNode props = obj();
        props.set("month", AgentToolSchemas.month());
        props.set("studentId", AgentToolSchemas.id());
        props.set("status", AgentToolSchemas.enumeration("UNPAID", "PAID", "CANCELLED"));
        props.set("keyword", AgentToolSchemas.string(1, 20));
        props.set("page", AgentToolSchemas.page());
        props.set("size", AgentToolSchemas.size());
        return AgentToolSchemas.schema(props);
    }

    private static ObjectNode refundListSchema() {
        ObjectNode props = obj();
        props.set("status", AgentToolSchemas.enumeration("PENDING_REFUND", "REFUNDED"));
        props.set("studentId", AgentToolSchemas.id());
        props.set("page", AgentToolSchemas.page());
        props.set("size", AgentToolSchemas.size());
        return AgentToolSchemas.schema(props);
    }

    private static ObjectNode refundPendingSchema() {
        ObjectNode props = obj();
        props.set("status", AgentToolSchemas.enumeration("PENDING", "PROCESSED"));
        props.set("studentId", AgentToolSchemas.id());
        props.set("page", AgentToolSchemas.page());
        props.set("size", AgentToolSchemas.size());
        return AgentToolSchemas.schema(props);
    }

    private static AgentTool tool(String name, String title, String description, AgentToolGroup group,
                                  ObjectNode schema, BiFunction<AgentToolContext, JsonNode, ToolOutcome> handler) {
        return new AgentTool(name, title, description, group, ToolType.READ_ONLY, BOTH, schema, handler);
    }

    private void assertStudentOwned(AgentToolContext ctx, Long studentId) {
        if (studentId != null) {
            studentService.assertOwned(ctx.getTeacherId(), studentId);
        }
    }

    // ------------------------------------------------------------------ handlers

    private ToolOutcome billList(AgentToolContext ctx, JsonNode args) {
        String month = textArg(args, "month");
        if (month != null) {
            requireMonth(month, "month");
        }
        Long studentId = longArg(args, "studentId");
        assertStudentOwned(ctx, studentId);
        String status = textArg(args, "status");
        String keyword = textArg(args, "keyword");
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        PageResult<BillListItemVO> result = billService.page(ctx.getTeacherId(),
                BillQuery.of(month, studentId, status, keyword, page, size));
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (BillListItemVO bill : result.list()) {
            list.add(billListItem(bill));
            if (ids.size() < 20 && bill.id() != null) {
                ids.add(bill.id());
            }
        }
        ObjectNode data = obj();
        data.put("scope", "仅当前教师收费单；金额单位分；未收/已收/已取消以 status 区分；items 为收费明细、deductions 为少上折价扣减");
        if (month != null) {
            data.put("month", month);
        }
        if (studentId != null) {
            data.put("studentId", studentId);
        }
        if (status != null) {
            data.put("status", status);
        }
        if (keyword != null) {
            data.put("keyword", keyword);
        }
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "未找到符合条件的收费单。");
        return outcome.withObjectIds(ids);
    }

    private ObjectNode billListItem(BillListItemVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("month", v.month());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("totalAmount", v.totalAmount());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("paidDate", date(v.paidDate()));
        n.set("items", billItems(v.items()));
        n.put("deductionTotal", v.deductionTotal());
        n.set("deductions", billDeductions(v.deductions()));
        n.put("createdAt", dateTime(v.createdAt()));
        n.put("updatedAt", dateTime(v.updatedAt()));
        return n;
    }

    private ObjectNode billDetail(BillDetailVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("month", v.month());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("totalAmount", v.totalAmount());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("paidDate", date(v.paidDate()));
        n.set("items", billItems(v.items()));
        n.put("deductionTotal", v.deductionTotal());
        n.set("deductions", billDeductions(v.deductions()));
        n.put("createdAt", dateTime(v.createdAt()));
        n.put("updatedAt", dateTime(v.updatedAt()));
        n.set("operationLogs", safeOperationLogs(v.operationLogs(), false));
        return n;
    }

    private ToolOutcome billGet(AgentToolContext ctx, JsonNode args) {
        long billId = longArg(args, "billId");
        BillDetailVO detail = billService.detail(ctx.getTeacherId(), billId);
        ObjectNode data = billDetail(detail);
        data.put("scope", "仅当前教师收费单详情；金额单位分；操作记录不含备注原文");
        return ToolOutcome.success(data).withObjectIds(List.of(billId));
    }

    private ToolOutcome refundList(AgentToolContext ctx, JsonNode args) {
        String status = textArg(args, "status");
        Long studentId = longArg(args, "studentId");
        assertStudentOwned(ctx, studentId);
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        PageResult<RefundListItemVO> result = refundService.page(ctx.getTeacherId(),
                RefundQuery.of(status, studentId, page, size));
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (RefundListItemVO refund : result.list()) {
            list.add(refundListItem(refund));
            if (ids.size() < 20 && refund.id() != null) {
                ids.add(refund.id());
            }
        }
        ObjectNode data = obj();
        data.put("scope", "仅当前教师退费单；金额单位分；status 区分待退/已退");
        if (status != null) {
            data.put("status", status);
        }
        if (studentId != null) {
            data.put("studentId", studentId);
        }
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "未找到符合条件的退费单。");
        return outcome.withObjectIds(ids);
    }

    private ObjectNode refundListItem(RefundListItemVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("billId", v.billId());
        n.put("billMonth", v.billMonth());
        n.put("totalAmount", v.totalAmount());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("refundDate", date(v.refundDate()));
        n.set("items", refundItems(v.items()));
        n.put("createdAt", dateTime(v.createdAt()));
        n.put("updatedAt", dateTime(v.updatedAt()));
        return n;
    }

    private ObjectNode refundDetail(RefundDetailVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("billId", v.billId());
        n.put("billMonth", v.billMonth());
        n.put("totalAmount", v.totalAmount());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("refundDate", date(v.refundDate()));
        n.set("items", refundItems(v.items()));
        n.put("createdAt", dateTime(v.createdAt()));
        n.put("updatedAt", dateTime(v.updatedAt()));
        n.set("operationLogs", safeOperationLogs(v.operationLogs(), false));
        return n;
    }

    private ToolOutcome refundGet(AgentToolContext ctx, JsonNode args) {
        long refundId = longArg(args, "refundId");
        RefundDetailVO detail = refundService.detail(ctx.getTeacherId(), refundId);
        ObjectNode data = refundDetail(detail);
        data.put("scope", "仅当前教师退费单详情；金额单位分；操作记录不含备注原文");
        return ToolOutcome.success(data).withObjectIds(List.of(refundId));
    }

    private ToolOutcome refundPendingList(AgentToolContext ctx, JsonNode args) {
        String status = textArg(args, "status");
        Long studentId = longArg(args, "studentId");
        assertStudentOwned(ctx, studentId);
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        PageResult<RefundPendingVO> result = refundPendingService.page(ctx.getTeacherId(),
                RefundPendingQuery.of(status, studentId, page, size));
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (RefundPendingVO pending : result.list()) {
            list.add(refundPending(pending));
            if (ids.size() < 20 && pending.id() != null) {
                ids.add(pending.id());
            }
        }
        ObjectNode data = obj();
        data.put("scope", "仅当前教师未挂账退款待办；金额单位分；默认返回全部状态；不含备注原文");
        if (status != null) {
            data.put("status", status);
        }
        if (studentId != null) {
            data.put("studentId", studentId);
        }
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "未找到符合条件的未挂账退款记录。");
        return outcome.withObjectIds(ids);
    }

    private ToolOutcome financeSummary(AgentToolContext ctx, JsonNode args) {
        YearMonth month = textArg(args, "month") == null ? YearMonth.from(ctx.getToday())
                : requireMonth(textArg(args, "month"), "month");
        DashboardStatsVO stats = dashboardService.stats(ctx.getTeacherId(), month);
        ObjectNode data = obj();
        data.put("month", stats.month());
        data.put("actualIncome", stats.actualIncome());
        data.put("actualIncomeUnit", "分");
        data.put("actualIncomeScope", "本月实际收入 = 当前教师收款日期在本月的已收收费单金额合计；不代表未收/应收金额，也不等于收费单生成金额");
        data.put("scheduledLessonCount", stats.scheduledLessonCount());
        data.put("completedLessonCount", stats.completedLessonCount());
        data.put("activeStudentCount", stats.activeStudentCount());
        data.put("scope", "仅当前教师；actualIncome 与未收金额（UNPAID）不可混用；scheduled/completed 按课次日期归属月份");
        return ToolOutcome.success(data);
    }

    private ToolOutcome workbenchOverview(AgentToolContext ctx, JsonNode args) {
        java.time.LocalDate targetDate = textArg(args, "date") == null ? ctx.getToday()
                : requireDate(textArg(args, "date"), "date");
        YearMonth month = textArg(args, "month") == null ? YearMonth.from(targetDate)
                : requireMonth(textArg(args, "month"), "month");
        WorkbenchOverviewVO overview = workbenchService.overview(ctx.getTeacherId(), targetDate, month);
        ObjectNode data = obj();
        data.put("date", overview.date());
        data.put("month", overview.month());
        WorkbenchStatsVO stats = overview.stats();
        if (stats != null) {
            ObjectNode s = obj();
            s.put("todayLessonCount", stats.todayLessonCount());
            s.put("monthPendingCount", stats.monthPendingCount());
            s.put("todoCount", stats.todoCount());
            s.put("missedCount", stats.missedCount());
            data.set("stats", s);
        }
        ArrayNode lessons = arr();
        List<Long> ids = new ArrayList<>();
        if (overview.todayLessons() != null) {
            for (WorkbenchLessonVO lesson : overview.todayLessons()) {
                lessons.add(workbenchLesson(lesson));
                if (ids.size() < 20 && lesson.lessonId() != null) {
                    ids.add(lesson.lessonId());
                }
            }
        }
        data.set("todayLessons", lessons);
        ArrayNode todos = arr();
        if (overview.todos() != null) {
            for (RefundPendingVO todo : overview.todos()) {
                todos.add(refundPending(todo));
                if (ids.size() < 20 && todo.id() != null) {
                    ids.add(todo.id());
                }
            }
        }
        data.set("todos", todos);
        data.put("scope", "仅当前教师工作台；todayLessons 为目标日期有日期的活课次；todos 为全部 PENDING 未挂账退款（跨月不消失）；不含备注原文");
        ToolOutcome outcome = ToolOutcome.success(data).withObjectIds(ids);
        if (lessons.isEmpty() && todos.isEmpty()) {
            outcome = outcome.withNotice("该日期没有今日课次，也没有待办未挂账退款。");
        }
        return outcome;
    }
}
