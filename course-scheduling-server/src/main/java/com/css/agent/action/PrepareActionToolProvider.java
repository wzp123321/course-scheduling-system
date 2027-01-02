package com.css.agent.action;

import com.css.agent.action.payload.BillMarkPaidPayload;
import com.css.agent.action.payload.LessonCompletePayload;
import com.css.agent.action.payload.LessonCorrectPayload;
import com.css.agent.action.payload.LessonLeavePayload;
import com.css.agent.action.payload.LessonNoteDraft;
import com.css.agent.action.payload.LessonNotePayload;
import com.css.agent.action.payload.LessonPartialPayload;
import com.css.agent.action.payload.ScheduleSavePayload;
import com.css.agent.action.payload.SlotSavePayload;
import com.css.agent.action.payload.SlotSortPayload;
import com.css.agent.action.payload.StudentCreatePayload;
import com.css.agent.action.payload.StudentUpdatePayload;
import com.css.agent.entity.AgentAction;
import com.css.agent.policy.AgentArea;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolProvider;
import com.css.agent.tool.AgentToolSchemas;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionVO;
import com.css.common.util.DateTimeUtil;
import com.css.common.dict.DictItemVO;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.slot.entity.Slot;
import com.css.slot.service.SlotService;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

/** 写准备工具：只生成/覆盖 PROPOSED 动作卡，不写任何业务表；确认由 AgentActionConfirmService 负责。 */
@Component
public class PrepareActionToolProvider implements AgentToolProvider {

    private final AgentActionRegistry registry;
    private final AgentActionCreator creator;
    private final AgentActionService actionService;
    private final ObjectMapper objectMapper;
    private final StudentService studentService;
    private final SlotService slotService;
    private final DictService dictService;

    public PrepareActionToolProvider(AgentActionRegistry registry, AgentActionCreator creator,
                                     AgentActionService actionService, ObjectMapper objectMapper,
                                     StudentService studentService, SlotService slotService,
                                     DictService dictService) {
        this.registry = registry;
        this.creator = creator;
        this.actionService = actionService;
        this.objectMapper = objectMapper;
        this.studentService = studentService;
        this.slotService = slotService;
        this.dictService = dictService;
    }

    @Override
    public List<AgentTool> tools() {
        List<AgentTool> tools = new ArrayList<>();
        Set<AgentArea> admin = Set.of(AgentArea.ADMIN);
        Set<AgentArea> workbench = Set.of(AgentArea.WORKBENCH);
        Set<AgentArea> both = Set.of(AgentArea.ADMIN, AgentArea.WORKBENCH);
        String[] gradeCodes = dictService.items(DictType.GRADE).stream()
                .filter(DictItemVO::enabled).map(DictItemVO::code).toArray(String[]::new);
        String[] reasonCodes = dictService.items(DictType.ATTENDANCE_REASON).stream()
                .filter(DictItemVO::enabled).map(DictItemVO::code).toArray(String[]::new);

        registerStudentAndSlotTools(tools, admin, gradeCodes);
        registerLessonTools(tools, admin, workbench, both, reasonCodes);
        registerFinanceTools(tools, admin);
        return tools;
    }

