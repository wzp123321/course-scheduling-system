package com.css.agent.service;

import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.vo.AgentUsageVO;
import com.css.common.web.BizException;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 运行用量写入/汇总。用量归属 run 创建日（东八区），摘要调用同样计入当前 run。
 */
@Service
public class AgentUsageService {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final AgentRunMapper runMapper;
    private final Clock clock;

    public AgentUsageService(AgentRunMapper runMapper, Clock agentClock) {
        this.runMapper = runMapper;
        this.clock = agentClock;
    }

    /**
     * 记录一次模型调用的实际用量并增加 modelCalls；同时清零当前 pending 预留。
     * 调用方（AgentQuotaService.settleModelCall）须已持有教师行锁 + run 行锁。
     */
    public void recordUsage(Long runId, AgentModelUsage usage, int modelCalls) {
        AgentRun run = runMapper.selectById(runId);
        if (run == null) {
            throw BizException.notFound("助手运行");
        }
        AgentModelUsage safe = usage == null ? AgentModelUsage.zero() : usage.normalized();
        int calls = Math.max(0, modelCalls);
        LambdaUpdateWrapper<AgentRun> update = new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .set(AgentRun::getPromptTokens, intValue(run.getPromptTokens()) + safe.promptTokens())
                .set(AgentRun::getCompletionTokens, intValue(run.getCompletionTokens()) + safe.completionTokens())
                .set(AgentRun::getTotalTokens, intValue(run.getTotalTokens()) + safe.totalTokens())
                .set(AgentRun::getModelCalls, intValue(run.getModelCalls()) + calls)
                .set(AgentRun::getReservedTokens, 0)
                .set(AgentRun::getUpdatedAt, LocalDateTime.now(clock));
        runMapper.update(null, update);
    }

    public AgentUsageVO usageOf(Long runId) {
        AgentRun run = runMapper.selectById(runId);
        if (run == null) {
            return new AgentUsageVO(0, 0, 0, 0);
        }
        return new AgentUsageVO(intValue(run.getPromptTokens()), intValue(run.getCompletionTokens()),
                intValue(run.getTotalTokens()), intValue(run.getModelCalls()));
    }

    /** 教师某日（东八区）已结算 token 合计。 */
    public int sumTokensToday(Long teacherId, LocalDate day) {
        LocalDateTime start = day.atStartOfDay();
        LocalDateTime end = day.plusDays(1).atStartOfDay();
        long sum = runMapper.sumSettledTokens(teacherId, start, end);
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    private static int intValue(Integer value) {
        return value == null ? 0 : value;
    }
}
