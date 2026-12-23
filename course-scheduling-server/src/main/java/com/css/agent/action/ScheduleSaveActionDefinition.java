package com.css.agent.action;

import com.css.agent.action.payload.ScheduleSavePayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.agent.vo.AgentOccupantVO;
import com.css.agent.vo.AgentResultFieldVO;
import com.css.agent.vo.AgentResultObjectVO;
import com.css.agent.vo.AgentScheduleConflictVO;
import com.css.agent.vo.AgentScheduleItemVO;
import com.css.agent.vo.AgentSchedulePreviewVO;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.common.util.MonthUtil;
import com.css.common.web.ErrorCode;
import com.css.schedule.dto.ScheduleSaveRequest;
import com.css.schedule.service.SchedulePlan;
import com.css.schedule.service.SchedulePlanItem;
import com.css.schedule.service.SchedulePlanner;
import com.css.schedule.service.ScheduleService;
import com.css.schedule.vo.ConflictOccupantVO;
import com.css.schedule.vo.ScheduleConflictVO;
import com.css.schedule.vo.ScheduleSaveResultVO;
import com.css.schedule.vo.SavedChangeVO;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 排课保存动作：预览与确认都调用同一 SchedulePlanner / ScheduleService.save 共享计划器。 */
@Component
public class ScheduleSaveActionDefinition implements ExecutableActionDefinition<ScheduleSavePayload> {

    private final SchedulePlanner schedulePlanner;
    private final ScheduleService scheduleService;

    public ScheduleSaveActionDefinition(SchedulePlanner schedulePlanner, ScheduleService scheduleService) {
        this.schedulePlanner = schedulePlanner;
        this.scheduleService = scheduleService;
    }

    @Override
    public ActionKind kind() {
        return ActionKind.SCHEDULE_SAVE;
    }

    @Override
    public Set<AgentArea> areas() {
        return Set.of(AgentArea.ADMIN);
    }

    @Override
    public Class<ScheduleSavePayload> payloadType() {
        return ScheduleSavePayload.class;
    }

    @Override
    public ActionTarget target(ScheduleSavePayload p) {
        return new ActionTarget("SCHEDULE", p.subjectId());
    }

    private static AgentOccupantVO occupant(ConflictOccupantVO o) {
        if (o == null) {
            return null;
        }
        String start = o.slotStart() == null ? null : o.slotStart().toString();
        String end = o.slotEnd() == null ? null : o.slotEnd().toString();
        return AgentOccupantVO.builder().studentId(o.studentId()).studentName(o.studentName()).lessonId(o.lessonId())
                .date(o.lessonDate() == null ? null : o.lessonDate().toString()).slotId(o.slotId())
                .slotName(o.slotName()).startTime(start).endTime(end).build();
    }

