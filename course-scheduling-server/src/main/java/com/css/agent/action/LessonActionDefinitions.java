package com.css.agent.action;

import com.css.agent.action.payload.LessonCompletePayload;
import com.css.agent.action.payload.LessonCorrectPayload;
import com.css.agent.action.payload.LessonLeavePayload;
import com.css.agent.action.payload.LessonNoteDraft;
import com.css.agent.action.payload.LessonNotePayload;
import com.css.agent.action.payload.LessonPartialPayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentFieldChangeVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.agent.vo.AgentLessonPreviewVO;
import com.css.agent.vo.AgentResultFieldVO;
import com.css.agent.vo.AgentResultObjectVO;
import com.css.common.enums.LessonStatus;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.dto.LessonCompleteRequest;
import com.css.lesson.dto.LessonCorrectRequest;
import com.css.lesson.dto.LessonLeaveRequest;
import com.css.lesson.dto.LessonNoteRequest;
import com.css.lesson.dto.LessonPartialRequest;
import com.css.lesson.entity.Lesson;
import com.css.lesson.service.LessonService;
import com.css.lesson.service.LessonTransitionRules;
import com.css.lesson.vo.LessonActionVO;
import com.css.lesson.vo.LessonDetailVO;
import com.css.lesson.vo.LessonNoteVO;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 课次完成/部分/请假/纠错/课后记录：预览与执行都复用 LessonTransitionRules 与 LessonService 校验。 */
public class LessonActionDefinitions {

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    static String label(String code) {
        if (LessonStatus.COMPLETED.getCode().equals(code)) {
            return "已完成";
        }
        if (LessonStatus.PARTIAL.getCode().equals(code)) {
            return "部分上课";
        }
        if (LessonStatus.LEAVE.getCode().equals(code)) {
            return "请假";
        }
        if (LessonStatus.PENDING.getCode().equals(code)) {
            return "待上课";
        }
        if (LessonStatus.DEFERRED_PENDING.getCode().equals(code)) {
            return "顺延待排";
        }
        return code;
    }

    static LessonNoteRequest noteReq(LessonNoteDraft draft) {
        return draft == null ? null : new LessonNoteRequest(draft.content(), draft.homework(), draft.feedback());
    }

    static void assertNoteText(String content, String homework, String feedback) {
        LessonNoteRequest req = new LessonNoteRequest(content, homework, feedback);
        if (req.toCommand().isBlank()) {
            throw BizException.param("content", "内容、作业、反馈至少填写一项");
        }
    }

    static AgentLessonPreviewVO lessonNode(LessonDetailVO d, String afterStatus, Integer actual, Integer shortMinutes,
                                           Integer unitPrice, Integer deduction, List<String> warnings) {
        String afterLabel = label(afterStatus);
        return AgentLessonPreviewVO.builder().lessonId(d.id()).studentId(d.studentId()).studentName(d.studentName())
                .subjectName(d.subjectName()).date(d.lessonDate() == null ? null : d.lessonDate().toString())
                .slotName(d.slotName()).beforeStatus(d.status()).beforeStatusLabel(d.statusLabel())
                .afterStatus(afterStatus).afterStatusLabel(afterLabel).plannedMinutes(d.plannedMinutes())
                .actualMinutes(actual).shortMinutes(shortMinutes).unitPrice(unitPrice).deductionAmount(deduction)
                .warnings(new ArrayList<>(warnings)).build();
    }

