package com.css.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师账号与画像 → teacher。
 */
@Data
@TableName("css_teacher")
public class Teacher {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String phone;

    private String passwordHash;

    private String name;

    private String city;

    private Boolean profileCompleted;

    private LocalDateTime lastLoginAt;

    private Integer tokenVersion;

    private LocalDateTime deletedAt;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
