package com.css.agent.action;

import com.css.agent.action.payload.SlotSavePayload;
import com.css.agent.action.payload.SlotSortPayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentFieldChangeVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.agent.vo.AgentResultFieldVO;
import com.css.agent.vo.AgentResultObjectVO;
import com.css.slot.dto.SlotSaveRequest;
import com.css.slot.dto.SlotSortRequest;
import com.css.slot.entity.Slot;
import com.css.slot.service.SlotService;
import com.css.slot.vo.SlotVO;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 时段增改删排序的动作定义（共享 SlotService 校验，预览不写）。 */
public class SlotActionDefinitions {

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static SlotSaveRequest req(SlotSavePayload p) {
        return new SlotSaveRequest(p.name(), p.startTime(), p.endTime());
    }

    @Component
    public static class SlotCreateDefinition implements ExecutableActionDefinition<SlotSavePayload> {
        private final SlotService slotService;

        public SlotCreateDefinition(SlotService slotService) {
            this.slotService = slotService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.SLOT_CREATE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<SlotSavePayload> payloadType() {
            return SlotSavePayload.class;
        }

        @Override
        public ActionTarget target(SlotSavePayload p) {
            return new ActionTarget("SLOT", null);
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, SlotSavePayload p) {
            java.time.LocalTime[] range = slotService.validateSaveRequest(ctx.getTeacherId(), null, req(p));
            List<SlotVO> before = slotService.list(ctx.getTeacherId());
            int nextSort = before.stream().mapToInt(SlotVO::sortOrder).max().orElse(0) + 1;
            int minutes = (int) Duration.between(range[0], range[1]).toMinutes();
            List<AgentFieldChangeVO> changes = List.of(
                    new AgentFieldChangeVO("name", "时段名称", null, p.name()),
                    new AgentFieldChangeVO("startTime", "开始时间", null, range[0].toString()),
                    new AgentFieldChangeVO("endTime", "结束时间", null, range[1].toString()),
                    new AgentFieldChangeVO("plannedMinutes", "计划时长", null, minutes + " 分钟"),
                    new AgentFieldChangeVO("sortOrder", "排序顺序", null, String.valueOf(nextSort)));
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("SCHEDULE_ORDER").label("新增时段")
                    .description("新增时段「" + p.name() + "」，排在末尾；不影响任何历史课次快照").count(1).build());
            return AgentActionPreviewVO.builder().title("新增时段")
                    .summary("将新增时段「" + p.name() + "」：" + range[0] + "-" + range[1] + "（" + minutes + " 分钟）")
                    .targetType("SLOT").targetLabel(p.name()).changes(changes).impacts(impacts)
                    .warnings(new ArrayList<>()).build();
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, SlotSavePayload p) {
            return ActionBusinessResult.success(slotService.create(ctx.getTeacherId(), req(p)));
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, SlotSavePayload p) {
            SlotVO vo = (SlotVO) businessResult;
            return AgentActionResultVO.builder().summary("已新增时段「" + vo.name() + "」")
                    .fields(List.of(new AgentResultFieldVO("时段ID", String.valueOf(vo.id())),
                            new AgentResultFieldVO("时段名称", vo.name()),
                            new AgentResultFieldVO("时间", vo.startTime() + "-" + vo.endTime()),
                            new AgentResultFieldVO("排序", String.valueOf(vo.sortOrder()))))
                    .objects(List.of(new AgentResultObjectVO("SLOT", vo.id(), vo.name()))).build();
        }
    }

    @Component
    public static class SlotUpdateDefinition implements ExecutableActionDefinition<SlotSavePayload> {
        private final SlotService slotService;

        public SlotUpdateDefinition(SlotService slotService) {
            this.slotService = slotService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.SLOT_UPDATE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<SlotSavePayload> payloadType() {
            return SlotSavePayload.class;
        }

        @Override
        public ActionTarget target(SlotSavePayload p) {
            return new ActionTarget("SLOT", p.slotId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, SlotSavePayload p) {
            Slot old = slotService.assertOwned(ctx.getTeacherId(), p.slotId());
            java.time.LocalTime[] range = slotService.validateSaveRequest(ctx.getTeacherId(), p.slotId(), req(p));
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            if (!old.getName().equals(p.name())) {
                changes.add(new AgentFieldChangeVO("name", "时段名称", old.getName(), p.name()));
            }
            if (!old.getStartTime().toString().equals(range[0].toString())) {
                changes.add(new AgentFieldChangeVO("startTime", "开始时间", old.getStartTime().toString(), range[0].toString()));
            }
            if (!old.getEndTime().toString().equals(range[1].toString())) {
                changes.add(new AgentFieldChangeVO("endTime", "结束时间", old.getEndTime().toString(), range[1].toString()));
            }
            int planned = (int) Duration.between(range[0], range[1]).toMinutes();
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("AFFECTED_LESSONS").label("历史课次快照")
                    .description("仅修改时段模板；已有课次的时段名/起止快照不受影响").count(1).build());
            return AgentActionPreviewVO.builder().title("编辑时段")
                    .summary("将编辑时段「" + old.getName() + "」：" + range[0] + "-" + range[1] + "（" + planned + " 分钟）")
                    .targetType("SLOT").targetId(old.getId()).targetLabel(p.name()).changes(changes)
                    .impacts(impacts).warnings(new ArrayList<>()).build();
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, SlotSavePayload p) {
            return ActionBusinessResult.success(slotService.update(ctx.getTeacherId(), p.slotId(), req(p)));
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, SlotSavePayload p) {
            SlotVO vo = (SlotVO) businessResult;
            return AgentActionResultVO.builder().summary("已更新时段「" + vo.name() + "」")
                    .fields(List.of(new AgentResultFieldVO("时段ID", String.valueOf(vo.id())),
                            new AgentResultFieldVO("时段名称", vo.name()),
                            new AgentResultFieldVO("时间", vo.startTime() + "-" + vo.endTime())))
                    .objects(List.of(new AgentResultObjectVO("SLOT", vo.id(), vo.name()))).build();
        }
    }

