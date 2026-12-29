package com.css.common.region;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.region.entity.Region;
import com.css.common.web.BizException;
import org.springframework.stereotype.Service;

import java.util.List;

/** 行政区划只读服务：数据完全来自初始化 SQL 预制，由 level + parentCode 逐级联动。 */
@Service
public class RegionService {

    private final RegionMapper regionMapper;

    public RegionService(RegionMapper regionMapper) {
        this.regionMapper = regionMapper;
    }

    public List<RegionVO> list(RegionQuery query) {
        Integer level = query == null ? null : query.level();
        String parent = query == null || query.parentCode() == null ? null : query.parentCode().trim();
        if (level != null && (level < 1 || level > 3)) {
            throw BizException.param("level", "行政区划层级须为 1/2/3");
        }
        if (parent != null && !parent.isEmpty() && !parent.matches("\\d{6}")) {
            throw BizException.param("parentCode", "上级行政区划代码须为 6 位数字");
        }
        if (parent == null || parent.isEmpty()) {
            parent = null;
        }
        if (level == null && parent == null) {
            level = 1;
        }
        if ((level != null && level > 1) && parent == null) {
            throw BizException.param("parentCode", "请选择上级行政区划");
        }

        LambdaQueryWrapper<Region> wrapper = new LambdaQueryWrapper<>();
        if (level != null) {
            wrapper.eq(Region::getLevel, level);
        }
        if (parent != null) {
            wrapper.eq(Region::getParentCode, parent);
        }
        wrapper.orderByAsc(Region::getSortOrder).orderByAsc(Region::getCode);
        return regionMapper.selectList(wrapper).stream()
                .map(item -> new RegionVO(item.getCode(), item.getName(), item.getParentCode(), item.getLevel()))
                .toList();
    }
}
