package com.css.slot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.slot.entity.Slot;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * slot 表 Mapper。
 */
@Mapper
public interface SlotMapper extends BaseMapper<Slot> {

    /** 当前教师时段模板的最大排序值；无时段时返回 0。 */
    @Select("SELECT COALESCE(MAX(sort_order), 0) FROM css_slot WHERE teacher_id = #{teacherId}")
    Integer selectMaxSortOrder(@Param("teacherId") Long teacherId);
}