    static AgentActionResultVO lessonResult(LessonActionVO vo, String summaryPrefix) {
        LessonDetailVO d = vo.lesson();
        List<AgentResultFieldVO> fields = new ArrayList<>();
        fields.add(new AgentResultFieldVO("课次ID", String.valueOf(d.id())));
        fields.add(new AgentResultFieldVO("状态", d.statusLabel()));
        fields.add(new AgentResultFieldVO("学生", d.studentName()));
        fields.add(new AgentResultFieldVO("学科", d.subjectName()));
        if (d.actualMinutes() != null) {
            fields.add(new AgentResultFieldVO("实上时长", d.actualMinutes() + " 分钟"));
        }
        if (d.shortMinutes() != null) {
            fields.add(new AgentResultFieldVO("少上时长", d.shortMinutes() + " 分钟"));
        }
        if (d.deductionAmount() != null) {
            fields.add(new AgentResultFieldVO("折价金额", d.deductionAmount() + " 分"));
        }
        List<AgentResultObjectVO> objects = new ArrayList<>();
        objects.add(new AgentResultObjectVO("LESSON", d.id(), d.slotName()));
        if (vo.deferredLessonId() != null) {
            objects.add(new AgentResultObjectVO("LESSON", vo.deferredLessonId(), "顺延待排"));
        }
        if (vo.cancelledDeferredLessonId() != null) {
            objects.add(new AgentResultObjectVO("LESSON", vo.cancelledDeferredLessonId(), "已取消顺延待排"));
        }
        return AgentActionResultVO.builder().summary(summaryPrefix + "：" + d.studentName() + " " + d.subjectName()
                + "，当前状态 " + d.statusLabel()).fields(fields).objects(objects).build();
    }

    private static AgentActionPreviewVO basePreview(String title, String summary, String targetType, Long targetId,
                                                    String targetLabel, List<AgentFieldChangeVO> changes,
                                                    List<AgentImpactVO> impacts, List<String> warnings,
                                                    AgentLessonPreviewVO lesson) {
        return AgentActionPreviewVO.builder().title(title).summary(summary).targetType(targetType).targetId(targetId)
                .targetLabel(targetLabel).changes(changes).impacts(impacts).warnings(warnings).lesson(lesson).build();
    }

    private static AgentActionPreviewVO pendingPreview(LessonService lessonService, LessonTransitionRules rules,
                                                       AgentActionPreviewContext ctx, Long lessonId, String actionLabel,
                                                       String afterStatus, Integer actual, Integer shortMinutes,
                                                       Integer unitPrice, Integer deduction, String summary,
                                                       List<AgentFieldChangeVO> changes, List<String> warnings) {
        Lesson lesson = lessonService.assertOwned(ctx.getTeacherId(), lessonId);
        lessonService.assertOperableNow(lesson, ctx.getToday());
        rules.assertPendingNotPaused(lesson);
        LessonDetailVO d = lessonService.detail(ctx.getTeacherId(), lessonId);
        AgentLessonPreviewVO node = lessonNode(d, afterStatus, actual, shortMinutes, unitPrice, deduction, warnings);
        List<AgentFieldChangeVO> all = new ArrayList<>();
        all.add(new AgentFieldChangeVO("status", "课次状态", d.statusLabel(), label(afterStatus)));
        if (actual != null) {
            all.add(new AgentFieldChangeVO("actualMinutes", "实上时长",
                    d.actualMinutes() == null ? null : d.actualMinutes() + " 分钟", actual + " 分钟"));
        }
        if (shortMinutes != null && shortMinutes > 0) {
            all.add(new AgentFieldChangeVO("shortMinutes", "少上时长", null, shortMinutes + " 分钟"));
        }
        if (deduction != null && deduction > 0) {
            all.add(new AgentFieldChangeVO("deductionAmount", "折价金额", null, deduction + " 分"));
        }
        all.addAll(changes);
        List<AgentImpactVO> impacts = new ArrayList<>();
        impacts.add(AgentImpactVO.builder().type("STATUS").label("课次状态")
                .description("课次状态由「" + d.statusLabel() + "」变更为「" + label(afterStatus) + "」")
                .studentId(d.studentId()).studentName(d.studentName()).build());
        if (deduction != null && unitPrice != null) {
            impacts.add(AgentImpactVO.builder().type("DEDUCTION").label("少上折价")
                    .description("少上 " + shortMinutes + " 分钟，按服务端单价 " + unitPrice + " 分/节折价 " + deduction + " 分")
                    .studentId(d.studentId()).studentName(d.studentName()).amountCents(deduction).build());
        }
        return basePreview(actionLabel, summary, "LESSON", d.id(),
                d.studentName() + " · " + d.subjectName() + " · " + nvl(d.slotName()), all, impacts, warnings, node);
    }

    @Component
    public static class LessonCompleteDefinition implements ExecutableActionDefinition<LessonCompletePayload> {
        private final LessonService lessonService;
        private final LessonTransitionRules rules;

        public LessonCompleteDefinition(LessonService lessonService, LessonTransitionRules rules) {
            this.lessonService = lessonService;
            this.rules = rules;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.LESSON_COMPLETE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.WORKBENCH);
        }