    @Component
    public static class SlotDeleteDefinition implements ExecutableActionDefinition<SlotSavePayload> {
        private final SlotService slotService;

        public SlotDeleteDefinition(SlotService slotService) {
            this.slotService = slotService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.SLOT_DELETE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<SlotSavePayload> payloadType() {
            return SlotSavePayload.class;
        }

        @Override
        public ActionTarget target(SlotSavePayload p) {
            return new ActionTarget("SLOT", p.slotId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, SlotSavePayload p) {
            Slot old = slotService.assertOwned(ctx.getTeacherId(), p.slotId());
            List<AgentFieldChangeVO> changes = List.of(
                    new AgentFieldChangeVO("name", "时段名称", old.getName(), null),
                    new AgentFieldChangeVO("startTime", "开始时间", old.getStartTime().toString(), null),
                    new AgentFieldChangeVO("endTime", "结束时间", old.getEndTime().toString(), null));
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("AFFECTED_LESSONS").label("历史课次")
                    .description("仅删除时段模板；已有课次保留原时段快照与时段 ID，不删除课次").count(1).build());
            return AgentActionPreviewVO.builder().title("删除时段")
                    .summary("将删除时段「" + old.getName() + "」（" + old.getStartTime() + "-" + old.getEndTime() + "）")
                    .targetType("SLOT").targetId(old.getId()).targetLabel(old.getName()).changes(changes)
                    .impacts(impacts).warnings(new ArrayList<>()).build();
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, SlotSavePayload p) {
            slotService.delete(ctx.getTeacherId(), p.slotId());
            return ActionBusinessResult.success(Map.of("slotId", p.slotId(), "name", nvl(p.name())));
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, SlotSavePayload p) {
            return AgentActionResultVO.builder().summary("已删除时段")
                    .fields(List.of(new AgentResultFieldVO("时段ID", String.valueOf(p.slotId()))))
                    .objects(List.of(new AgentResultObjectVO("SLOT", p.slotId(), nvl(p.name())))).build();
        }
    }

    @Component
    public static class SlotSortDefinition implements ExecutableActionDefinition<SlotSortPayload> {
        private final SlotService slotService;

        public SlotSortDefinition(SlotService slotService) {
            this.slotService = slotService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.SLOT_SORT;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<SlotSortPayload> payloadType() {
            return SlotSortPayload.class;
        }

        @Override
        public ActionTarget target(SlotSortPayload p) {
            return new ActionTarget("SLOT_ORDER", null);
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, SlotSortPayload p) {
            List<Long> after = slotService.validateSortRequest(ctx.getTeacherId(), new SlotSortRequest(p.slotIds()));
            List<SlotVO> before = slotService.list(ctx.getTeacherId());
            Map<Long, SlotVO> byId = new LinkedHashMap<>();
            for (SlotVO slot : before) {
                byId.put(slot.id(), slot);
            }
            String beforeNames = before.stream().map(SlotVO::name).collect(Collectors.joining(" → "));
            String afterNames = after.stream().map(id -> byId.get(id).name()).collect(Collectors.joining(" → "));
            String beforeIds = before.stream().map(s -> String.valueOf(s.id())).collect(Collectors.joining(","));
            String afterIds = after.stream().map(String::valueOf).collect(Collectors.joining(","));
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            if (!beforeIds.equals(afterIds)) {
                changes.add(new AgentFieldChangeVO("order", "时段顺序", beforeNames, afterNames));
            }
            for (int i = 0; i < after.size(); i++) {
                SlotVO old = byId.get(after.get(i));
                if (old.sortOrder() != i + 1) {
                    changes.add(new AgentFieldChangeVO("sortOrder." + old.id(), "「" + old.name() + "」排序",
                            String.valueOf(old.sortOrder()), String.valueOf(i + 1)));
                }
            }
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("SCHEDULE_ORDER").label("时段顺序")
                    .description("重排时段模板顺序，不影响历史课次快照").count(after.size()).build());
            return AgentActionPreviewVO.builder().title("调整时段顺序")
                    .summary("将调整 " + after.size() + " 个时段的展示顺序：" + beforeNames + " → " + afterNames)
                    .targetType("SLOT_ORDER").targetLabel("时段顺序").changes(changes).impacts(impacts)
                    .warnings(new ArrayList<>()).build();
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, SlotSortPayload p) {
            return ActionBusinessResult.success(slotService.sort(ctx.getTeacherId(), new SlotSortRequest(p.slotIds())));
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, SlotSortPayload p) {
            @SuppressWarnings("unchecked")
            List<SlotVO> list = (List<SlotVO>) businessResult;
            List<AgentResultObjectVO> objects = new ArrayList<>();
            for (SlotVO slot : list == null ? List.<SlotVO>of() : list) {
                objects.add(new AgentResultObjectVO("SLOT", slot.id(), slot.name()));
            }
            return AgentActionResultVO.builder().summary("已调整 " + objects.size() + " 个时段顺序")
                    .fields(List.of(new AgentResultFieldVO("时段顺序",
                            list == null ? "" : list.stream().map(SlotVO::name).collect(Collectors.joining(" → ")))))
                    .objects(objects).build();
        }
    }
}
