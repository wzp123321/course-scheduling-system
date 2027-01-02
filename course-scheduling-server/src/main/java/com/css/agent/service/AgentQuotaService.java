package com.css.agent.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.config.AgentAvailability;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelUsage;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 配额：创建 run 前检查（调用方持有教师行锁）+ 模型调用前原子预留/结算。
 * 跨实例并发通过 teacher 行锁 + agent_run.reserved_tokens 聚合实现，不依赖 Redis/进程内计数。
 */
@Service
public class AgentQuotaService {

    private final AgentProperties properties;
    private final AgentAvailability availability;
    private final AgentRunMapper runMapper;
    private final AgentUsageService usageService;
    private final TeacherWriteLock teacherWriteLock;
    private final Clock clock;

    public AgentQuotaService(AgentProperties properties, AgentAvailability availability,
                             AgentRunMapper runMapper, AgentUsageService usageService,
                             TeacherWriteLock teacherWriteLock, Clock agentClock) {
        this.properties = properties;
        this.availability = availability;
        this.runMapper = runMapper;
        this.usageService = usageService;
        this.teacherWriteLock = teacherWriteLock;
        this.clock = agentClock;
    }

    /** 创建 run 前检查结果。 */
    public record QuotaCheck(boolean allowed, ErrorCode errorCode, String message) {
        public static QuotaCheck ok() {
            return new QuotaCheck(true, null, null);
        }

        public static QuotaCheck deny(ErrorCode code, String message) {
            return new QuotaCheck(false, code, message);
        }
    }

    /** 一次模型调用的预留凭据。 */
    public record TokenReservation(Long runId, int reservedTokens) {
    }

    /**
     * 创建 run 前检查（调用方已在同一事务持有教师行锁）。
     * 检查每日 run 数、每日 token（已用+预留）、每教师 RUNNING 数；超限不插入 run、不调用模型。
     */
    public QuotaCheck checkBeforeRun(Long teacherId, LocalDate day, String area) {
        LocalDateTime start = day.atStartOfDay();
        LocalDateTime end = day.plusDays(1).atStartOfDay();
        long runCount = runMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getTeacherId, teacherId)
                .ge(AgentRun::getCreatedAt, start)
                .lt(AgentRun::getCreatedAt, end));
        if (runCount >= properties.getDailyRunQuota()) {
            return QuotaCheck.deny(ErrorCode.AGENT_QUOTA_EXCEEDED, "今日助手运行次数已用尽");
        }
        long tokens = runMapper.sumTokensAndReserved(teacherId, start, end);
        if (tokens >= properties.getDailyTokenQuota()) {
            return QuotaCheck.deny(ErrorCode.AGENT_QUOTA_EXCEEDED, "今日助手 token 额度已用尽");
        }
        long running = runMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getTeacherId, teacherId)
                .eq(AgentRun::getStatus, "RUNNING"));
        if (running >= properties.getMaxConcurrentRunsPerTeacher()) {
            return QuotaCheck.deny(ErrorCode.AGENT_RUN_BUSY, "当前教师已有运行中的助手任务，请稍后重试");
        }
        return QuotaCheck.ok();
    }

    /** 关闭/模型配置缺失时拒绝。 */
    public void assertConfigReady() {
        if (!availability.enabled()) {
            throw BizException.of(ErrorCode.AGENT_DISABLED);
        }
        if (!availability.modelConfigured()) {
            throw BizException.of(ErrorCode.AGENT_MODEL_UNAVAILABLE, "助手模型未配置或端点不在白名单中");
        }
    }

    /**
     * 每次模型调用（含摘要）前预留：教师行锁 → run 行锁 → 校验今日已用+预留+本次 > 配额则拒绝，
     * 否则把本次预计 token 记入 reserved_tokens。超限时不发请求。
     */
    @Transactional(rollbackFor = Exception.class)
    public TokenReservation reserveModelCall(Long teacherId, Long runId, int estimatedPromptTokens, int maxOutputTokens) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null || !snapshot.getTeacherId().equals(teacherId)) {
            throw BizException.notFound("助手运行");
        }
        teacherWriteLock.lock(teacherId);
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null) {
            throw BizException.notFound("助手运行");
        }
        int reserve = Math.max(0, estimatedPromptTokens) + Math.max(0, maxOutputTokens);
        LocalDate day = LocalDate.now(clock);
        LocalDateTime start = day.atStartOfDay();
        LocalDateTime end = day.plusDays(1).atStartOfDay();
        long used = runMapper.sumTokensAndReserved(teacherId, start, end);
        if (used + reserve > properties.getDailyTokenQuota()) {
            throw BizException.of(ErrorCode.AGENT_QUOTA_EXCEEDED, "今日助手 token 额度已用尽");
        }
        int current = run.getReservedTokens() == null ? 0 : run.getReservedTokens();
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .set(AgentRun::getReservedTokens, current + reserve)
                .set(AgentRun::getUpdatedAt, LocalDateTime.now(clock)));
        return new TokenReservation(runId, reserve);
    }

    /** 结算：教师行锁 → run 行锁，按实际 usage 计入 run 并清零本次预留。 */
    @Transactional(rollbackFor = Exception.class)
    public void settleModelCall(Long runId, TokenReservation reservation, AgentModelUsage actualUsage) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null) {
            throw BizException.notFound("助手运行");
        }
        teacherWriteLock.lock(snapshot.getTeacherId());
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null) {
            throw BizException.notFound("助手运行");
        }
        usageService.recordUsage(runId, actualUsage, 1);
    }

    /** 释放该 run 当前全部 pending 预留（模型失败/取消/终态/恢复）。不改已结算 usage。 */
    @Transactional(rollbackFor = Exception.class)
    public void releaseReservation(Long runId) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null) {
            return;
        }
        teacherWriteLock.lock(snapshot.getTeacherId());
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null) {
            return;
        }
        if (run.getReservedTokens() != null && run.getReservedTokens() != 0) {
            runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                    .eq(AgentRun::getId, runId)
                    .set(AgentRun::getReservedTokens, 0)
                    .set(AgentRun::getUpdatedAt, LocalDateTime.now(clock)));
        }
    }
}