    private void registerStudentAndSlotTools(List<AgentTool> tools, Set<AgentArea> admin, String[] gradeCodes) {
        tools.add(tool("prepare_student_create", "准备新建学生", "仅管理员。规范化学生建档并生成确认卡；不写库。",
                AgentToolGroup.STUDENT, admin, studentCreateSchema(gradeCodes), (ctx, a) -> {
                    StudentCreatePayload p = studentCreatePayload(a);
                    return create(ctx, ActionKind.STUDENT_CREATE, p);
                }));
        tools.add(tool("prepare_student_update", "准备编辑学生档案", "仅管理员。读取当前档案合并后生成确认卡；不写库。",
                AgentToolGroup.STUDENT, admin, studentUpdateSchema(gradeCodes), (ctx, a) -> {
                    Long id = requiredLong(a, "studentId");
                    StudentDetailVO current = studentService.detail(ctx.getTeacherId(), id);
                    StudentUpdatePayload p = new StudentUpdatePayload(id,
                            has(a, "name") ? str(a, "name") : current.name(),
                            has(a, "gender") ? strOr(a, "gender", "") : current.gender(),
                            has(a, "gradeCode") ? str(a, "gradeCode") : current.gradeCode(),
                            has(a, "address") ? strOr(a, "address", "") : current.address(),
                            has(a, "parentName") ? strOr(a, "parentName", "") : current.parentName(),
                            has(a, "parentPhone") ? strOr(a, "parentPhone", "") : current.parentPhone(),
                            has(a, "school") ? strOr(a, "school", "") : current.school(),
                            has(a, "remark") ? strOr(a, "remark", "") : current.remark());
                    return create(ctx, ActionKind.STUDENT_UPDATE, p);
                }));

        tools.add(tool("prepare_slot_create", "准备新增时段", "仅管理员。生成新增时段确认卡；不写库。",
                AgentToolGroup.TEACHING, admin, slotSaveSchema(false), (ctx, a) -> create(ctx, ActionKind.SLOT_CREATE,
                        new SlotSavePayload(null, requiredStr(a, "name"), requiredStr(a, "startTime"),
                                requiredStr(a, "endTime")))));
        tools.add(tool("prepare_slot_update", "准备编辑时段", "仅管理员。读取当前时段合并后生成确认卡；不写库。",
                AgentToolGroup.TEACHING, admin, slotSaveSchema(true), (ctx, a) -> {
                    Long id = requiredLong(a, "slotId");
                    Slot old = slotService.assertOwned(ctx.getTeacherId(), id);
                    boolean any = has(a, "name") || has(a, "startTime") || has(a, "endTime");
                    if (!any) {
                        throw new IllegalArgumentException("name/startTime/endTime 至少提供一项");
                    }
                    String name = has(a, "name") ? str(a, "name") : old.getName();
                    String start = has(a, "startTime") ? str(a, "startTime") : old.getStartTime().toString();
                    String end = has(a, "endTime") ? str(a, "endTime") : old.getEndTime().toString();
                    return create(ctx, ActionKind.SLOT_UPDATE, new SlotSavePayload(id, name, start, end));
                }));
        tools.add(tool("prepare_slot_delete", "准备删除时段", "仅管理员。生成删除时段确认卡；不影响历史课次快照。",
                AgentToolGroup.TEACHING, admin, schema(props().set("slotId", AgentToolSchemas.id()), "slotId"),
                (ctx, a) -> {
                    Long id = requiredLong(a, "slotId");
                    Slot old = slotService.assertOwned(ctx.getTeacherId(), id);
                    return create(ctx, ActionKind.SLOT_DELETE, new SlotSavePayload(id, old.getName(),
                            old.getStartTime().toString(), old.getEndTime().toString()));
                }));
        tools.add(tool("prepare_slot_sort", "准备调整时段顺序", "仅管理员。slotIds 必须恰为当前教师全部时段的排列。",
                AgentToolGroup.TEACHING, admin, schema(props().set("slotIds", AgentToolSchemas.array(
                        AgentToolSchemas.id(), 1, 50)), "slotIds"), (ctx, a) -> create(ctx, ActionKind.SLOT_SORT,
                        new SlotSortPayload(longList(a, "slotIds")))));
    }

