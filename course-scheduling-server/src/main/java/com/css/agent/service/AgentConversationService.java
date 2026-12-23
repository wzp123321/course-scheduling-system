package com.css.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.css.agent.action.AgentActionService;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionVO;
import com.css.agent.vo.AgentConversationDetailVO;
import com.css.agent.vo.AgentConversationSummaryVO;
import com.css.agent.vo.AgentConversationVO;
import com.css.agent.vo.AgentMessageVO;
import com.css.agent.vo.AgentRunVO;
import com.css.common.security.LoginTeacher;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 会话列表/详情、按教师归属读取与事务内创建会话。所有读取同时限定 teacher_id 且排除已清理会话。
 */
@Service
public class AgentConversationService {

    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentRunMapper runMapper;
    private final AgentActionMapper actionMapper;
    private final AgentActionService actionService;
    private final AgentViewMapper viewMapper;
    private final Clock clock;

    public AgentConversationService(AgentConversationMapper conversationMapper, AgentMessageMapper messageMapper,
                                    AgentRunMapper runMapper, AgentActionMapper actionMapper,
                                    AgentActionService actionService, AgentViewMapper viewMapper, Clock agentClock) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.runMapper = runMapper;
        this.actionMapper = actionMapper;
        this.actionService = actionService;
        this.viewMapper = viewMapper;
        this.clock = agentClock;
    }

    public PageResult<AgentConversationSummaryVO> page(LoginTeacher teacher, String area, int page, int size) {
        AgentArea parsed = requireArea(area);
        if (page < 1) {
            throw BizException.param("page", "page 必须 >= 1");
        }
        if (size < 1 || size > 50) {
            throw BizException.param("size", "size 必须在 1..50");
        }
        Page<AgentConversation> p = new Page<>(page, size);
        conversationMapper.selectPage(p, new LambdaQueryWrapper<AgentConversation>()
                .eq(AgentConversation::getTeacherId, teacher.id())
                .eq(AgentConversation::getArea, parsed.code())
                .isNull(AgentConversation::getPurgedAt)
                .orderByDesc(AgentConversation::getUpdatedAt)
                .orderByDesc(AgentConversation::getId));
        List<AgentConversationSummaryVO> list = new ArrayList<>();
        for (AgentConversation conversation : p.getRecords()) {
            list.add(viewMapper.summaryVO(conversation));
        }
        return PageResult.of(list, p.getTotal(), page, size);
    }

    public AgentConversationDetailVO detail(LoginTeacher teacher, Long conversationId, int messagePage,
                                           int messageSize, int actionPage, int actionSize) {
        if (messagePage < 1) {
            throw BizException.param("messagePage", "messagePage 必须 >= 1");
        }
        if (messageSize < 1 || messageSize > 100) {
            throw BizException.param("messageSize", "messageSize 必须在 1..100");
        }
        if (actionPage < 1) {
            throw BizException.param("actionPage", "actionPage 必须 >= 1");
        }
        if (actionSize < 1 || actionSize > 50) {
            throw BizException.param("actionSize", "actionSize 必须在 1..50");
        }
        AgentConversation conversation = getOwned(teacher.id(), conversationId, null);

        Page<AgentMessage> messagePageResult = new Page<>(messagePage, messageSize);
        messageMapper.selectPage(messagePageResult, new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationId)
                .eq(AgentMessage::getTeacherId, teacher.id())
                .orderByDesc(AgentMessage::getId));
        List<AgentMessageVO> messages = new ArrayList<>();
        for (AgentMessage message : messagePageResult.getRecords()) {
            messages.add(viewMapper.messageVO(message));
        }
        // page=1 是最新 N 条，页内按时间正序（id 升序）
        Collections.reverse(messages);
        PageResult<AgentMessageVO> messageResult = PageResult.of(messages,
                messagePageResult.getTotal(), messagePage, messageSize);

        Page<AgentAction> actionPageResult = new Page<>(actionPage, actionSize);
        actionMapper.selectPage(actionPageResult, new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getConversationId, conversationId)
                .eq(AgentAction::getTeacherId, teacher.id())
                .orderByDesc(AgentAction::getId));
        List<AgentActionVO> actions = new ArrayList<>();
        for (AgentAction action : actionPageResult.getRecords()) {
            actions.add(actionService.toVO(action));
        }

        List<AgentRun> runList = runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getConversationId, conversationId)
                .eq(AgentRun::getTeacherId, teacher.id())
                .orderByDesc(AgentRun::getId)
                .last("LIMIT 20"));
        List<AgentRunVO> runs = new ArrayList<>();
        if (runList != null) {
            for (AgentRun run : runList) {
                runs.add(viewMapper.runVO(run));
            }
        }

        AgentConversationVO conversationVO = viewMapper.conversationVO(conversation);
        return AgentConversationDetailVO.builder()
                .conversation(conversationVO)
                .messages(messageResult)
                .runs(runs)
                .actions(PageResult.of(actions, actionPageResult.getTotal(), actionPage, actionSize))
                .build();
    }

    /**
     * 当前教师拥有的有效会话；不存在/跨教师/已清理统一 40401；area 不匹配抛 42413。
     */
    public AgentConversation getOwned(Long teacherId, Long conversationId, String areaOrNull) {
        if (conversationId == null || teacherId == null) {
            throw BizException.notFound();
        }
        AgentConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !teacherId.equals(conversation.getTeacherId())
                || conversation.getPurgedAt() != null) {
            throw BizException.notFound();
        }
        if (areaOrNull != null && !areaOrNull.equals(conversation.getArea())) {
            throw BizException.of(ErrorCode.AGENT_CONVERSATION_AREA_MISMATCH, "会话与当前区域不一致");
        }
        return conversation;
    }

    /**
     * 事务内取得/创建会话。conversationId 非空时要求属于当前教师且区域一致；
     * 新建时以首条消息生成标题（不改变旧会话标题）。
     */
    public AgentConversation getOrCreate(Long teacherId, AgentArea area, Long conversationId, String firstMessage) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (conversationId != null) {
            AgentConversation existing = getOwned(teacherId, conversationId, area.code());
            touch(conversationId, now);
            return existing;
        }
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea(area.code());
        conversation.setTitle(titleFrom(firstMessage));
        conversation.setCreatedAt(now);
        conversation.setUpdatedAt(now);
        conversationMapper.insert(conversation);
        return conversation;
    }

    public void touch(Long conversationId, LocalDateTime now) {
        if (conversationId == null) {
            return;
        }
        conversationMapper.update(null, new LambdaUpdateWrapper<AgentConversation>()
                .eq(AgentConversation::getId, conversationId)
                .set(AgentConversation::getUpdatedAt, now));
    }

    public static AgentArea requireArea(String area) {
        AgentArea parsed = AgentArea.fromCode(area);
        if (parsed == null) {
            throw BizException.param("area", "area 只能为 admin 或 workbench");
        }
        return parsed;
    }

    private static String titleFrom(String message) {
        if (message == null) {
            return "";
        }
        String text = message.trim().replaceAll("\\s+", " ");
        return text.length() <= 200 ? text : text.substring(0, 200);
    }
}
