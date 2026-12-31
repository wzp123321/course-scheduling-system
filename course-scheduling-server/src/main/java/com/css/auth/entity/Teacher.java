package com.css.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师账号与画像 → teacher。
 * openid 为微信小程序附属标识：可空、唯一，不参与登录主流程（主账号仍是手机号）。
 */
@Data
@TableName("css_teacher")
public class Teacher {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String phone;

    /** 微信 openid（可为空，唯一索引 uk_css_teacher_openid）。 */
    private String openid;

    private String passwordHash;

    private String name;

    private String city;

    private Boolean profileCompleted;

    private LocalDateTime lastLoginAt;

    private Integer tokenVersion;

    private LocalDateTime deletedAt;

    /** 管理端新手清单「不再显示」时间；null 表示未关闭。 */
    private LocalDateTime adminChecklistDismissedAt;

    /** 工作台首次指引已读时间；null 表示未读。 */
    private LocalDateTime workbenchGuideSeenAt;

    /** 小程序首次导览已读时间；null 表示未读。 */
    private LocalDateTime miniappGuideSeenAt;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
