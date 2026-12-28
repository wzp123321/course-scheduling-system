package com.css.subject.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学科字典 → subject。
 */
@Data
@TableName("css_subject")
public class Subject {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private Boolean enabled;

    private Integer sortOrder;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