        @Override
        public Class<LessonCompletePayload> payloadType() {
            return LessonCompletePayload.class;
        }

        @Override
        public ActionTarget target(LessonCompletePayload p) {
            return new ActionTarget("LESSON", p.lessonId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, LessonCompletePayload p) {
            Lesson lesson = lessonService.assertOwned(ctx.getTeacherId(), p.lessonId());
            int planned = rules.plannedMinutes(lesson);
            return pendingPreview(lessonService, rules, ctx, p.lessonId(), "完成课次", "COMPLETED", planned, 0,
                    null, null, "将课次标记为已完成（实上 " + planned + " 分钟）", new ArrayList<>(),
                    new ArrayList<String>());
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, LessonCompletePayload p) {
            LessonActionVO vo = lessonService.complete(ctx.getTeacherId(), ctx.getSource(), p.lessonId(),
                    new LessonCompleteRequest(p.remark(), null, noteReq(p.note())));
            return ActionBusinessResult.success(vo);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, LessonCompletePayload p) {
            return lessonResult((LessonActionVO) businessResult, "已完成课次");
        }
    }

    @Component
    public static class LessonPartialDefinition implements ExecutableActionDefinition<LessonPartialPayload> {
        private final LessonService lessonService;
        private final LessonTransitionRules rules;

        public LessonPartialDefinition(LessonService lessonService, LessonTransitionRules rules) {
            this.lessonService = lessonService;
            this.rules = rules;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.LESSON_PARTIAL;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.WORKBENCH);
        }

        @Override
        public Class<LessonPartialPayload> payloadType() {
            return LessonPartialPayload.class;
        }

        @Override
        public ActionTarget target(LessonPartialPayload p) {
            return new ActionTarget("LESSON", p.lessonId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, LessonPartialPayload p) {
            Lesson lesson = lessonService.assertOwned(ctx.getTeacherId(), p.lessonId());
            lessonService.assertOperableNow(lesson, ctx.getToday());
            rules.assertPendingNotPaused(lesson);
            if (p.actualMinutes() == null) {
                throw BizException.param("actualMinutes", "实上时长不能为空");
            }
            LessonTransitionRules.PartialLessonCalculation calc = rules.calculatePartial(lesson, p.actualMinutes());
            List<String> warnings = new ArrayList<>();
            warnings.add("少上 " + calc.shortMinutes() + " 分钟，将按单价 " + calc.unitPrice() + " 分/节折价 "
                    + calc.deductionAmount() + " 分");
            return pendingPreview(lessonService, rules, ctx, p.lessonId(), "部分上课", "PARTIAL",
                    calc.actualMinutes(), calc.shortMinutes(), calc.unitPrice(), calc.deductionAmount(),
                    "将课次标记为部分上课：计划 " + calc.plannedMinutes() + " 分钟，实上 " + calc.actualMinutes()
                            + " 分钟，少上 " + calc.shortMinutes() + " 分钟，折价 " + calc.deductionAmount() + " 分",
                    new ArrayList<>(), warnings);
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, LessonPartialPayload p) {
            LessonActionVO vo = lessonService.partial(ctx.getTeacherId(), ctx.getSource(), p.lessonId(),
                    new LessonPartialRequest(p.actualMinutes(), p.remark(), null, noteReq(p.note())));
            return ActionBusinessResult.success(vo);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, LessonPartialPayload p) {
            return lessonResult((LessonActionVO) businessResult, "已登记部分上课");
        }
    }

    @Component
    public static class LessonLeaveDefinition implements ExecutableActionDefinition<LessonLeavePayload> {
        private final LessonService lessonService;
        private final LessonTransitionRules rules;
        private final DictService dictService;

        public LessonLeaveDefinition(LessonService lessonService, LessonTransitionRules rules, DictService dictService) {
            this.lessonService = lessonService;
            this.rules = rules;
            this.dictService = dictService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.LESSON_LEAVE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.WORKBENCH);
        }

        @Override
        public Class<LessonLeavePayload> payloadType() {
            return LessonLeavePayload.class;
        }

