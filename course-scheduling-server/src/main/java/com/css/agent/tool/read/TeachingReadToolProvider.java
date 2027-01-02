package com.css.agent.tool.read;

import com.css.agent.policy.AgentDataEgressPolicy;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolProvider;
import com.css.agent.tool.AgentToolSchemas;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.OperationLogService;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.web.PageResult;
import com.css.lesson.dto.LessonQueryParam;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonService;
import com.css.lesson.vo.LessonDetailVO;
import com.css.lesson.vo.LessonListItemVO;
import com.css.lesson.vo.LessonNoteVO;
import com.css.schedule.service.ScheduleService;
import com.css.schedule.vo.GridLessonVO;
import com.css.schedule.vo.ScheduleCellVO;
import com.css.schedule.vo.ScheduleDayVO;
import com.css.schedule.vo.ScheduleGridVO;
import com.css.slot.service.SlotService;
import com.css.slot.vo.SlotVO;
import com.css.student.service.StudentService;
import com.css.subject.service.SubjectService;
import com.css.workbench.service.WorkbenchService;
import com.css.workbench.vo.WorkbenchLessonListVO;
import com.css.workbench.vo.WorkbenchLessonVO;
import com.css.workbench.vo.WorkbenchMissedVO;
import com.css.workbench.vo.WorkbenchOverviewVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * 教学只读工具（tasks 3.3）：时段模板、月度排课网格/空档、课次列表/详情/课后记录/操作记录、
 * 今日课、月度课次汇总、上月漏点、顺延待补。只调用只读 Service/Mapper，不写业务表/操作日志。
 */
@Component
public class TeachingReadToolProvider extends ReadToolSupport implements AgentToolProvider {

    private static final Set<com.css.agent.policy.AgentArea> BOTH = Set.of(
            com.css.agent.policy.AgentArea.ADMIN, com.css.agent.policy.AgentArea.WORKBENCH);

    private final SlotService slotService;
    private final ScheduleService scheduleService;
    private final LessonService lessonService;
    private final LessonMapper lessonMapper;
    private final WorkbenchService workbenchService;
    private final SubjectService subjectService;
    private final StudentService studentService;
    private final OperationLogService operationLogService;

    public TeachingReadToolProvider(SlotService slotService, ScheduleService scheduleService,
                                    LessonService lessonService, LessonMapper lessonMapper,
                                    WorkbenchService workbenchService, SubjectService subjectService,
                                    StudentService studentService, OperationLogService operationLogService,
                                    ObjectMapper objectMapper, AgentDataEgressPolicy egressPolicy) {
        super(objectMapper, egressPolicy);
        this.slotService = slotService;
        this.scheduleService = scheduleService;
        this.lessonService = lessonService;
        this.lessonMapper = lessonMapper;
        this.workbenchService = workbenchService;
        this.subjectService = subjectService;
        this.studentService = studentService;
        this.operationLogService = operationLogService;
    }

