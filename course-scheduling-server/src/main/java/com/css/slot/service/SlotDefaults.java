package com.css.slot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.slot.entity.DefaultSlot;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.DefaultSlotMapper;
import com.css.slot.mapper.SlotMapper;

import java.util.List;

/** 将初始化 SQL 预制的默认时段复制到教师时段模板（仅在该教师尚无时段时执行，幂等）。 */
public final class SlotDefaults {

    private SlotDefaults() {
    }

    public static void seed(SlotMapper slotMapper, DefaultSlotMapper defaultSlotMapper, Long teacherId) {
        Long existing = slotMapper.selectCount(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getTeacherId, teacherId));
        if (existing != null && existing > 0) {
            return;
        }
        List<DefaultSlot> defaults = defaultSlotMapper.selectList(new LambdaQueryWrapper<DefaultSlot>()
                .orderByAsc(DefaultSlot::getSortOrder)
                .orderByAsc(DefaultSlot::getId));
        for (DefaultSlot item : defaults) {
            Slot slot = new Slot();
            slot.setTeacherId(teacherId);
            slot.setName(item.getName());
            slot.setStartTime(item.getStartTime());
            slot.setEndTime(item.getEndTime());
            slot.setSortOrder(item.getSortOrder());
            slotMapper.insert(slot);
        }
    }
}