        @Override
        public ActionTarget target(LessonLeavePayload p) {
            return new ActionTarget("LESSON", p.lessonId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, LessonLeavePayload p) {
            String reasonType = dictService.requireAttendanceReasonType(p.reasonType());
            String reasonDetail = dictService.requireAttendanceReasonDetail(p.reasonDetail());
            String reasonLabel = dictService.labelOf(DictType.ATTENDANCE_REASON, reasonType);
            List<String> warnings = new ArrayList<>();
            warnings.add("将生成本课次的顺延待排记录，原课次标记为请假");
            warnings.add("原因：" + reasonLabel + " · " + reasonDetail);
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            changes.add(new AgentFieldChangeVO("reasonType", "原因类目", null, reasonLabel));
            changes.add(new AgentFieldChangeVO("reasonDetail", "原因说明", null, reasonDetail));
            return pendingPreview(lessonService, rules, ctx, p.lessonId(), "课次请假", "LEAVE", null, null, null,
                    null, "将课次标记为请假并生成顺延待排记录", changes, warnings);
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, LessonLeavePayload p) {
            LessonActionVO vo = lessonService.leave(ctx.getTeacherId(), ctx.getSource(), p.lessonId(),
                    new LessonLeaveRequest(p.remark(), null, p.reasonType(), p.reasonDetail()));
            return ActionBusinessResult.success(vo);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, LessonLeavePayload p) {
            return lessonResult((LessonActionVO) businessResult, "已登记请假");
        }
    }

    @Component
    public static class LessonCorrectDefinition implements ExecutableActionDefinition<LessonCorrectPayload> {
        private final LessonService lessonService;
        private final LessonTransitionRules rules;
        private final DictService dictService;

        public LessonCorrectDefinition(LessonService lessonService, LessonTransitionRules rules, DictService dictService) {
            this.lessonService = lessonService;
            this.rules = rules;
            this.dictService = dictService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.LESSON_CORRECT;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<LessonCorrectPayload> payloadType() {
            return LessonCorrectPayload.class;
        }

        @Override
        public ActionTarget target(LessonCorrectPayload p) {
            return new ActionTarget("LESSON", p.lessonId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, LessonCorrectPayload p) {
            Lesson lesson = lessonService.assertOwned(ctx.getTeacherId(), p.lessonId());
            if (p.targetStatus() == null || p.targetStatus().isBlank()) {
                throw BizException.param("targetStatus", "目标状态不能为空");
            }
            String target = p.targetStatus().trim();
            if (LessonStatus.PARTIAL.getCode().equals(target) && p.actualMinutes() == null) {
                throw BizException.param("actualMinutes", "改判部分上课时实上时长不能为空");
            }
            rules.assertCorrectionAllowed(lesson, target, p.actualMinutes());
            LessonDetailVO d = lessonService.detail(ctx.getTeacherId(), p.lessonId());
            int planned = rules.plannedMinutes(lesson);
            Integer actual = null;
            Integer shortMinutes = null;
            Integer unitPrice = null;
            Integer deduction = null;
            List<String> warnings = new ArrayList<>();
            String reasonLabel = null;
            String reasonDetail = null;
            if (LessonStatus.COMPLETED.getCode().equals(target)) {
                rules.requireDeferredChild(lesson);
                actual = planned;
                shortMinutes = 0;
            } else if (LessonStatus.PARTIAL.getCode().equals(target)) {
                rules.requireDeferredChild(lesson);
                LessonTransitionRules.PartialLessonCalculation calc = rules.calculatePartial(lesson, p.actualMinutes());
                actual = calc.actualMinutes();
                shortMinutes = calc.shortMinutes();
                unitPrice = calc.unitPrice();
                deduction = calc.deductionAmount();
                warnings.add("改判部分上课将取消顺延待排记录，少上 " + calc.shortMinutes() + " 分钟，折价 "
                        + calc.deductionAmount() + " 分");
            } else if (LessonStatus.LEAVE.getCode().equals(target)) {
                String reasonType = dictService.requireAttendanceReasonType(p.reasonType());
                reasonDetail = dictService.requireAttendanceReasonDetail(p.reasonDetail());
                reasonLabel = dictService.labelOf(DictType.ATTENDANCE_REASON, reasonType);
                warnings.add("原因：" + reasonLabel + " · " + reasonDetail);
                warnings.add("改判请假将生成顺延待排记录");
            }
            AgentLessonPreviewVO node = lessonNode(d, target, actual, shortMinutes, unitPrice, deduction, warnings);
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            changes.add(new AgentFieldChangeVO("status", "课次状态", d.statusLabel(), label(target)));
            if (actual != null) {
                changes.add(new AgentFieldChangeVO("actualMinutes", "实上时长",
                        d.actualMinutes() == null ? null : d.actualMinutes() + " 分钟", actual + " 分钟"));
            }
            if (deduction != null) {
                changes.add(new AgentFieldChangeVO("deductionAmount", "折价金额",
                        d.deductionAmount() == null ? null : d.deductionAmount() + " 分", deduction + " 分"));
            }
            if (reasonLabel != null) {
                changes.add(new AgentFieldChangeVO("reasonType", "原因类目", null, reasonLabel));
                changes.add(new AgentFieldChangeVO("reasonDetail", "原因说明", null, reasonDetail));
            }
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("STATUS").label("课次状态")
                    .description("纠错将课次状态由「" + d.statusLabel() + "」改判为「" + label(target) + "」")
                    .studentId(d.studentId()).studentName(d.studentName()).build());
            if (deduction != null) {
                impacts.add(AgentImpactVO.builder().type("DEDUCTION").label("少上折价")
                        .description("改判后折价 " + deduction + " 分").studentId(d.studentId())
                        .studentName(d.studentName()).amountCents(deduction).build());
            }
            return basePreview("课次纠错", "将课次由「" + d.statusLabel() + "」改判为「" + label(target) + "」",
                    "LESSON", d.id(), d.studentName() + " · " + d.subjectName() + " · " + nvl(d.slotName()),
                    changes, impacts, warnings, node);
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, LessonCorrectPayload p) {
            LessonActionVO vo = lessonService.correct(ctx.getTeacherId(), ctx.getSource(), p.lessonId(),
                    new LessonCorrectRequest(p.targetStatus(), p.actualMinutes(), p.remark(), null, noteReq(p.note()),
                            p.reasonType(), p.reasonDetail()));
            return ActionBusinessResult.success(vo);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, LessonCorrectPayload p) {
            return lessonResult((LessonActionVO) businessResult, "已完成课次纠错");
        }
    }