    private void registerLessonTools(List<AgentTool> tools, Set<AgentArea> admin, Set<AgentArea> workbench,
                                     Set<AgentArea> both, String[] reasonCodes) {
        tools.add(tool("prepare_schedule_save", "准备保存排课变更", "仅管理员。按当前排课共享计划器生成预览；确认前不写课次/账单。",
                AgentToolGroup.TEACHING, admin, scheduleSaveSchema(), (ctx, a) -> create(ctx, ActionKind.SCHEDULE_SAVE,
                        schedulePayload(a))));

        tools.add(tool("prepare_lesson_complete", "准备完成课次", "工作台。仅本月不晚于今天或上月漏点的待上课课次；不写库。",
                AgentToolGroup.TEACHING, workbench, lessonActionSchema(false), (ctx, a) -> {
                    LessonCompletePayload p = new LessonCompletePayload(requiredLong(a, "lessonId"),
                            strOr(a, "remark", ""), note(a.get("note")));
                    return create(ctx, ActionKind.LESSON_COMPLETE, p);
                }));
        tools.add(tool("prepare_lesson_partial", "准备部分上课", "工作台。按共享规则计算少上时长与折价；不写库。",
                AgentToolGroup.TEACHING, workbench, lessonActionSchema(true), (ctx, a) -> {
                    LessonPartialPayload p = new LessonPartialPayload(requiredLong(a, "lessonId"),
                            requiredInt(a, "actualMinutes"), strOr(a, "remark", ""), note(a.get("note")));
                    return create(ctx, ActionKind.LESSON_PARTIAL, p);
                }));
        tools.add(tool("prepare_lesson_leave", "准备课次请假", "工作台。预览请假及生成顺延待排的影响；不写库。",
                AgentToolGroup.TEACHING, workbench, lessonLeaveSchema(reasonCodes), (ctx, a) -> {
                    LessonLeavePayload p = new LessonLeavePayload(requiredLong(a, "lessonId"), strOr(a, "remark", ""),
                            requiredStr(a, "reasonType"), requiredStr(a, "reasonDetail"));
                    return create(ctx, ActionKind.LESSON_LEAVE, p);
                }));
        tools.add(tool("prepare_lesson_correct", "准备课次纠错", "仅管理员。仅允许已完成/部分上课与请假互改；不写库。",
                AgentToolGroup.TEACHING, admin, lessonCorrectSchema(reasonCodes), (ctx, a) -> {
                    LessonCorrectPayload p = new LessonCorrectPayload(requiredLong(a, "lessonId"),
                            requiredStr(a, "targetStatus"), has(a, "actualMinutes") ? intVal(a, "actualMinutes") : null,
                            strOr(a, "remark", ""), note(a.get("note")),
                            strOr(a, "reasonType", null), strOr(a, "reasonDetail", null));
                    return create(ctx, ActionKind.LESSON_CORRECT, p);
                }));
        tools.add(tool("prepare_lesson_note_create", "准备新增课后记录", "两区。为已完成/部分上课课次新增课后记录确认卡；不写库。",
                AgentToolGroup.TEACHING, both, lessonNoteSchema(), (ctx, a) -> {
                    LessonNotePayload p = new LessonNotePayload(requiredLong(a, "lessonId"), strOr(a, "content", ""),
                            strOr(a, "homework", ""), strOr(a, "feedback", ""));
                    return create(ctx, ActionKind.LESSON_NOTE_CREATE, p);
                }));
        tools.add(tool("prepare_lesson_note_update", "准备修改课后记录", "两区。修改现有课后记录确认卡；不写库。",
                AgentToolGroup.TEACHING, both, lessonNoteSchema(), (ctx, a) -> {
                    LessonNotePayload p = new LessonNotePayload(requiredLong(a, "lessonId"), strOr(a, "content", ""),
                            strOr(a, "homework", ""), strOr(a, "feedback", ""));
                    return create(ctx, ActionKind.LESSON_NOTE_UPDATE, p);
                }));
    }

