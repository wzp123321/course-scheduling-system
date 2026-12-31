package com.css.auth.vo;

import com.css.auth.entity.Teacher;

import java.time.LocalDateTime;

/**
 * 教师信息 VO（api-contract.md §2.1）：
 * { id, phone, name, city, openid, profileCompleted, lastLoginAt, createdAt,
 *   adminChecklistDismissedAt, workbenchGuideSeenAt, miniappGuideSeenAt }。
 * 时间字段序列化格式由全局 Jackson 配置（yyyy-MM-dd HH:mm:ss）；三个引导标记字段为空时输出 null。
 */
public record TeacherVO(
        Long id,
        String phone,
        String name,
        String city,
        String openid,
        Boolean profileCompleted,
        LocalDateTime lastLoginAt,
        LocalDateTime createdAt,
        LocalDateTime adminChecklistDismissedAt,
        LocalDateTime workbenchGuideSeenAt,
        LocalDateTime miniappGuideSeenAt
) {

    /** 实体 → VO；name/city 为空时输出空串（库表 NOT NULL DEFAULT ''），openid 未绑定为 null，引导标记为空透传 null。 */
    public static TeacherVO from(Teacher teacher) {
        if (teacher == null) {
            return null;
        }
        return new TeacherVO(
                teacher.getId(),
                teacher.getPhone(),
                teacher.getName() == null ? "" : teacher.getName(),
                teacher.getCity() == null ? "" : teacher.getCity(),
                teacher.getOpenid(),
                Boolean.TRUE.equals(teacher.getProfileCompleted()),
                teacher.getLastLoginAt(),
                teacher.getCreatedAt(),
                teacher.getAdminChecklistDismissedAt(),
                teacher.getWorkbenchGuideSeenAt(),
                teacher.getMiniappGuideSeenAt());
    }
}
