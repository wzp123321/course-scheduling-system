package com.css.slot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.slot.dto.SlotSaveRequest;
import com.css.slot.dto.SlotSortRequest;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.SlotMapper;
import com.css.slot.vo.SlotVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 时段模板服务（tasks 3.4）：无启用状态，plannedMinutes 由起止时间推导；
 * 增删改只动 slot 表，不触碰任何已生成课次的时段快照（slotName/slotStart/slotEnd/plannedMinutes）。
 * 数据隔离：所有查询/更新/删除均带 teacher_id 条件，非本人时段统一 40401。
 */
@Service
public class SlotService {

    /** 严格 "HH:mm"（00:00–23:59），拒绝 9:00 / 24:00 / 09:60 等。 */
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);

    private static final int NAME_MIN_LENGTH = 1;
    private static final int NAME_MAX_LENGTH = 10;

    private final SlotMapper slotMapper;
    private final TeacherWriteLock teacherWriteLock;

    public SlotService(SlotMapper slotMapper, TeacherWriteLock teacherWriteLock) {
        this.slotMapper = slotMapper;
        this.teacherWriteLock = teacherWriteLock;
    }

    /** 当前教师全部时段模板：sort_order ASC, id ASC。 */
    public List<SlotVO> list(Long teacherId) {
        List<Slot> slots = slotMapper.selectList(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getTeacherId, teacherId)
                .orderByAsc(Slot::getSortOrder)
                .orderByAsc(Slot::getId));
        return slots.stream().map(this::toVO).toList();
    }

    /** 新增时段：sortOrder = 当前最大 sort_order + 1（无则 1）。 */
    @Transactional(rollbackFor = Exception.class)
    public SlotVO create(Long teacherId, SlotSaveRequest req) {
        teacherWriteLock.lock(teacherId);
        LocalTime[] range = validateSaveRequest(teacherId, null, req);
        LocalTime start = range[0];
        LocalTime end = range[1];

        Slot slot = new Slot();
        slot.setTeacherId(teacherId);
        slot.setName(req.name());
        slot.setStartTime(start);
        slot.setEndTime(end);
        slot.setSortOrder(nextSortOrder(teacherId));
        slotMapper.insert(slot);
        return toVO(slot);
    }

    /** 编辑时段（全量覆盖 name/startTime/endTime）：排序值不变，不改任何历史课次快照。 */
    @Transactional(rollbackFor = Exception.class)
    public SlotVO update(Long teacherId, Long slotId, SlotSaveRequest req) {
        teacherWriteLock.lock(teacherId);
        Slot existing = assertOwned(teacherId, slotId);
        LocalTime[] range = validateSaveRequest(teacherId, existing.getId(), req);
        LocalTime start = range[0];
        LocalTime end = range[1];

        int rows = slotMapper.update(null, new LambdaUpdateWrapper<Slot>()
                .eq(Slot::getId, existing.getId())
                .eq(Slot::getTeacherId, teacherId)
                .set(Slot::getName, req.name())
                .set(Slot::getStartTime, start)
                .set(Slot::getEndTime, end));
        if (rows != 1) {
            throw BizException.notFound("时段");
        }
        return toVO(assertOwned(teacherId, slotId));
    }

    /** 删除时段模板：仅删 slot 行，不修改任何已生成课次（lesson 保留原快照与 slot_id）。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long teacherId, Long slotId) {
        teacherWriteLock.lock(teacherId);
        Slot existing = assertOwned(teacherId, slotId);
        int rows = slotMapper.delete(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getId, existing.getId())
                .eq(Slot::getTeacherId, teacherId));
        if (rows != 1) {
            throw BizException.notFound("时段");
        }
    }

    /**
     * 时段排序：slotIds 必须恰好是当前教师全部时段 ID 的一个排列（缺失/多余/重复/非本人 → 40001）；
     * 按数组下标重写 sort_order = index + 1，返回重排后的列表。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<SlotVO> sort(Long teacherId, SlotSortRequest req) {
        teacherWriteLock.lock(teacherId);
        List<Long> slotIds = validateSortRequest(teacherId, req);
        for (int i = 0; i < slotIds.size(); i++) {
            int rows = slotMapper.update(null, new LambdaUpdateWrapper<Slot>()
                    .eq(Slot::getId, slotIds.get(i))
                    .eq(Slot::getTeacherId, teacherId)
                    .set(Slot::getSortOrder, i + 1));
            if (rows != 1) {
                throw BizException.notFound("时段");
            }
        }
        return list(teacherId);
    }

    /**
     * 排序请求的只读校验（排序与助手预览共用）：slotIds 必须恰好是当前教师全部时段 ID 的一个排列；
     * 返回校验后的 slotIds。
     */
    public List<Long> validateSortRequest(Long teacherId, SlotSortRequest req) {
        if (req == null || req.slotIds() == null || req.slotIds().isEmpty()) {
            throw BizException.param("slotIds", "时段 ID 列表不能为空");
        }
        List<Long> slotIds = req.slotIds();
        Set<Long> requested = new HashSet<>();
        for (Long id : slotIds) {
            if (id == null) {
                throw BizException.param("slotIds", "时段 ID 不能为空");
            }
            if (!requested.add(id)) {
                throw BizException.param("slotIds", "时段 ID 不能重复");
            }
        }
        List<Slot> ownedSlots = slotMapper.selectList(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getTeacherId, teacherId));
        Set<Long> ownedIds = ownedSlots.stream().map(Slot::getId).collect(Collectors.toSet());
        if (ownedIds.size() != slotIds.size() || !ownedIds.equals(requested)) {
            throw BizException.param("slotIds", "时段 ID 必须为当前教师全部时段 ID 的排列");
        }
        return slotIds;
    }

    /**
     * 新增/编辑时段请求的只读校验（与 create/update 共用）：名称、起止格式与先后关系；
     * 返回解析后的 [start, end]。不访问数据库。
     */
    public LocalTime[] validateSaveRequest(SlotSaveRequest req) {
        validateRequest(req);
        LocalTime start = parseTime(req.startTime(), "startTime");
        LocalTime end = parseTime(req.endTime(), "endTime");
        validateTimeRange(start, end);
        return new LocalTime[]{start, end};
    }

    /**
     * 教师维度的新增/编辑校验：在基础校验之外检查与当前教师其他时段模板不重叠（编辑排除自身）。
     * 新增、保存与助手预览共用，相邻端点不算重叠。
     */
    public LocalTime[] validateSaveRequest(Long teacherId, Long excludeSlotId, SlotSaveRequest req) {
        LocalTime[] range = validateSaveRequest(req);
        List<Slot> others = slotMapper.selectList(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getTeacherId, teacherId));
        for (Slot other : others) {
            if (excludeSlotId != null && excludeSlotId.equals(other.getId())) {
                continue;
            }
            if (overlaps(range[0], range[1], other.getStartTime(), other.getEndTime())) {
                throw BizException.param("startTime",
                        "与已有时段「" + other.getName() + "」（" + other.getStartTime() + "-"
                                + other.getEndTime() + "）时间重叠");
            }
        }
        return range;
    }

    private boolean overlaps(LocalTime aStart, LocalTime aEnd, LocalTime bStart, LocalTime bEnd) {
        if (aStart == null || aEnd == null || bStart == null || bEnd == null) {
            return false;
        }
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    /** 归属校验：时段不存在或非当前教师 → 40401（不区分，避免泄露存在性）。 */
    public Slot assertOwned(Long teacherId, Long slotId) {
        Slot slot = slotId == null ? null : slotMapper.selectOne(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getId, slotId)
                .eq(Slot::getTeacherId, teacherId));
        if (slot == null) {
            throw BizException.notFound("时段");
        }
        return slot;
    }

    /** 计划时长（分钟）= Duration.between(start, end).toMinutes()；调用方保证 end > start。 */
    public int plannedMinutes(LocalTime start, LocalTime end) {
        return (int) Duration.between(start, end).toMinutes();
    }

    private int nextSortOrder(Long teacherId) {
        Integer max = slotMapper.selectMaxSortOrder(teacherId);
        return (max == null ? 0 : max) + 1;
    }

    /** 服务层兜底校验（Controller 已由 @Valid 触发，直接调用服务时同样生效）。 */
    private void validateRequest(SlotSaveRequest req) {
        if (req == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        String name = req.name();
        if (name == null || name.isBlank()) {
            throw BizException.param("name", "时段名称不能为空");
        }
        if (name.length() < NAME_MIN_LENGTH || name.length() > NAME_MAX_LENGTH) {
            throw BizException.param("name", "时段名称长度须为 1–10 个字符");
        }
    }

    private LocalTime parseTime(String value, String field) {
        if (value == null || value.isBlank()) {
            throw BizException.param(field, "不能为空");
        }
        try {
            return LocalTime.parse(value, HH_MM);
        } catch (DateTimeParseException ex) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, "时间格式非法，须为 HH:mm");
        }
    }

    private void validateTimeRange(LocalTime start, LocalTime end) {
        if (!start.isBefore(end)) {
            throw BizException.param("endTime", "结束时间必须晚于开始时间");
        }
    }

    private SlotVO toVO(Slot slot) {
        return new SlotVO(
                slot.getId(),
                slot.getName(),
                slot.getStartTime(),
                slot.getEndTime(),
                plannedMinutes(slot.getStartTime(), slot.getEndTime()),
                slot.getSortOrder() == null ? 0 : slot.getSortOrder());
    }
}
