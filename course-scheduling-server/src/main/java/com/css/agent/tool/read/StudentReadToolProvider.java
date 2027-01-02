package com.css.agent.tool.read;

import com.css.agent.policy.AgentDataEgressPolicy;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolProvider;
import com.css.agent.tool.AgentToolSchemas;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import com.css.agent.tool.ToolErrorCode;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.OperationLogService;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.web.PageResult;
import com.css.lesson.service.LessonService;
import com.css.student.dto.StudentQuery;
import com.css.student.service.StudentService;
import com.css.student.vo.CourseVO;
import com.css.student.vo.StudentDetailVO;
import com.css.student.vo.StudentListItemVO;
import com.css.student.vo.StudentPriceVO;
import com.css.student.vo.StudentSummaryVO;
import com.css.workbench.service.WorkbenchService;
import com.css.workbench.vo.WorkbenchLessonVO;
import com.css.workbench.vo.WorkbenchLessonListVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;

/**
 * 学生只读工具（tasks 3.2 / design-detail §4.3）：查询列表、档案、联系方式、备注、课程、收费标准、课次汇总、操作记录。
 * <p>默认结果不含电话/地址/备注原文；敏感原文只由 student_contact_get / student_remark_get 或显式 includeRemark 返回。</p>
 */
@Component
public class StudentReadToolProvider extends ReadToolSupport implements AgentToolProvider {

    private static final Set<com.css.agent.policy.AgentArea> BOTH = Set.of(
            com.css.agent.policy.AgentArea.ADMIN, com.css.agent.policy.AgentArea.WORKBENCH);

    private final StudentService studentService;
    private final LessonService lessonService;
    private final WorkbenchService workbenchService;
    private final OperationLogService operationLogService;

    public StudentReadToolProvider(StudentService studentService, LessonService lessonService,
                                   WorkbenchService workbenchService, OperationLogService operationLogService,
                                   ObjectMapper objectMapper, AgentDataEgressPolicy egressPolicy) {
        super(objectMapper, egressPolicy);
        this.studentService = studentService;
        this.lessonService = lessonService;
        this.workbenchService = workbenchService;
        this.operationLogService = operationLogService;
    }