    @Override
    public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, ScheduleSavePayload p) {
        YearMonth month = MonthUtil.parse(p.month());
        YearMonth currentMonth = YearMonth.from(ctx.getToday());
        SchedulePlan plan = schedulePlanner.plan(ctx.getTeacherId(), p.subjectId(), month, p.toRequests(),
                ctx.getToday(), currentMonth);
        List<AgentScheduleItemVO> items = new ArrayList<>();
        for (SchedulePlanItem item : plan.getItems()) {
            items.add(AgentScheduleItemVO.builder().clientId(item.getClientId()).type(item.getType())
                    .typeLabel(item.getTypeLabel()).lessonId(item.getLessonId())
                    .originLessonId(item.getOriginLessonId()).studentId(item.getStudentId())
                    .studentName(item.getStudentName())
                    .date(item.getDate() == null ? null : item.getDate().toString()).slotId(item.getSlotId())
                    .slotName(item.getSlotName())
                    .fromDate(item.getFromDate() == null ? null : item.getFromDate().toString())
                    .fromSlotId(item.getFromSlotId()).fromSlotName(item.getFromSlotName())
                    .description(item.getDescription()).executable(item.isExecutable()).build());
        }
        List<AgentScheduleConflictVO> conflicts = new ArrayList<>();
        for (ScheduleConflictVO c : plan.getConflicts()) {
            conflicts.add(AgentScheduleConflictVO.builder().clientId(c.clientId()).type(c.type())
                    .lessonId(c.lessonId()).originLessonId(c.originLessonId())
                    .date(c.date() == null ? null : c.date().toString()).slotId(c.slotId()).studentId(c.studentId())
                    .reason(c.reason()).reasonLabel(c.reasonLabel()).occupant(occupant(c.occupant())).build());
        }
        List<String> affectedBillMonths = new ArrayList<>(plan.getAffectedBillMonths());
        affectedBillMonths.sort(Comparator.naturalOrder());
        int executable = 0;
        for (SchedulePlanItem item : plan.getItems()) {
            if (item.isExecutable()) {
                executable++;
            }
        }
        AgentSchedulePreviewVO schedule = AgentSchedulePreviewVO.builder().subjectId(plan.getSubjectId())
                .subjectName(plan.getSubjectName()).month(plan.getMonthText()).items(items).conflicts(conflicts)
                .affectedBillMonths(affectedBillMonths).build();
        List<AgentImpactVO> impacts = new ArrayList<>();
        impacts.add(AgentImpactVO.builder().type("AFFECTED_STUDENTS").label("影响学生")
                .description("涉及学生 " + plan.getAffectedStudentIds().size() + " 人")
                .count(plan.getAffectedStudentIds().size()).build());
        impacts.add(AgentImpactVO.builder().type("BILL_MONTHS").label("重算账单月份")
                .description("确认后将重算/生成 " + String.join("、", affectedBillMonths) + " 的收费单")
                .month(plan.getMonthText()).count(affectedBillMonths.size()).build());
        impacts.add(AgentImpactVO.builder().type("CONFLICTS").label("冲突项")
                .description("可执行 " + executable + " 项，冲突 " + conflicts.size() + " 项")
                .count(conflicts.size()).build());
        List<String> warnings = new ArrayList<>();
        if (!conflicts.isEmpty()) {
            warnings.add("有 " + conflicts.size() + " 项变更存在冲突，确认后这些项不会保存");
        }
        if (executable == 0) {
            warnings.add("没有任何可执行的变更，确认后不会保存任何排课变更");
        }
        return AgentActionPreviewVO.builder().title("保存排课变更")
                .summary("将保存 " + plan.getSubjectName() + " " + plan.getMonthText() + " 的排课变更：可执行 "
                        + executable + " 项，冲突 " + conflicts.size() + " 项")
                .targetType("SCHEDULE").targetId(plan.getSubjectId())
                .targetLabel(plan.getSubjectName() + " · " + plan.getMonthText())
                .changes(new ArrayList<>()).impacts(impacts).warnings(warnings).schedule(schedule).build();
    }

    @Override
    public ActionBusinessResult execute(AgentActionExecutionContext ctx, ScheduleSavePayload p) {
        ScheduleSaveResultVO result = scheduleService.save(ctx.getTeacherId(), ctx.getSource(),
                new ScheduleSaveRequest(p.subjectId(), p.month(), p.toRequests()));
        int saved = result.saved() == null ? 0 : result.saved().size();
        int conflicts = result.conflicts() == null ? 0 : result.conflicts().size();
        if (saved == 0) {
            return ActionBusinessResult.failed(result, ErrorCode.AGENT_ACTION_INVALID, "排课未能保存任何变更");
        }
        if (conflicts > 0) {
            return ActionBusinessResult.partial(result);
        }
        return ActionBusinessResult.success(result);
    }

    @Override
    public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, ScheduleSavePayload p) {
        ScheduleSaveResultVO r = (ScheduleSaveResultVO) businessResult;
        int saved = r.saved() == null ? 0 : r.saved().size();
        int conflicts = r.conflicts() == null ? 0 : r.conflicts().size();
        LinkedHashSet<String> months = new LinkedHashSet<>();
        if (r.bills() != null) {
            for (BillGenerateEntryVO bill : r.bills()) {
                if (bill != null && bill.month() != null && !bill.month().isBlank()) {
                    months.add(bill.month());
                }
            }
        }
        List<AgentResultFieldVO> fields = List.of(new AgentResultFieldVO("已保存变更", String.valueOf(saved)),
                new AgentResultFieldVO("冲突项", String.valueOf(conflicts)),
                new AgentResultFieldVO("账单重算月份",
                        months.isEmpty() ? "无" : String.join("、", months)));
        List<AgentResultObjectVO> objects = new ArrayList<>();
        for (SavedChangeVO change : r.saved() == null ? List.<SavedChangeVO>of() : r.saved()) {
            Long id = change.newLessonId() != null ? change.newLessonId() : change.lessonId();
            if (id != null) {
                objects.add(new AgentResultObjectVO("LESSON", id, String.valueOf(change.type())));
            }
        }
        String summary = saved == 0 ? "排课未能保存任何变更"
                : (conflicts > 0 ? "已保存 " + saved + " 项变更，另有 " + conflicts + " 项冲突未保存"
                : "已保存 " + saved + " 项排课变更");
        return AgentActionResultVO.builder().summary(summary).fields(fields).objects(objects).schedule(r).build();
    }
}
