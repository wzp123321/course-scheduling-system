package com.css.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.action.AgentActionService;
import com.css.agent.config.AgentPromptTemplate;
import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentPageContext;
import com.css.agent.dto.AgentRunCreateRequest;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.policy.AgentArea;
import com.css.agent.policy.AgentContextPolicy;
import com.css.agent.runtime.AgentRunCapacityLimiter;
import com.css.agent.runtime.AgentRunDispatcher;
import com.css.agent.runtime.AgentRunStatus;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.vo.AgentActionVO;
import com.css.agent.vo.AgentMessageVO;
import com.css.agent.vo.AgentRunCreatedVO;
import com.css.agent.vo.AgentRunDetailVO;
import com.css.agent.vo.AgentRunVO;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.security.LoginTeacher;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 运行创建（教师行锁内幂等/配额/容量/插入 RUNNING，提交后入队）、取消标记、运行详情。
 * 创建失败不会留下 RUNNING 或占用容量许可；终态不可回退。
 */
@Service
public class AgentRunService {

    private static final Logger log = LoggerFactory.getLogger(AgentRunService.class);

    private final AgentProperties properties;
    private final AgentPromptTemplate promptTemplate;
    private final AgentToolRegistry toolRegistry;
    private final AgentConversationService conversationService;
    private final AgentMessageMapper messageMapper;
    private final AgentRunMapper runMapper;
    private final AgentContextPolicy contextPolicy;
    private final AgentQuotaService quotaService;
    private final AgentRunCapacityLimiter capacityLimiter;
    private final AgentRunDispatcher dispatcher;
    private final AgentActionService actionService;
    private final AgentViewMapper viewMapper;
    private final TeacherWriteLock teacherWriteLock;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public AgentRunService(AgentProperties properties, AgentPromptTemplate promptTemplate,
                           AgentToolRegistry toolRegistry, AgentConversationService conversationService,
                           AgentMessageMapper messageMapper, AgentRunMapper runMapper,
                           AgentContextPolicy contextPolicy, AgentQuotaService quotaService,
                           AgentRunCapacityLimiter capacityLimiter, AgentRunDispatcher dispatcher,
                           AgentActionService actionService, AgentViewMapper viewMapper,
                           TeacherWriteLock teacherWriteLock, ObjectMapper objectMapper, Clock agentClock,
                           PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.promptTemplate = promptTemplate;
        this.toolRegistry = toolRegistry;
        this.conversationService = conversationService;
        this.messageMapper = messageMapper;
        this.runMapper = runMapper;
        this.contextPolicy = contextPolicy;
        this.quotaService = quotaService;
        this.capacityLimiter = capacityLimiter;
        this.dispatcher = dispatcher;
        this.actionService = actionService;
        this.viewMapper = viewMapper;
        this.teacherWriteLock = teacherWriteLock;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    /** POST /runs：创建会话（如需）/run/用户消息，提交后投递；同一教师 clientRequestId 终身幂等。 */
    public AgentRunCreatedVO create(LoginTeacher teacher, AgentRunCreateRequest req) {
        if (teacher == null || teacher.id() == null) {
            throw BizException.notFound();
        }
        quotaService.assertConfigReady();
        validate(req);
        AgentArea area = AgentConversationService.requireArea(req.getArea());
        String message = req.getMessage().trim();
        if (message.isEmpty() || message.length() > properties.getMaxMessageChars()) {
            throw BizException.param("message", "message 去空白后长度必须在 1.." + properties.getMaxMessageChars());
        }
        String clientRequestId = req.getClientRequestId().trim();
        if (clientRequestId.isEmpty() || clientRequestId.length() > 64) {
            throw BizException.param("clientRequestId", "clientRequestId 长度必须在 1..64");
        }
        if (req.getConversationId() != null && req.getConversationId() <= 0) {
            throw BizException.param("conversationId", "conversationId 必须为正数");
        }
        if (!req.unknownFields().isEmpty()) {
            String field = req.unknownFields().keySet().iterator().next();
            throw BizException.param(field, "未知字段");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        AgentPageContext rawContext = req.getContext() == null ? AgentPageContext.empty() : req.getContext();
        AgentPageContext normalized = contextPolicy.normalize(teacher, area, rawContext, now);
        String contextJson;
        try {
            contextJson = objectMapper.writeValueAsString(normalized);
        } catch (Exception e) {
            throw new IllegalStateException("agent page context is not serializable", e);
        }
        final String areaCode = area.code();
        final String finalMessage = message;
        final String finalClientRequestId = clientRequestId;
        final String finalContextJson = contextJson;
        try {
            return transactionTemplate.execute(status -> createInTx(teacher.id(), req, area, finalMessage,
                    finalClientRequestId, finalContextJson));
        } catch (DuplicateKeyException e) {
            // 唯一键冲突后事务已回滚：重读原请求（并发同 clientRequestId）或按会话 RUNNING 冲突处理
            AgentRunCreatedVO replay = replayIfExists(teacher.id(), req, areaCode, finalMessage,
                    finalClientRequestId, finalContextJson);
            if (replay != null) {
                return replay;
            }
            throw BizException.of(ErrorCode.AGENT_RUN_BUSY);
        }
    }

    private void validate(AgentRunCreateRequest req) {
        if (req == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        if (req.getArea() == null || req.getArea().isBlank()) {
            throw BizException.param("area", "area 不能为空");
        }
        if (req.getMessage() == null || req.getMessage().trim().isEmpty()) {
            throw BizException.param("message", "message 不能为空");
        }
        if (req.getClientRequestId() == null || req.getClientRequestId().trim().isEmpty()) {
            throw BizException.param("clientRequestId", "clientRequestId 不能为空");
        }
    }

    private AgentRunCreatedVO createInTx(Long teacherId, AgentRunCreateRequest req, AgentArea area,
                                         String message, String clientRequestId, String contextJson) {
        teacherWriteLock.lock(teacherId);
        AgentRunCreatedVO replay = replayIfExists(teacherId, req, area.code(), message, clientRequestId, contextJson);
        if (replay != null) {
            return replay;
        }
        AgentConversation conversation = conversationService.getOrCreate(teacherId, area,
                req.getConversationId(), message);
        long runningInConversation = runMapper.selectCount(new LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getConversationId, conversation.getId())
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name()));
        if (runningInConversation > 0) {
            throw BizException.of(ErrorCode.AGENT_RUN_BUSY, "当前会话已有运行中的助手任务，请稍后重试");
        }
        AgentQuotaService.QuotaCheck check = quotaService.checkBeforeRun(teacherId, LocalDate.now(clock), area.code());
        if (!check.allowed()) {
            throw new BizException(check.errorCode(), check.message());
        }
        if (!capacityLimiter.tryReserve()) {
            throw BizException.of(ErrorCode.AGENT_RUN_BUSY, "助手运行容量已满，请稍后重试");
        }
        AtomicLong runIdHolder = new AtomicLong(0);
        try {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_COMMITTED) {
                        long runId = runIdHolder.get();
                        if (runId <= 0) {
                            capacityLimiter.release();
                            return;
                        }
                        try {
                            dispatcher.dispatch(runId);
                        } catch (RuntimeException e) {
                            log.error("提交助手运行到线程池失败, runId={}", runId);
                            capacityLimiter.release();
                        }
                    } else {
                        capacityLimiter.release();
                    }
                }
            });
        } catch (RuntimeException e) {
            capacityLimiter.release();
            throw e;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        AgentRun run = new AgentRun();
        run.setConversationId(conversation.getId());
        run.setTeacherId(teacherId);
        run.setArea(area.code());
        run.setStatus(AgentRunStatus.RUNNING.name());
        run.setClientRequestId(clientRequestId);
        run.setContextJson(contextJson);
        run.setModel(properties.getModel());
        // 版本统一走解析入口：显式覆盖优先，否则提示词/工具定义内容指纹派生
        run.setPromptVersion(promptTemplate.version(properties.getPromptVersion()));
        run.setToolSchemaVersion(toolRegistry.toolSchemaVersion());
        run.setPromptTokens(0);
        run.setCompletionTokens(0);
        run.setTotalTokens(0);
        run.setReservedTokens(0);
        run.setModelCalls(0);
        run.setStepCount(0);
        run.setCancelRequested(false);
        run.setStartedAt(now);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        runMapper.insert(run);
        runIdHolder.set(run.getId());

        AgentMessage userMessage = new AgentMessage();
        userMessage.setConversationId(conversation.getId());
        userMessage.setRunId(run.getId());
        userMessage.setTeacherId(teacherId);
        userMessage.setRole("USER");
        userMessage.setContent(message);
        userMessage.setCreatedAt(now);
        messageMapper.insert(userMessage);
        conversationService.touch(conversation.getId(), now);
        return new AgentRunCreatedVO(run.getId(), conversation.getId(), run.getStatus(), false);
    }

    /** 命中同教师 clientRequestId：载荷一致返回 duplicate=true 的原结果；不一致 42412。 */
    private AgentRunCreatedVO replayIfExists(Long teacherId, AgentRunCreateRequest req, String areaCode,
                                             String message, String clientRequestId, String contextJson) {
        AgentRun existing = runMapper.selectOne(new LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getTeacherId, teacherId)
                .eq(AgentRun::getClientRequestId, clientRequestId)
                .last("LIMIT 1"));
        if (existing == null) {
            return null;
        }
        boolean same = Objects.equals(existing.getArea(), areaCode)
                && (req.getConversationId() == null
                || req.getConversationId().equals(existing.getConversationId()))
                && sameJson(existing.getContextJson(), contextJson);
        if (same) {
            AgentMessage userMessage = messageMapper.selectOne(new LambdaQueryWrapper<AgentMessage>()
                    .eq(AgentMessage::getRunId, existing.getId())
                    .eq(AgentMessage::getRole, "USER")
                    .last("LIMIT 1"));
            same = userMessage != null && Objects.equals(message, userMessage.getContent());
        }
        if (!same) {
            throw BizException.of(ErrorCode.AGENT_CLIENT_REQUEST_CONFLICT);
        }
        return new AgentRunCreatedVO(existing.getId(), existing.getConversationId(), existing.getStatus(), true);
    }

    private boolean sameJson(String left, String right) {
        if (Objects.equals(left, right)) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        try {
            JsonNode a = objectMapper.readTree(left);
            JsonNode b = objectMapper.readTree(right);
            return Objects.equals(a, b);
        } catch (Exception e) {
            return false;
        }
    }

    /** POST /runs/{id}/cancel：仅 UPDATE RUNNING 的 cancel_requested=1；不立即改终态、不取消动作。 */
    public AgentRunVO cancel(LoginTeacher teacher, Long runId) {
        AgentRun owned = getOwned(teacher.id(), runId);
        LocalDateTime now = LocalDateTime.now(clock);
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, owned.getId())
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name())
                .set(AgentRun::getCancelRequested, true)
                .set(AgentRun::getUpdatedAt, now));
        return viewMapper.runVO(runMapper.selectById(runId));
    }

    /** GET /runs/{id}：运行状态 + 终态助手消息 + 该 run 动作（id ASC，含引导/终态）。 */
    public AgentRunDetailVO detail(LoginTeacher teacher, Long runId) {
        AgentRun run = getOwned(teacher.id(), runId);
        AgentMessageVO assistantMessage = null;
        if (run.getFinalMessageId() != null) {
            AgentMessage message = messageMapper.selectById(run.getFinalMessageId());
            if (message != null && teacher.id().equals(message.getTeacherId())) {
                assistantMessage = viewMapper.messageVO(message);
            }
        }
        List<AgentActionVO> actions = actionService.listByRunVO(teacher.id(), runId);
        if (actions == null) {
            actions = new ArrayList<>();
        }
        return AgentRunDetailVO.builder()
                .run(viewMapper.runVO(run))
                .assistantMessage(assistantMessage)
                .actions(actions)
                .build();
    }

    /** 当前教师拥有的运行；不存在与跨教师统一 40401。 */
    public AgentRun getOwned(Long teacherId, Long runId) {
        if (runId == null || teacherId == null) {
            throw BizException.notFound();
        }
        AgentRun run = runMapper.selectById(runId);
        if (run == null || !teacherId.equals(run.getTeacherId())) {
            throw BizException.notFound();
        }
        return run;
    }
}