    @Component
    public static class LessonNoteCreateDefinition implements ExecutableActionDefinition<LessonNotePayload> {
        private final LessonService lessonService;
        private final LessonTransitionRules rules;

        public LessonNoteCreateDefinition(LessonService lessonService, LessonTransitionRules rules) {
            this.lessonService = lessonService;
            this.rules = rules;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.LESSON_NOTE_CREATE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN, AgentArea.WORKBENCH);
        }

        @Override
        public Class<LessonNotePayload> payloadType() {
            return LessonNotePayload.class;
        }

        @Override
        public ActionTarget target(LessonNotePayload p) {
            return new ActionTarget("LESSON", p.lessonId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, LessonNotePayload p) {
            assertNoteText(p.content(), p.homework(), p.feedback());
            Lesson lesson = lessonService.assertOwned(ctx.getTeacherId(), p.lessonId());
            rules.assertNoteWritable(lesson);
            LessonDetailVO d = lessonService.detail(ctx.getTeacherId(), p.lessonId());
            if (d.note() != null) {
                throw BizException.of(ErrorCode.NOTE_EXISTS);
            }
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            changes.add(new AgentFieldChangeVO("content", "本节课内容", null, nvl(p.content())));
            changes.add(new AgentFieldChangeVO("homework", "作业", null, nvl(p.homework())));
            changes.add(new AgentFieldChangeVO("feedback", "简要反馈", null, nvl(p.feedback())));
            List<String> warnings = new ArrayList<>();
            warnings.add("将新增课后记录，内容会作为课后记录保存（不等同于操作日志备注）");
            AgentLessonPreviewVO node = lessonNode(d, d.status(), d.actualMinutes(), d.shortMinutes(), null,
                    d.deductionAmount(), warnings);
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("NOTE").label("课后记录").description("新增课后记录 1 条")
                    .studentId(d.studentId()).studentName(d.studentName()).count(1).build());
            return basePreview("新增课后记录", "将为课次新增课后记录", "LESSON", d.id(),
                    d.studentName() + " · " + d.subjectName() + " · " + nvl(d.slotName()), changes, impacts, warnings,
                    node);
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, LessonNotePayload p) {
            LessonNoteVO vo = lessonService.createNote(ctx.getTeacherId(), p.lessonId(),
                    new LessonNoteRequest(p.content(), p.homework(), p.feedback()));
            return ActionBusinessResult.success(vo);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, LessonNotePayload p) {
            LessonNoteVO note = (LessonNoteVO) businessResult;
            return AgentActionResultVO.builder().summary("已新增课次课后记录")
                    .fields(List.of(new AgentResultFieldVO("课次ID", String.valueOf(note.lessonId())),
                            new AgentResultFieldVO("本节课内容", nvl(note.content())),
                            new AgentResultFieldVO("作业", nvl(note.homework())),
                            new AgentResultFieldVO("简要反馈", nvl(note.feedback()))))
                    .objects(List.of(new AgentResultObjectVO("LESSON", note.lessonId(), "课后记录"))).build();
        }
    }