    @Override
    public List<AgentTool> tools() {
        return List.of(
                tool("slot_list", "查看时段模板",
                        "返回当前教师全部时段模板（名称、起止时间、计划分钟、排序）。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.emptySchema(), this::slotList),
                tool("schedule_grid", "查看月度排课网格",
                        "按学科与月份查看当前教师排课格占用（与排课页面同口径：所有学科活课次按日期+时段占格）。可编辑范围以返回字段为准。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(props(), "subjectId", AgentToolSchemas.id()),
                                        "month", AgentToolSchemas.month()),
                                "subjectId", "month"), this::scheduleGrid),
                tool("schedule_free_slots", "查看排课空档",
                        "在指定学科/月份网格中，由当前占用计算日期范围内的空档（日期+时段）；日期必须在 month 内。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(
                                                AgentToolSchemas.prop(
                                                        AgentToolSchemas.prop(
                                                                AgentToolSchemas.prop(
                                                                        AgentToolSchemas.prop(props(), "subjectId",
                                                                                AgentToolSchemas.id()),
                                                                        "month", AgentToolSchemas.month()),
                                                                "dateFrom", AgentToolSchemas.date()),
                                                        "dateTo", AgentToolSchemas.date()),
                                                "slotIds", AgentToolSchemas.idArray(20)),
                                        "limit", AgentToolSchemas.integer(1, 50)),
                                "subjectId", "month"), this::scheduleFreeSlots),
                tool("lesson_list", "查询课次列表",
                        "按月份/日期范围/学生/姓名关键字/学科/状态分页查询当前教师课次；month 与日期范围不可混用（以业务校验为准）。",
                        AgentToolGroup.TEACHING, lessonListSchema(), this::lessonList),
                tool("lesson_get", "查看课次详情",
                        "按课次 ID 返回当前教师课次的状态、时间、计费归属与是否可操作；不含课后记录正文与操作日志（另有专用工具）。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "lessonId", AgentToolSchemas.id()), "lessonId"), this::lessonGet),
                tool("lesson_note_get", "读取课次课后记录",
                        "仅在教师明确询问某课次课后记录时调用；返回该课次课后记录正文的最小片段（每字段最多 300 字），结果标记为敏感。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "lessonId", AgentToolSchemas.id()), "lessonId"), this::lessonNoteGet),
                tool("lesson_operation_logs", "查看课次操作记录",
                        "分页返回当前教师某课次的操作记录（默认只含对象/动作/状态/时间/来源，不含备注原文/扩展元数据）。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(
                                                AgentToolSchemas.prop(props(), "lessonId", AgentToolSchemas.id()),
                                                "page", AgentToolSchemas.page()),
                                        "size", AgentToolSchemas.size()),
                                "lessonId"), this::lessonOperationLogs),
                tool("today_lessons", "查看某日课次",
                        "返回某日（默认服务端今日）全部学科活课次及可操作标记，用于安排今天要完成的课。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "date", AgentToolSchemas.date())), this::todayLessons),
                tool("monthly_lesson_summary", "查看月度课次汇总",
                        "按月份（默认当月）汇总当前教师课次数量与状态口径（可选学生/学科）；不含无日期顺延待排。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(
                                                AgentToolSchemas.prop(props(), "month", AgentToolSchemas.month()),
                                                "studentId", AgentToolSchemas.id()),
                                        "subjectId", AgentToolSchemas.id())), this::monthlyLessonSummary),
                tool("missed_lessons", "查看漏点课次",
                        "返回指定月份（默认上一自然月）的漏点：该月内未暂停且仍为待上课（PENDING）的课次；非当前月之前的月份返回空。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(props(), "month", AgentToolSchemas.month())), this::missedLessons),
                tool("deferred_pending_lessons", "查看顺延待补课次",
                        "分页返回当前教师顺延待排（DEFERRED_PENDING）课次，可按学生/学科筛选。",
                        AgentToolGroup.TEACHING, AgentToolSchemas.schema(
                                AgentToolSchemas.prop(
                                        AgentToolSchemas.prop(
                                                AgentToolSchemas.prop(
                                                        AgentToolSchemas.prop(props(), "studentId", AgentToolSchemas.id()),
                                                        "subjectId", AgentToolSchemas.id()),
                                                "page", AgentToolSchemas.page()),
                                        "size", AgentToolSchemas.size())),
                        this::deferredPendingLessons)
        );
    }

    private static ObjectNode props() {
        return obj();
    }

    private static ObjectNode lessonListSchema() {
        ObjectNode props = obj();
        props.set("month", AgentToolSchemas.month());
        props.set("startDate", AgentToolSchemas.date());
        props.set("endDate", AgentToolSchemas.date());
        props.set("studentId", AgentToolSchemas.id());
        props.set("keyword", AgentToolSchemas.string(1, 20));
        props.set("subjectId", AgentToolSchemas.id());
        props.set("status", AgentToolSchemas.enumeration("PENDING", "COMPLETED", "PARTIAL", "DEFERRED_PENDING",
                "DEFERRED_SCHEDULED", "RESCHEDULED", "LEAVE", "CANCELLED", "PAUSED_PENDING"));
        props.set("includeDead", AgentToolSchemas.bool());
        props.set("page", AgentToolSchemas.page());
        props.set("size", AgentToolSchemas.size());
        return AgentToolSchemas.schema(props);
    }

    private static AgentTool tool(String name, String title, String description, AgentToolGroup group,
                                  ObjectNode schema, BiFunction<AgentToolContext, JsonNode, ToolOutcome> handler) {
        return new AgentTool(name, title, description, group, ToolType.READ_ONLY, BOTH, schema, handler);
    }

    // ------------------------------------------------------------------ handlers

    private ToolOutcome slotList(AgentToolContext ctx, JsonNode args) {
        List<SlotVO> slots = slotService.list(ctx.getTeacherId());
        ArrayNode list = arr();
        for (SlotVO slot : slots) {
            list.add(slot(slot));
        }
        ObjectNode data = obj();
        data.put("scope", "当前教师时段模板，按 sortOrder 排序");
        data.set("list", list);
        data.put("total", list.size());
        ToolOutcome outcome = ToolOutcome.success(data).withTotal((long) list.size());
        if (list.isEmpty()) {
            outcome = outcome.withNotice("当前还没有时段模板，请先到管理后台「时段管理」创建。");
        }
        return outcome;
    }

    private ToolOutcome scheduleGrid(AgentToolContext ctx, JsonNode args) {
        long subjectId = longArg(args, "subjectId");
        String monthText = textArg(args, "month");
        requireMonth(monthText, "month");
        ScheduleGridVO grid = scheduleService.getGrid(ctx.getTeacherId(), subjectId, monthText);
        ObjectNode data = obj();
        data.put("month", grid.month());
        data.put("today", date(grid.today()));
        data.put("editable", grid.editable());
        data.put("editableFromDate", date(grid.editableFromDate()));
        data.put("editableToDate", date(grid.editableToDate()));
        if (grid.subject() != null) {
            ObjectNode subject = obj();
            subject.put("id", grid.subject().id());
            subject.put("name", grid.subject().name());
            data.set("subject", subject);
        }
        ArrayNode slots = arr();
        if (grid.slots() != null) {
            for (SlotVO slot : grid.slots()) {
                slots.add(slot(slot));
            }
        }
        data.set("slots", slots);
        ArrayNode days = arr();
        List<Long> lessonIds = new ArrayList<>();
        int totalLessons = 0;
        for (ScheduleDayVO day : grid.days()) {
            ArrayNode lessons = arr();
            for (ScheduleCellVO cell : day.cells()) {
                GridLessonVO lesson = cell.lesson();
                if (lesson == null) {
                    continue;
                }
                ObjectNode n = obj();
                n.put("slotId", cell.slotId());
                n.put("lessonId", lesson.id());
                n.put("studentId", lesson.studentId());
                n.put("studentName", lesson.studentName());
                n.put("subjectId", lesson.subjectId());
                n.put("subjectName", lesson.subjectName());
                n.put("status", lesson.status());
                n.put("statusLabel", lesson.statusLabel());
                n.put("pausedPending", lesson.pausedPending());
                n.put("originType", lesson.originType());
                n.put("isMakeup", lesson.isMakeup());
                n.put("billId", lesson.billId());
                n.put("slotStart", time(lesson.slotStart()));
                n.put("slotEnd", time(lesson.slotEnd()));
                lessons.add(n);
                totalLessons++;
                if (lessonIds.size() < 20 && lesson.id() != null) {
                    lessonIds.add(lesson.id());
                }
            }
            if (lessons.isEmpty()) {
                continue;
            }
            ObjectNode d = obj();
            d.put("date", date(day.date()));
            d.put("weekdayLabel", day.weekdayLabel());
            d.put("editable", day.editable());
            d.set("lessons", lessons);
            days.add(d);
        }
        data.set("days", days);
        data.put("total", totalLessons);
        data.put("deferredTotal", grid.deferredTotal());
        data.put("scope", "排课格占用按当前教师当月全部学科活课次计算（同格多条取 id 最大者，与排课接口口径一致）；"
                + "subjectId 为请求学科；仅返回有占用课次的日期，未列出的日期为空档。");
        ToolOutcome outcome = ToolOutcome.success(data).withTotal((long) totalLessons).withObjectIds(lessonIds);
        if (totalLessons == 0) {
            outcome = outcome.withNotice("该月在当前教师排课网格中没有课次记录（网格为空）。");
        }
        return outcome;
    }

    private ToolOutcome scheduleFreeSlots(AgentToolContext ctx, JsonNode args) {
        long subjectId = longArg(args, "subjectId");
        String monthText = textArg(args, "month");
        YearMonth month = requireMonth(monthText, "month");
        ScheduleGridVO grid = scheduleService.getGrid(ctx.getTeacherId(), subjectId, monthText);
        LocalDate from = textArg(args, "dateFrom") == null ? month.atDay(1) : requireDate(textArg(args, "dateFrom"), "dateFrom");
        LocalDate to = textArg(args, "dateTo") == null ? month.atEndOfMonth() : requireDate(textArg(args, "dateTo"), "dateTo");
        if (from.isBefore(month.atDay(1)) || to.isAfter(month.atEndOfMonth())) {
            throw new IllegalArgumentException("dateFrom/dateTo 必须在 month 内");
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("dateFrom 不得晚于 dateTo");
        }
        Set<Long> knownSlotIds = new HashSet<>();
        for (SlotVO slot : grid.slots()) {
            knownSlotIds.add(slot.id());
        }
        Set<Long> wanted = new HashSet<>();
        JsonNode slotIdsNode = args.get("slotIds");
        if (slotIdsNode != null && slotIdsNode.isArray() && slotIdsNode.size() > 0) {
            for (JsonNode node : slotIdsNode) {
                long id = node.asLong();
                if (!knownSlotIds.contains(id)) {
                    throw new IllegalArgumentException("slotIds 含有不属于当前教师时段模板的 ID");
                }
                wanted.add(id);
            }
        } else {
            wanted.addAll(knownSlotIds);
        }
        int limit = intArg(args, "limit", 20);
        ArrayNode free = arr();
        int totalFree = 0;
        for (ScheduleDayVO day : grid.days()) {
            if (day.date().isBefore(from) || day.date().isAfter(to)) {
                continue;
            }
            for (ScheduleCellVO cell : day.cells()) {
                if (cell.lesson() != null || !wanted.contains(cell.slotId())) {
                    continue;
                }
                totalFree++;
                if (free.size() < limit) {
                    SlotVO slot = grid.slots().stream().filter(s -> s.id().equals(cell.slotId())).findFirst().orElse(null);
                    ObjectNode n = obj();
                    n.put("date", date(day.date()));
                    n.put("weekdayLabel", day.weekdayLabel());
                    n.put("editable", day.editable());
                    n.put("slotId", cell.slotId());
                    if (slot != null) {
                        n.put("slotName", slot.name());
                        n.put("startTime", time(slot.startTime()));
                        n.put("endTime", time(slot.endTime()));
                    }
                    free.add(n);
                }
            }
        }
        ObjectNode data = obj();
        data.put("month", grid.month());
        data.put("subjectId", subjectId);
        data.put("dateFrom", date(from));
        data.put("dateTo", date(to));
        ArrayNode slotIdArray = arr();
        for (Long id : wanted) {
            slotIdArray.add(id);
        }
        data.set("slotIds", slotIdArray);
        data.put("limit", limit);
        data.put("total", totalFree);
        data.set("list", free);
        data.put("scope", "空档 = 当前教师当月全部学科占用网格中无课次的 日期+时段；editable 表示该日期是否在排课可编辑范围");
        ToolOutcome outcome = ToolOutcome.success(data).withTotal((long) totalFree);
        if (totalFree > free.size()) {
            outcome = outcome.withTruncated(true, (long) totalFree,
                    "共 " + totalFree + " 个空档，仅返回前 " + free.size() + " 个；请缩小日期范围、指定时段或缩小 limit。");
        } else if (totalFree == 0) {
            outcome = outcome.withNotice("该日期范围内没有空档（指定时段均被占用，或没有可用时段模板）。");
        }
        return outcome;
    }

    private void assertStudentOwned(AgentToolContext ctx, Long studentId) {
        if (studentId != null) {
            studentService.assertOwned(ctx.getTeacherId(), studentId);
        }
    }

    private void assertSubjectUsable(Long subjectId) {
        if (subjectId != null) {
            subjectService.getEnabledOrThrow(subjectId);
        }
    }

    private ToolOutcome lessonList(AgentToolContext ctx, JsonNode args) {
        Long studentId = longArg(args, "studentId");
        Long subjectId = longArg(args, "subjectId");
        assertStudentOwned(ctx, studentId);
        assertSubjectUsable(subjectId);
        String month = textArg(args, "month");
        if (month != null) {
            requireMonth(month, "month");
        }
        String startDate = textArg(args, "startDate");
        String endDate = textArg(args, "endDate");
        if (startDate != null) {
            requireDate(startDate, "startDate");
        }
        if (endDate != null) {
            requireDate(endDate, "endDate");
        }
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        String keyword = textArg(args, "keyword");
        String status = textArg(args, "status");
        boolean includeDead = boolArg(args, "includeDead", false);
        LessonQueryParam param = new LessonQueryParam(month, startDate, endDate, studentId, keyword, subjectId, status,
                includeDead, page, size);
        PageResult<LessonListItemVO> result = lessonService.page(ctx.getTeacherId(), param);
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (LessonListItemVO lesson : result.list()) {
            list.add(lessonListItem(lesson));
            if (ids.size() < 20 && lesson.id() != null) {
                ids.add(lesson.id());
            }
        }
        ObjectNode data = obj();
        data.put("scope", "仅当前教师课次；默认不含死记录；顺延待排课次 lessonDate 为空，不命中 month/日期范围");
        if (month != null) {
            data.put("month", month);
        }
        if (startDate != null) {
            data.put("startDate", startDate);
        }
        if (endDate != null) {
            data.put("endDate", endDate);
        }
        if (studentId != null) {
            data.put("studentId", studentId);
        }
        if (subjectId != null) {
            data.put("subjectId", subjectId);
        }
        if (keyword != null) {
            data.put("keyword", keyword);
        }
        if (status != null) {
            data.put("status", status);
        }
        data.put("includeDead", includeDead);
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "未找到符合条件的课次。可调整月份/日期/学生/学科或状态后重试。");
        return outcome.withObjectIds(ids);
    }

    private ToolOutcome lessonGet(AgentToolContext ctx, JsonNode args) {
        long lessonId = longArg(args, "lessonId");
        LessonDetailVO detail = lessonService.detail(ctx.getTeacherId(), lessonId);
        Lesson entity = lessonMapper.selectById(lessonId);
        boolean operable = entity != null && lessonService.isOperable(entity);
        ObjectNode data = lessonDetail(detail, operable);
        data.put("scope", "不含课后记录正文与操作日志；hasNote 表示是否有课后记录");
        return ToolOutcome.success(data).withObjectIds(List.of(lessonId));
    }

    private ToolOutcome lessonNoteGet(AgentToolContext ctx, JsonNode args) {
        long lessonId = longArg(args, "lessonId");
        LessonDetailVO detail = lessonService.detail(ctx.getTeacherId(), lessonId);
        LessonNoteVO note = detail.note();
        ObjectNode data = obj();
        data.put("lessonId", lessonId);
        data.put("studentName", detail.studentName());
        data.put("subjectName", detail.subjectName());
        if (note == null) {
            data.put("hasNote", false);
            return ToolOutcome.success(data).withObjectIds(List.of(lessonId))
                    .withNotice("该课次暂无课后记录。");
        }
        String content = note.content();
        String homework = note.homework();
        String feedback = note.feedback();
        boolean clipped = isClipped(content, 300) || isClipped(homework, 300) || isClipped(feedback, 300);
        data.put("hasNote", true);
        data.put("content", egressPolicy.snippet(content, 300));
        data.put("homework", egressPolicy.snippet(homework, 300));
        data.put("feedback", egressPolicy.snippet(feedback, 300));
        data.put("noteUpdatedAt", dateTime(note.updatedAt()));
        data.put("snippetLimit", 300);
        data.put("scope", "敏感信息：课后记录正文仅返回每字段最多 300 字，仅在教师明确询问且回答确需时引用最小片段");
        ToolOutcome outcome = ToolOutcome.success(data).withObjectIds(List.of(lessonId))
                .withSensitive(true, Set.of(AgentDataEgressPolicy.CATEGORY_LESSON_NOTE), List.of(lessonId))
                .withNotice(clipped ? "课后记录较长，已截取每字段前 300 字；请仅引用回答确需的最小片段。"
                        : "课后记录为敏感文本，请仅引用回答确需的最小片段。");
        return outcome;
    }

    private static boolean isClipped(String text, int max) {
        return text != null && text.codePointCount(0, text.length()) > max;
    }

    private ToolOutcome lessonOperationLogs(AgentToolContext ctx, JsonNode args) {
        long lessonId = longArg(args, "lessonId");
        lessonService.assertOwned(ctx.getTeacherId(), lessonId);
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        List<OperationLogVO> all = operationLogService.listByObject(OperationObjectType.LESSON, lessonId,
                ctx.getTeacherId());
        int fromIndex = Math.min((page - 1) * size, all.size());
        int toIndex = Math.min(fromIndex + size, all.size());
        ArrayNode list = arr();
        if (fromIndex < toIndex) {
            for (OperationLogVO log : all.subList(fromIndex, toIndex)) {
                list.add(safeOperationLog(log, false));
            }
        }
        ObjectNode data = obj();
        data.put("lessonId", lessonId);
        data.put("scope", "只含对象/动作/状态/时间/来源，不含备注原文、扩展元数据与附件");
        ToolOutcome outcome = listOutcome(data, list, all.size(), page, size, "该课次暂无操作记录。");
        return outcome.withObjectIds(List.of(lessonId));
    }

    private ToolOutcome todayLessons(AgentToolContext ctx, JsonNode args) {
        LocalDate target = textArg(args, "date") == null ? ctx.getToday()
                : requireDate(textArg(args, "date"), "date");
        WorkbenchOverviewVO overview = workbenchService.overview(ctx.getTeacherId(), target, YearMonth.from(target));
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (WorkbenchLessonVO lesson : overview.todayLessons()) {
            list.add(workbenchLesson(lesson));
            if (ids.size() < 20 && lesson.lessonId() != null) {
                ids.add(lesson.lessonId());
            }
        }
        ObjectNode data = obj();
        data.put("date", date(target));
        data.put("scope", "目标日期（默认服务端今日，Asia/Shanghai）全部学科有日期的活课次（含暂停待排）；operable 为服务端可办理判断");
        ToolOutcome outcome = listOutcome(data, list, list.size(), 1, list.size(),
                "该日期没有课次，可查看月度排课或本月课次汇总。");
        outcome = outcome.withTotal((long) list.size()).withObjectIds(ids);
        return outcome;
    }

    private ToolOutcome monthlyLessonSummary(AgentToolContext ctx, JsonNode args) {
        YearMonth month = textArg(args, "month") == null ? YearMonth.from(ctx.getToday())
                : requireMonth(textArg(args, "month"), "month");
        Long studentId = longArg(args, "studentId");
        Long subjectId = longArg(args, "subjectId");
        assertStudentOwned(ctx, studentId);
        assertSubjectUsable(subjectId);
        WorkbenchLessonListVO monthLessons = workbenchService.monthLessons(ctx.getTeacherId(), month, subjectId, true);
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
            if (studentId != null && !studentId.equals(lesson.studentId())) {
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
        data.put("month", month(month));
        if (studentId != null) {
            data.put("studentId", studentId);
        }
        if (subjectId != null) {
            data.put("subjectId", subjectId);
        }
        data.put("basis", "按课次日期（lessonDate）归属月份统计当前教师课次；包含活记录与留痕记录（请假/调课/作废等）；不含无日期的顺延待排");
        data.put("total", total);
        data.put("liveTotal", completed + partial + pending + paused);
        data.put("taughtCount", completed + partial);
        data.put("completedCount", completed);
        data.put("partialCount", partial);
        data.put("pendingCount", pending);
        data.put("pausedPendingCount", paused);
        data.put("leaveCount", leave);
        data.put("rescheduledCount", rescheduled);
        data.put("deferredScheduledCount", deferredScheduled);
        data.put("cancelledCount", cancelled);
        data.put("deferredPendingExcluded", true);
        ToolOutcome outcome = ToolOutcome.success(data);
        if (studentId != null) {
            outcome = outcome.withObjectIds(List.of(studentId));
        }
        if (total == 0) {
            outcome = outcome.withNotice("该月没有符合条件的课次记录（顺延待排请使用 deferred_pending_lessons）。");
        }
        return outcome;
    }

    private ToolOutcome missedLessons(AgentToolContext ctx, JsonNode args) {
        YearMonth month = textArg(args, "month") == null ? YearMonth.from(ctx.getToday()).minusMonths(1)
                : requireMonth(textArg(args, "month"), "month");
        WorkbenchMissedVO missed = workbenchService.missedLessons(ctx.getTeacherId(), month);
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (WorkbenchLessonVO lesson : missed.lessons()) {
            list.add(workbenchLesson(lesson));
            if (ids.size() < 20 && lesson.lessonId() != null) {
                ids.add(lesson.lessonId());
            }
        }
        ObjectNode data = obj();
        data.put("month", missed.month());
        data.put("total", missed.total());
        data.put("scope", "漏点 = 指定月份内未暂停且仍为待上课（PENDING）的课次；补点后不再出现；只能查看早于当前月的月份");
        ToolOutcome outcome = listOutcome(data, list, missed.total(), 1, Math.max(list.size(), 1),
                "该月没有漏点课次（没有未暂停的待上课课次）。");
        return outcome.withTotal((long) missed.total()).withObjectIds(ids);
    }

    private ToolOutcome deferredPendingLessons(AgentToolContext ctx, JsonNode args) {
        Long studentId = longArg(args, "studentId");
        Long subjectId = longArg(args, "subjectId");
        assertStudentOwned(ctx, studentId);
        assertSubjectUsable(subjectId);
        int page = intArg(args, "page", 1);
        int size = intArg(args, "size", 20);
        LessonQueryParam param = new LessonQueryParam(null, null, null, studentId, null, subjectId,
                "DEFERRED_PENDING", false, page, size);
        PageResult<LessonListItemVO> result = lessonService.page(ctx.getTeacherId(), param);
        ArrayNode list = arr();
        List<Long> ids = new ArrayList<>();
        for (LessonListItemVO lesson : result.list()) {
            list.add(lessonListItem(lesson));
            if (ids.size() < 20 && lesson.id() != null) {
                ids.add(lesson.id());
            }
        }
        ObjectNode data = obj();
        data.put("scope", "顺延待排（DEFERRED_PENDING）课次无 lessonDate；可由排课/补课处理");
        if (studentId != null) {
            data.put("studentId", studentId);
        }
        if (subjectId != null) {
            data.put("subjectId", subjectId);
        }
        ToolOutcome outcome = listOutcome(data, list, result.total(), result.page(), result.size(),
                "当前没有顺延待补课次。");
        return outcome.withObjectIds(ids);
    }
}