    private void registerFinanceTools(List<AgentTool> tools, Set<AgentArea> admin) {
        tools.add(tool("prepare_bill_mark_paid", "准备标记收费单已收", "仅管理员。金额由服务端计算；未给 paidDate 时默认服务端当天并明示。",
                AgentToolGroup.FINANCE, admin, schema(props().set("billId", AgentToolSchemas.id())
                        .set("paidDate", AgentToolSchemas.date()), "billId"), (ctx, a) -> {
                    String paidDate = has(a, "paidDate") ? str(a, "paidDate") : null;
                    boolean defaulted = paidDate == null || paidDate.isBlank();
                    return create(ctx, ActionKind.BILL_MARK_PAID,
                            new BillMarkPaidPayload(requiredLong(a, "billId"), paidDate, defaulted));
                }));
    }

    // ------------------------------------------------------------------ creation helpers

    private AgentToolContext normalized(AgentToolContext ctx) {
        LocalDateTime now = ctx.getNow() == null ? DateTimeUtil.now() : ctx.getNow();
        LocalDate today = ctx.getToday() == null ? now.toLocalDate() : ctx.getToday();
        return AgentToolContext.builder().runId(ctx.getRunId()).conversationId(ctx.getConversationId())
                .teacherId(ctx.getTeacherId()).area(ctx.getArea()).today(today).now(now).step(ctx.getStep())
                .pageContext(ctx.getPageContext()).activeCandidates(ctx.getActiveCandidates()).build();
    }

    @SuppressWarnings("unchecked")
    private ToolOutcome create(AgentToolContext rawCtx, ActionKind kind, Object payload) {
        AgentToolContext ctx = normalized(rawCtx);
        ExecutableActionDefinition<Object> def = (ExecutableActionDefinition<Object>) registry.require(kind);
        if (!def.areas().contains(ctx.getArea())) {
            throw new IllegalArgumentException("当前区域不允许该动作");
        }
        AgentActionPreviewContext pctx = AgentActionPreviewContext.builder().teacherId(ctx.getTeacherId())
                .area(ctx.getArea()).now(ctx.getNow()).today(ctx.getToday()).runId(ctx.getRunId())
                .conversationId(ctx.getConversationId()).build();
        Object resolved = def.resolveForExecution(payload, ctx.getNow());
        AgentActionPreviewVO preview = def.preview(pctx, resolved);
        AgentAction action = creator.createExecutable(ctx, kind, payload, preview);
        return ToolOutcome.success(actionJson(action));
    }

    private JsonNode actionJson(AgentAction action) {
        AgentActionVO vo = actionService.toVO(action);
        JsonNode node = objectMapper.valueToTree(vo);
        if (node instanceof ObjectNode object) {
            object.put("actionId", action.getId());
        }
        return node;
    }

    // ------------------------------------------------------------------ payload parsing

    private static StudentCreatePayload studentCreatePayload(JsonNode a) {
        List<StudentCreatePayload.PricePayload> prices = new ArrayList<>();
        JsonNode arr = a.get("prices");
        if (arr == null || !arr.isArray()) {
            throw new IllegalArgumentException("prices 不能为空");
        }
        for (JsonNode item : arr) {
            prices.add(new StudentCreatePayload.PricePayload(requiredLong(item, "subjectId"),
                    requiredInt(item, "unitPrice")));
        }
        return new StudentCreatePayload(requiredStr(a, "name"), strOr(a, "gender", ""),
                requiredStr(a, "gradeCode"), strOr(a, "address", ""), strOr(a, "parentName", ""),
                strOr(a, "parentPhone", ""), strOr(a, "school", ""), strOr(a, "remark", ""), prices);
    }