    @Component
    public static class LessonNoteUpdateDefinition implements ExecutableActionDefinition<LessonNotePayload> {
        private final LessonService lessonService;
        private final LessonTransitionRules rules;

        public LessonNoteUpdateDefinition(LessonService lessonService, LessonTransitionRules rules) {
            this.lessonService = lessonService;
            this.rules = rules;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.LESSON_NOTE_UPDATE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN, AgentArea.WORKBENCH);
        }

        @Override
        public Class<LessonNotePayload> payloadType() {
            return LessonNotePayload.class;
        }

        @Override
        public ActionTarget target(LessonNotePayload p) {
            return new ActionTarget("LESSON", p.lessonId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, LessonNotePayload p) {
            assertNoteText(p.content(), p.homework(), p.feedback());
            Lesson lesson = lessonService.assertOwned(ctx.getTeacherId(), p.lessonId());
            LessonDetailVO d = lessonService.detail(ctx.getTeacherId(), p.lessonId());
            if (d.note() == null) {
                throw BizException.notFound("课后记录");
            }
            rules.assertNoteWritable(lesson);
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            add(changes, "content", "本节课内容", d.note().content(), p.content());
            add(changes, "homework", "作业", d.note().homework(), p.homework());
            add(changes, "feedback", "简要反馈", d.note().feedback(), p.feedback());
            List<String> warnings = new ArrayList<>();
            warnings.add("将修改课后记录，内容会作为课后记录保存（不等同于操作日志备注）");
            AgentLessonPreviewVO node = lessonNode(d, d.status(), d.actualMinutes(), d.shortMinutes(), null,
                    d.deductionAmount(), warnings);
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("NOTE").label("课后记录").description("修改课后记录 1 条")
                    .studentId(d.studentId()).studentName(d.studentName()).count(1).build());
            return basePreview("修改课后记录", "将修改课次的课后记录 " + changes.size() + " 项", "LESSON", d.id(),
                    d.studentName() + " · " + d.subjectName() + " · " + nvl(d.slotName()), changes, impacts, warnings,
                    node);
        }

        private static void add(List<AgentFieldChangeVO> changes, String field, String label, String before,
                                String after) {
            String b = nvl(before);
            String a = nvl(after);
            if (!Objects.equals(b, a)) {
                changes.add(new AgentFieldChangeVO(field, label, b, a));
            }
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, LessonNotePayload p) {
            LessonNoteVO vo = lessonService.updateNote(ctx.getTeacherId(), p.lessonId(),
                    new LessonNoteRequest(p.content(), p.homework(), p.feedback()));
            return ActionBusinessResult.success(vo);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, LessonNotePayload p) {
            LessonNoteVO note = (LessonNoteVO) businessResult;
            return AgentActionResultVO.builder().summary("已修改课次课后记录")
                    .fields(List.of(new AgentResultFieldVO("课次ID", String.valueOf(note.lessonId())),
                            new AgentResultFieldVO("本节课内容", nvl(note.content())),
                            new AgentResultFieldVO("作业", nvl(note.homework())),
                            new AgentResultFieldVO("简要反馈", nvl(note.feedback()))))
                    .objects(List.of(new AgentResultObjectVO("LESSON", note.lessonId(), "课后记录"))).build();
        }
    }
}
