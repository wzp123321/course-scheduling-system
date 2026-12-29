package com.css.slot.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** 初始化 SQL 预制的默认时段模板（全局，不绑定教师）。 */
@Data
@TableName("css_default_slot")
public class DefaultSlot {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private LocalTime startTime;

    private LocalTime endTime;

    private Integer sortOrder;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
