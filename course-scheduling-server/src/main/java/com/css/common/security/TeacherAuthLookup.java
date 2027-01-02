package com.css.common.security;

import java.time.LocalDateTime;

/**
 * 教师鉴权所需的窄端口：由 auth 包实现，使 common 不反向依赖业务包。
 */
public interface TeacherAuthLookup {

    /** 按 id 查询鉴权快照；教师不存在时返回 null。 */
    AuthTeacherSnapshot findById(Long teacherId);

    /** 在活跃写事务中对教师行加排他锁；行为等同 TeacherMapper.selectIdForUpdate。 */
    void lockForUpdate(Long teacherId);

    record AuthTeacherSnapshot(Integer tokenVersion, LocalDateTime deletedAt) {
    }
}
