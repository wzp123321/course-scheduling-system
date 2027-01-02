package com.css.common.lock;

import com.css.common.security.TeacherAuthLookup;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 教师范围业务写锁（tasks 4.10）：统一锁序的第一把锁。
 * <p>锁序：teacher 行 →（确认时）agent_action 行 → 业务行/资源行；任何事务不得反向取得。
 * 只允许在活跃的可回滚写事务中调用，以数据库行锁（SELECT ... FOR UPDATE）跨实例串行化同一教师的写入。</p>
 */
@Component
public class TeacherWriteLock {

    private final TeacherAuthLookup teacherAuthLookup;

    public TeacherWriteLock(TeacherAuthLookup teacherAuthLookup) {
        this.teacherAuthLookup = teacherAuthLookup;
    }

    /**
     * 锁定该教师；重入时再次读取仍是可重入的行锁（同一事务已持有则立即返回）。
     *
     * @throws IllegalStateException 当前线程没有活跃的可回滚写事务
     */
    public void lock(Long teacherId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("TeacherWriteLock 只能在活跃的可回滚写事务中调用");
        }
        // 教师不存在时 SELECT 不返回行（真实请求的 teacherId 来自 JWT，必然存在）；
        // 这里不额外抛业务异常，避免只读/纯服务测试使用无 teacher 行的造数时改变既有异常语义。
        teacherAuthLookup.lockForUpdate(teacherId);
    }
}