    @Override
    public List<AgentTool> tools() {
        return List.of(
                tool("student_search", "查询学生列表",
                        "按姓名（模糊）、状态、年级筛选当前教师名下学生；至少提供一个筛选条件。姓名存在多名完全同名时会返回澄清候选，不会自动选人。",
                        AgentToolGroup.STUDENT, searchSchema(), this::search),
                tool("student_get", "查看学生档案",
                        "按学生 ID 返回当前教师名下学生的基础档案、收费标准与课次汇总；不含电话/地址/备注原文。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()), "studentId"),
                        this::get),
                tool("student_contact_get", "读取学生联系方式",
                        "仅在教师明确询问学生/家长电话或地址时调用；只返回 fields 指定的字段原文，结果标记为敏感。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()),
                                        "fields", AgentToolSchemas.array(AgentToolSchemas.enumeration(
                                                "PARENT_PHONE", "ADDRESS"), 1, 2)),
                                "studentId", "fields"), this::contactGet),
                tool("student_remark_get", "读取学生备注",
                        "仅在教师明确询问学生/家长备注时调用；返回备注原文（最多 300 字），结果标记为敏感。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()), "studentId"),
                        this::remarkGet),
                tool("student_courses", "查看学生课程",
                        "返回当前教师名下该学生的课程列表（学科、课程状态、轮次）。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()), "studentId"),
                        this::courses),
                tool("student_prices", "查看学生收费标准",
                        "返回当前教师名下该学生各学科当前单价（单位：分/节）。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()), "studentId"),
                        this::prices),
                tool("student_lesson_summary", "查看学生月度课次汇总",
                        "按课次日期统计当前教师名下某学生在指定月份（默认当月）的排课/完成/部分上课/请假等课次数量；不含无日期的顺延待排。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()),
                                        "month", AgentToolSchemas.month()),
                                "studentId"), this::lessonSummary),
                tool("student_operation_logs", "查看学生操作记录",
                        "分页返回当前教师名下该学生的操作记录（默认只含对象/动作/状态/时间/来源）；includeRemark=true 时额外返回截断后的备注原文（敏感）。",
                        AgentToolGroup.STUDENT, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(
                                                AgentToolSchemas.prop(
                                                        AgentToolSchemas.prop(
                                                                AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()),
                                                                "objectType", AgentToolSchemas.enumeration("LESSON", "BILL",
                                                                        "REFUND", "REFUND_PENDING", "STUDENT")),
                                                        "page", AgentToolSchemas.page()),
                                                "size", AgentToolSchemas.size()),
                                        "includeRemark", AgentToolSchemas.bool()),
                                "studentId"), this::operationLogs)
        );
    }

    private static ObjectNode props() {
        return obj();
    }

    private static ObjectNode searchSchema() {
        ObjectNode props = obj();
        props.set("name", AgentToolSchemas.string(1, 20));
        props.set("status", AgentToolSchemas.enumeration("ACTIVE", "PAUSED", "CLOSED", "WITHDRAWN"));
        props.set("gradeCode", AgentToolSchemas.string(1, 32));
        props.set("page", AgentToolSchemas.page());
        props.set("size", AgentToolSchemas.size());
        return AgentToolSchemas.schema(props);
    }

    private static AgentTool tool(String name, String title, String description, AgentToolGroup group,
                                  ObjectNode schema, BiFunction<AgentToolContext, JsonNode, ToolOutcome> handler) {
        return new AgentTool(name, title, description, group, ToolType.READ_ONLY, BOTH, schema, handler);
    }

    // ------------------------------------------------------------------ handlers

    private ToolOutcome search(AgentToolContext ctx, JsonNode args) {
        String name = textArg(args, "name");
        String status = textArg(args, "status");
        String gradeCode = textArg(args, "gradeCode");
        if (name == null && status == null && gradeCode == null) {
            return ToolOutcome.failure(ToolErrorCode.INVALID_ARGUMENTS, "至少提供 name、status、gradeCode 之一作为筛选条件");
        }
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        PageResult<StudentListItemVO> result = studentService.page(ctx.getTeacherId(),
                new StudentQuery(name, gradeCode, status, page, size));
        ArrayNode list = arr();
        ArrayNode exactMatches = arr();
        for (StudentListItemVO item : result.list()) {
            list.add(studentItem(item));
            if (name != null && name.equals(item.name())) {
                exactMatches.add(studentItem(item));
            }
        }
        ObjectNode data = obj();
        data.put("scope", "仅当前教师名下学生");
        if (name != null) {
            data.put("name", name);
        }
        if (status != null) {
            data.put("status", status);
        }
        if (gradeCode != null) {
            data.put("gradeCode", gradeCode);
        }
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "未找到符合条件的学生。可放宽姓名/状态/年级筛选后重试。");
        if (name != null && exactMatches.size() > 1) {
            List<ClarifyCandidate> candidates = new ArrayList<>();
            ArrayNode candidateNodes = arr();
            int max = Math.min(exactMatches.size(), 10);
            for (int i = 0; i < max; i++) {
                JsonNode item = exactMatches.get(i);
                long id = item.get("id").asLong();
                String label = item.get("name").asText() + "（" + item.path("gradeLabel").asText("年级未填")
                        + "，" + item.path("statusLabel").asText("状态未知") + "）";
                String school = item.path("school").asText("");
                String hint = "ID " + id + (school.isBlank() ? "" : "；学校：" + school);
                candidates.add(new ClarifyCandidate("STUDENT", id, label, hint));
                ObjectNode cn = obj();
                cn.put("id", id);
                cn.put("label", label);
                cn.put("hint", hint);
                candidateNodes.add(cn);
            }
            data.put("clarifyRequired", true);
            data.put("candidates", candidateNodes);
            String fingerprint = fingerprint(Map.of("tool", "student_search", "name", name,
                    "status", status == null ? "" : status, "gradeCode", gradeCode == null ? "" : gradeCode,
                    "page", page, "size", size));
            ClarifyCandidateBlock block = new ClarifyCandidateBlock("student_search", fingerprint, candidates);
            outcome = outcome.withClarify(block)
                    .withNotice("存在 " + exactMatches.size() + " 名同名学生。请列出候选（ID/年级/状态/学校）请教师确认，不要自行选人。");
        }
        return outcome;
    }

    private String fingerprint(java.util.Map<String, ?> map) {
        try {
            return "student_search:v1:" + objectMapper.writeValueAsString(new TreeMap<>(map));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ObjectNode studentItem(StudentListItemVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("name", v.name());
        n.put("gender", v.gender());
        n.put("genderLabel", v.genderLabel());
        n.put("gradeCode", v.gradeCode());
        n.put("gradeLabel", v.gradeLabel());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("parentName", v.parentName());
        n.put("school", v.school());
        n.put("hasParentPhone", v.parentPhone() != null && !v.parentPhone().isBlank());
        n.put("hasAddress", v.address() != null && !v.address().isBlank());
        n.put("hasRemark", v.remark() != null && !v.remark().isBlank());
        ArrayNode prices = arr();
        if (v.prices() != null) {
            for (StudentPriceVO price : v.prices()) {
                prices.add(price(price));
            }
        }
        n.set("prices", prices);
        n.put("createdAt", dateTime(v.createdAt()));
        n.put("updatedAt", dateTime(v.updatedAt()));
        return n;
    }

    private ToolOutcome get(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        StudentDetailVO detail = studentService.detail(ctx.getTeacherId(), studentId);
        ObjectNode data = obj();
        data.put("id", detail.id());
        data.put("name", detail.name());
        data.put("gender", detail.gender());
        data.put("genderLabel", detail.genderLabel());
        data.put("gradeCode", detail.gradeCode());
        data.put("gradeLabel", detail.gradeLabel());
        data.put("status", detail.status());
        data.put("statusLabel", detail.statusLabel());
        data.put("parentName", detail.parentName());
        data.put("school", detail.school());
        data.put("hasParentPhone", detail.parentPhone() != null && !detail.parentPhone().isBlank());
        data.put("hasAddress", detail.address() != null && !detail.address().isBlank());
        data.put("hasRemark", detail.remark() != null && !detail.remark().isBlank());
        ArrayNode prices = arr();
        if (detail.prices() != null) {
            for (StudentPriceVO price : detail.prices()) {
                prices.add(price(price));
            }
        }
        data.set("prices", prices);
        StudentSummaryVO summary = detail.summary();
        if (summary != null) {
            ObjectNode s = obj();
            s.put("taughtCount", summary.taughtCount());
            s.put("completedCount", summary.completedCount());
            s.put("partialCount", summary.partialCount());
            s.put("pendingCount", summary.pendingCount());
            s.put("pausedPendingCount", summary.pausedPendingCount());
            s.put("deferredPendingCount", summary.deferredPendingCount());
            s.put("liveLessonCount", summary.liveLessonCount());
            data.set("summary", s);
        }
        data.put("createdAt", dateTime(detail.createdAt()));
        data.put("updatedAt", dateTime(detail.updatedAt()));
        data.put("scope", "当前教师名下学生基础档案；不含电话/地址/备注原文。如需请联系方式/备注专用工具");
        return ToolOutcome.success(data).withObjectIds(List.of(studentId));
    }

    private ToolOutcome contactGet(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        StudentDetailVO detail = studentService.detail(ctx.getTeacherId(), studentId);
        ObjectNode data = obj();
        data.put("studentId", studentId);
        data.put("studentName", detail.name());
        data.put("scope", "敏感信息：仅返回教师明确请求的字段原文，请勿在回答中无必要复述完整电话/地址");
        ArrayNode missing = arr();
        for (JsonNode fieldNode : args.get("fields")) {
            String field = fieldNode.asText();
            if ("PARENT_PHONE".equals(field)) {
                String phone = detail.parentPhone();
                data.put("parentPhone", phone == null ? "" : phone);
                if (phone == null || phone.isBlank()) {
                    missing.add(field);
                }
            } else if ("ADDRESS".equals(field)) {
                String address = detail.address();
                data.put("address", address == null ? "" : address);
                if (address == null || address.isBlank()) {
                    missing.add(field);
                }
            }
        }
        if (!missing.isEmpty()) {
            data.set("missingFields", missing);
        }
        ToolOutcome outcome = ToolOutcome.success(data).withObjectIds(List.of(studentId))
                .withSensitive(true, Set.of(AgentDataEgressPolicy.CATEGORY_STUDENT_CONTACT), List.of(studentId));
        if (!missing.isEmpty()) {
            outcome = outcome.withNotice("部分所请求字段未填写（" + missing + "）");
        }
        return outcome;
    }

    private ToolOutcome remarkGet(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        StudentDetailVO detail = studentService.detail(ctx.getTeacherId(), studentId);
        String remark = detail.remark();
        ObjectNode data = obj();
        data.put("studentId", studentId);
        data.put("studentName", detail.name());
        if (remark == null || remark.isBlank()) {
            data.put("hasRemark", false);
            data.put("remark", "");
            return ToolOutcome.success(data).withObjectIds(List.of(studentId))
                    .withNotice("该学生没有备注。");
        }
        data.put("hasRemark", true);
        data.put("remark", egressPolicy.snippet(remark, 300));
        data.put("originalLength", remark.codePointCount(0, remark.length()));
        data.put("scope", "敏感信息：备注原文最多返回 300 字，仅在回答确需时引用最小片段");
        return ToolOutcome.success(data).withObjectIds(List.of(studentId))
                .withSensitive(true, Set.of(AgentDataEgressPolicy.CATEGORY_STUDENT_REMARK), List.of(studentId))
                .withNotice("备注为敏感文本，请仅在回答确需时引用最小片段。");
    }

    private ToolOutcome courses(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        StudentDetailVO detail = studentService.detail(ctx.getTeacherId(), studentId);
        ArrayNode list = arr();
        if (detail.courses() != null) {
            for (CourseVO course : detail.courses()) {
                ObjectNode n = obj();
                n.put("id", course.id());
                n.put("subjectId", course.subjectId());
                n.put("subjectName", course.subjectName());
                n.put("status", course.status());
                n.put("statusLabel", course.statusLabel());
                n.put("round", course.round());
                n.put("createdAt", dateTime(course.createdAt()));
                list.add(n);
            }
        }
        ObjectNode data = obj();
        data.put("studentId", studentId);
        data.put("studentName", detail.name());
        data.set("list", list);
        data.put("total", list.size());
        ToolOutcome outcome = ToolOutcome.success(data).withTotal((long) list.size())
                .withObjectIds(List.of(studentId));
        if (list.isEmpty()) {
            outcome = outcome.withNotice("该学生在当前教师名下暂无课程。");
        }
        return outcome;
    }

    private ToolOutcome prices(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        StudentDetailVO detail = studentService.detail(ctx.getTeacherId(), studentId);
        ArrayNode list = arr();
        if (detail.prices() != null) {
            for (StudentPriceVO price : detail.prices()) {
                list.add(price(price));
            }
        }
        ObjectNode data = obj();
        data.put("studentId", studentId);
        data.put("studentName", detail.name());
        data.put("unit", "分/节");
        data.put("scope", "当前收费标准；历史账单金额以账单明细为准");
        data.set("list", list);
        data.put("total", list.size());
        ToolOutcome outcome = ToolOutcome.success(data).withTotal((long) list.size())
                .withObjectIds(List.of(studentId));
        if (list.isEmpty()) {
            outcome = outcome.withNotice("该学生暂无收费标准。");
        }
        return outcome;
    }

    private ToolOutcome lessonSummary(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        // 先校验学生归属（跨教师统一 40401 → OBJECT_NOT_FOUND）
        studentService.assertOwned(ctx.getTeacherId(), studentId);
        YearMonth month = textArg(args, "month") == null ? YearMonth.from(ctx.getToday())
                : requireMonth(textArg(args, "month"), "month");
        WorkbenchLessonListVO monthLessons = workbenchService.monthLessons(ctx.getTeacherId(), month, null, true);
        int total = 0;
        int completed = 0;
        int partial = 0;
        int pending = 0;
        int paused = 0;
        int leave = 0;
        int rescheduled = 0;
        int deferredScheduled = 0;
        int cancelled = 0;
        for (WorkbenchLessonVO lesson : monthLessons.lessons()) {
            if (lesson.studentId() == null || lesson.studentId() != studentId) {
                continue;
            }
            total++;
            switch (lesson.status() == null ? "" : lesson.status()) {
                case "COMPLETED" -> completed++;
                case "PARTIAL" -> partial++;
                case "PENDING" -> {
                    if (lesson.pausedPending()) {
                        paused++;
                    } else {
                        pending++;
                    }
                }
                case "LEAVE" -> leave++;
                case "RESCHEDULED" -> rescheduled++;
                case "DEFERRED_SCHEDULED" -> deferredScheduled++;
                case "CANCELLED" -> cancelled++;
                default -> {
                }
            }
        }
        ObjectNode data = obj();
        data.put("studentId", studentId);
        data.put("month", month(month));
        data.put("basis", "按课次日期（lessonDate）归属月份统计当前教师名下该学生的课次；包含活记录与留痕记录；不含无日期的顺延待排");
        data.put("total", total);
        data.put("taughtCount", completed + partial);
        data.put("completedCount", completed);
        data.put("partialCount", partial);
        data.put("pendingCount", pending);
        data.put("pausedPendingCount", paused);
        data.put("leaveCount", leave);
        data.put("rescheduledCount", rescheduled);
        data.put("deferredScheduledCount", deferredScheduled);
        data.put("cancelledCount", cancelled);
        ToolOutcome outcome = ToolOutcome.success(data).withObjectIds(List.of(studentId));
        if (total == 0) {
            outcome = outcome.withNotice("该学生在 " + month(month) + " 没有有日期的课次记录（顺延待排请使用 deferred_pending_lessons）。");
        }
        return outcome;
    }

    private ToolOutcome operationLogs(AgentToolContext ctx, JsonNode args) {
        long studentId = longArg(args, "studentId");
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        boolean includeRemark = boolArg(args, "includeRemark", false);
        String objectType = textArg(args, "objectType");
        OperationObjectType filter = objectType == null ? null : OperationObjectType.of(objectType);
        PageResult<OperationLogVO> result = operationLogService.pageByStudent(studentId, ctx.getTeacherId(), filter,
                page, size);
        ArrayNode list = arr();
        boolean anyRemark = false;
        for (OperationLogVO log : result.list()) {
            list.add(safeOperationLog(log, includeRemark));
            if (includeRemark && log.remark() != null && !log.remark().isBlank()) {
                anyRemark = true;
            }
        }
        ObjectNode data = obj();
        data.put("studentId", studentId);
        data.put("includeRemark", includeRemark);
        if (objectType != null) {
            data.put("objectType", objectType);
        }
        data.put("scope", includeRemark
                ? "敏感模式：备注原文最多返回 200 字/条；默认只返回对象/动作/状态/时间/来源"
                : "默认只返回对象/动作/状态/时间/来源，不含备注原文与扩展元数据");
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "未找到符合条件的操作记录。");
        outcome = outcome.withObjectIds(List.of(studentId));
        if (includeRemark && anyRemark) {
            outcome = outcome.withSensitive(true, Set.of(AgentDataEgressPolicy.CATEGORY_OPERATION_REMARK),
                    List.of(studentId));
        }
        return outcome;
    }
}
