package com.css.common.dict;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.dict.entity.DictItem;
import com.css.common.web.BizException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公共字典只读服务。只读白名单类型，不提供教师侧 CRUD；停用项仍参与历史标签解析。
 */
@Service
public class DictService {

    private final DictItemMapper dictItemMapper;

    public DictService(DictItemMapper dictItemMapper) {
        this.dictItemMapper = dictItemMapper;
    }

    public Map<String, List<DictItemVO>> all() {
        Map<String, List<DictItemVO>> result = new LinkedHashMap<>();
        for (DictType type : DictType.values()) {
            result.put(type.getCode(), items(type));
        }
        return result;
    }

    public List<DictItemVO> items(DictType type) {
        return dictItemMapper.selectList(new LambdaQueryWrapper<DictItem>()
                        .eq(DictItem::getDictType, type.getCode())
                        .orderByAsc(DictItem::getSortOrder)
                        .orderByAsc(DictItem::getId))
                .stream()
                .map(item -> new DictItemVO(item.getItemCode(), item.getLabel(),
                        item.getSortOrder() == null ? 0 : item.getSortOrder(),
                        Boolean.TRUE.equals(item.getEnabled())))
                .toList();
    }

    /** 所有字典项的标签（含停用）。键为 dictType + NUL + code，避免不同类型串值。 */
    public Map<String, String> labelMap() {
        Map<String, String> labels = new LinkedHashMap<>();
        for (DictType type : DictType.values()) {
            for (DictItemVO item : items(type)) {
                labels.put(key(type, item.code()), item.label());
            }
        }
        return labels;
    }

    public String labelOf(DictType type, String code) {
        if (type == null || code == null) {
            return null;
        }
        DictItem item = dictItemMapper.selectOne(new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, type.getCode())
                .eq(DictItem::getItemCode, code)
                .last("LIMIT 1"));
        return item == null ? code : item.getLabel();
    }

    public boolean isEnabled(DictType type, String code) {
        if (type == null || code == null) {
            return false;
        }
        Long count = dictItemMapper.selectCount(new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, type.getCode())
                .eq(DictItem::getItemCode, code)
                .eq(DictItem::getEnabled, true));
        return count != null && count > 0;
    }

    /** 写接口的启用项校验；错误统一 40001，调用方事务因此不会落任何变更。 */
    public String requireEnabled(DictType type, String code, String field, String message) {
        String normalized = code == null ? null : code.trim();
        if (normalized == null || normalized.isEmpty() || !isEnabled(type, normalized)) {
            throw BizException.param(field, message);
        }
        return normalized;
    }

    /** 停用的历史项可以继续显示，但写入/筛选新值不得使用。 */
    public boolean exists(DictType type, String code) {
        if (type == null || code == null) {
            return false;
        }
        Long count = dictItemMapper.selectCount(new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, type.getCode())
                .eq(DictItem::getItemCode, code));
        return count != null && count > 0;
    }

    public static String key(DictType type, String code) {
        return type.getCode() + "\u0000" + code;
    }

    public Map<String, String> gradeLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        for (DictItemVO item : items(DictType.GRADE)) {
            labels.put(item.code(), item.label());
        }
        return labels;
    }

    /** 请假/改判请假/暂停必填：原因类目须是已启用的 attendance_reason 项。 */
    public String requireAttendanceReasonType(String code) {
        String normalized = code == null ? null : code.trim();
        if (normalized == null || normalized.isEmpty()
                || !isEnabled(DictType.ATTENDANCE_REASON, normalized)) {
            throw BizException.param("reasonType", "请选择有效的原因类目");
        }
        return normalized;
    }

    /** 请假/改判请假/暂停必填：说明去首尾空白后 1–500 字符。 */
    public String requireAttendanceReasonDetail(String detail) {
        String normalized = detail == null ? null : detail.trim();
        if (normalized == null || normalized.isEmpty()) {
            throw BizException.param("reasonDetail", "请填写原因说明");
        }
        if (normalized.length() > 500) {
            throw BizException.param("reasonDetail", "原因说明不能超过 500 个字符");
        }
        return normalized;
    }
}