    private static ScheduleSavePayload schedulePayload(JsonNode a) {
        List<ScheduleSavePayload.Change> changes = new ArrayList<>();
        JsonNode arr = a.get("changes");
        if (arr == null || !arr.isArray()) {
            throw new IllegalArgumentException("changes 不能为空");
        }
        int index = 0;
        for (JsonNode c : arr) {
            index++;
            String clientId = has(c, "clientId") ? str(c, "clientId") : "c" + index;
            if (clientId.isBlank()) {
                clientId = "c" + index;
            }
            changes.add(new ScheduleSavePayload.Change(clientId, requiredStr(c, "type"),
                    optLong(c, "studentId"), optStr(c, "date"), optLong(c, "slotId"), optLong(c, "lessonId"),
                    optStr(c, "toDate"), optLong(c, "toSlotId"), optLong(c, "originLessonId")));
        }
        return new ScheduleSavePayload(requiredLong(a, "subjectId"), requiredStr(a, "month"), changes);
    }

    private static LessonNoteDraft note(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isObject()) {
            throw new IllegalArgumentException("note 必须为对象");
        }
        return new LessonNoteDraft(strOr(n, "content", ""), strOr(n, "homework", ""), strOr(n, "feedback", ""));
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

    private static String str(JsonNode n, String field) {
        return requiredStr(n, field);
    }

    private static String strOr(JsonNode n, String field, String fallback) {
        if (n == null || !n.has(field) || n.get(field).isNull()) {
            return fallback;
        }
        JsonNode v = n.get(field);
        if (!v.isTextual()) {
            throw new IllegalArgumentException(field + " 必须为字符串");
        }
        return v.textValue();
    }

    private static String optStr(JsonNode n, String field) {
        return has(n, field) ? str(n, field) : null;
    }

    private static Long optLong(JsonNode n, String field) {
        return has(n, field) ? requiredLong(n, field) : null;
    }

    private static Long requiredLong(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || !v.isIntegralNumber()) {
            throw new IllegalArgumentException(field + " 必须为整数");
        }
        return v.asLong();
    }

    private static int intVal(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || !v.isIntegralNumber()) {
            throw new IllegalArgumentException(field + " 必须为整数");
        }
        return v.asInt();
    }

    private static int requiredInt(JsonNode n, String field) {
        return intVal(n, field);
    }

    // ------------------------------------------------------------------ schemas

    /** 返回协变 set 的子类，避免 Jackson 链式 set 的泛型推断退化为 JsonNode。 */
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

    private static ObjectNode schema(ObjectNode props, String... required) {
        return AgentToolSchemas.schema(props, required);
    }

    private static ObjectNode noteSchema() {
        return schema(props().set("content", AgentToolSchemas.string(0, 500))
                .set("homework", AgentToolSchemas.string(0, 200))
                .set("feedback", AgentToolSchemas.string(0, 300)));
    }

    private static ObjectNode studentCreateSchema(String[] gradeCodes) {
        ObjectNode price = schema(props().set("subjectId", AgentToolSchemas.id())
                .set("unitPrice", AgentToolSchemas.integer(1, 9999900)), "subjectId", "unitPrice");
        return schema(props().set("name", AgentToolSchemas.string(1, 20))
                .set("gender", AgentToolSchemas.enumeration("MALE", "FEMALE", "UNKNOWN"))
                .set("gradeCode", AgentToolSchemas.enumeration(gradeCodes))
                .set("address", AgentToolSchemas.string(0, 60))
                .set("parentName", AgentToolSchemas.string(0, 20))
                .set("parentPhone", AgentToolSchemas.patternString(0, 11, "^$|^1\\d{10}$"))
                .set("school", AgentToolSchemas.string(0, 30))
                .set("remark", AgentToolSchemas.string(0, 100))
                .set("prices", AgentToolSchemas.array(price, 1, 20)), "name", "gradeCode", "prices");
    }

    private static ObjectNode studentUpdateSchema(String[] gradeCodes) {
        return schema(props().set("studentId", AgentToolSchemas.id())
                .set("name", AgentToolSchemas.string(1, 20))
                .set("gender", AgentToolSchemas.enumeration("MALE", "FEMALE", "UNKNOWN"))
                .set("gradeCode", AgentToolSchemas.enumeration(gradeCodes))
                .set("address", AgentToolSchemas.string(0, 60))
                .set("parentName", AgentToolSchemas.string(0, 20))
                .set("parentPhone", AgentToolSchemas.patternString(0, 11, "^$|^1\\d{10}$"))
                .set("school", AgentToolSchemas.string(0, 30))
                .set("remark", AgentToolSchemas.string(0, 100)), "studentId");
    }

    private static ObjectNode slotSaveSchema(boolean update) {
        ObjectNode p = props().set("name", AgentToolSchemas.string(1, 10))
                .set("startTime", AgentToolSchemas.time()).set("endTime", AgentToolSchemas.time());
        if (update) {
            p.set("slotId", AgentToolSchemas.id());
            return schema(p, "slotId");
        }
        return schema(p, "name", "startTime", "endTime");
    }

    private static ObjectNode scheduleSaveSchema() {
        ObjectNode change = props().set("clientId", AgentToolSchemas.string(1, 64))
                .set("type", AgentToolSchemas.enumeration("ADD", "MOVE", "REMOVE", "UPDATE", "DEFER_MAKEUP"))
                .set("studentId", AgentToolSchemas.id()).set("date", AgentToolSchemas.date())
                .set("slotId", AgentToolSchemas.id()).set("lessonId", AgentToolSchemas.id())
                .set("toDate", AgentToolSchemas.date()).set("toSlotId", AgentToolSchemas.id())
                .set("originLessonId", AgentToolSchemas.id());
        return schema(props().set("subjectId", AgentToolSchemas.id()).set("month", AgentToolSchemas.month())
                .set("changes", AgentToolSchemas.array(schema(change, "type"), 1, 50)),
                "subjectId", "month", "changes");
    }

    private static ObjectNode lessonActionSchema(boolean partial) {
        ObjectNode p = props().set("lessonId", AgentToolSchemas.id())
                .set("remark", AgentToolSchemas.string(0, 500)).set("note", noteSchema());
        if (partial) {
            p.set("actualMinutes", AgentToolSchemas.integer(1, 100000));
            return schema(p, "lessonId", "actualMinutes");
        }
        return schema(p, "lessonId");
    }

    private static ObjectNode lessonCorrectSchema(String[] reasonCodes) {
        return schema(props().set("lessonId", AgentToolSchemas.id())
                .set("targetStatus", AgentToolSchemas.enumeration("COMPLETED", "PARTIAL", "LEAVE"))
                .set("actualMinutes", AgentToolSchemas.integer(1, 100000))
                .set("remark", AgentToolSchemas.string(0, 500)).set("note", noteSchema())
                .set("reasonType", AgentToolSchemas.enumeration(reasonCodes))
                .set("reasonDetail", AgentToolSchemas.string(1, 500)),
                "lessonId", "targetStatus");
    }

    private static ObjectNode lessonLeaveSchema(String[] reasonCodes) {
        return schema(props().set("lessonId", AgentToolSchemas.id())
                .set("reasonType", AgentToolSchemas.enumeration(reasonCodes))
                .set("reasonDetail", AgentToolSchemas.string(1, 500))
                .set("remark", AgentToolSchemas.string(0, 500)).set("note", noteSchema()),
                "lessonId", "reasonType", "reasonDetail");
    }

    private static ObjectNode lessonNoteSchema() {
        return schema(props().set("lessonId", AgentToolSchemas.id())
                .set("content", AgentToolSchemas.string(0, 500))
                .set("homework", AgentToolSchemas.string(0, 200))
                .set("feedback", AgentToolSchemas.string(0, 300)), "lessonId");
    }

    private static AgentTool tool(String name, String title, String description, AgentToolGroup group,
                                  Set<AgentArea> areas, ObjectNode schema,
                                  BiFunction<AgentToolContext, JsonNode, ToolOutcome> handler) {
        return new AgentTool(name, title, description, group, ToolType.PREPARE, areas, schema, handler);
    }
}
