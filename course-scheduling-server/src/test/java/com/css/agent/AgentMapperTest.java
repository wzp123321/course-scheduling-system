package com.css.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.entity.AgentRunEvent;
import com.css.agent.entity.AgentToolCall;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunEventMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.mapper.AgentToolCallMapper;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 六张助手表的实体/Mapper 映射（tasks 1.4）：
 * CRUD、教师过滤、会话/运行/动作关联、生成列不映射、RUNNING 唯一、事件 (run_id, seq) 唯一、清理工具。
 */
class AgentMapperTest extends AbstractApiTest {

    @Autowired
    private AgentConversationMapper conversationMapper;

    @Autowired
    private AgentMessageMapper messageMapper;

    @Autowired
    private AgentRunMapper runMapper;

    @Autowired
    private AgentRunEventMapper eventMapper;

    @Autowired
    private AgentToolCallMapper toolCallMapper;

    @Autowired
    private AgentActionMapper actionMapper;

    @Autowired
    private AgentTestDataCleaner cleaner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void allSixAgentMappersAreRegisteredAsBeans() {
        assertNotNull(conversationMapper);
        assertNotNull(messageMapper);
        assertNotNull(runMapper);
        assertNotNull(eventMapper);
        assertNotNull(toolCallMapper);
        assertNotNull(actionMapper);
        assertNotNull(cleaner);
        assertThatSelectCountsAreZero();
    }

    @Test
    @Transactional
    void entitiesRoundTripThroughMybatisPlusCrud() {
        long teacherId = 950001L;
        AgentConversation conversation = insertConversation(teacherId, "admin", "助手会话");
        assertNotNull(conversation.getId());
        AgentConversation loadedConversation = conversationMapper.selectById(conversation.getId());
        assertEquals(teacherId, loadedConversation.getTeacherId());
        assertEquals("admin", loadedConversation.getArea());
        assertEquals("助手会话", loadedConversation.getTitle());
        assertNull(loadedConversation.getSummary());
        assertNull(loadedConversation.getSummaryUntilMessageId());
        assertNull(loadedConversation.getSummaryUpdatedAt());
        assertNull(loadedConversation.getPurgedAt());
        assertNotNull(loadedConversation.getCreatedAt());
        assertNotNull(loadedConversation.getUpdatedAt());

        loadedConversation.setTitle("更新后的标题");
        loadedConversation.setSummary("较早轮次摘要");
        loadedConversation.setSummaryUntilMessageId(88L);
        loadedConversation.setSummaryUpdatedAt(LocalDateTime.of(2026, 12, 23, 10, 0));
        assertEquals(1, conversationMapper.updateById(loadedConversation));
        AgentConversation updatedConversation = conversationMapper.selectById(conversation.getId());
        assertEquals("更新后的标题", updatedConversation.getTitle());
        assertEquals("较早轮次摘要", updatedConversation.getSummary());
        assertEquals(88L, updatedConversation.getSummaryUntilMessageId());
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 0), updatedConversation.getSummaryUpdatedAt());

        // 未显式设置 title 时由数据库默认值写入空串
        AgentConversation defaultTitle = insertConversationWithNullTitle(teacherId, "workbench");
        assertEquals("", conversationMapper.selectById(defaultTitle.getId()).getTitle());

        AgentRun run = insertRun(conversation, "RUNNING");
        assertNotNull(run.getId());
        AgentRun loadedRun = runMapper.selectById(run.getId());
        assertEquals(conversation.getId(), loadedRun.getConversationId());
        assertEquals(teacherId, loadedRun.getTeacherId());
        assertEquals("admin", loadedRun.getArea());
        assertEquals("RUNNING", loadedRun.getStatus());
        assertEquals(run.getClientRequestId(), loadedRun.getClientRequestId());
        assertEquals("fake-model", loadedRun.getModel());
        assertEquals("teacher-agent-v1", loadedRun.getPromptVersion());
        assertEquals("teacher-tools-v1", loadedRun.getToolSchemaVersion());
        assertEquals(0, loadedRun.getPromptTokens());
        assertEquals(0, loadedRun.getCompletionTokens());
        assertEquals(0, loadedRun.getTotalTokens());
        assertEquals(0, loadedRun.getReservedTokens());
        assertEquals(0, loadedRun.getModelCalls());
        assertEquals(0, loadedRun.getStepCount());
        assertEquals(Boolean.FALSE, loadedRun.getCancelRequested());
        assertNull(loadedRun.getContextJson());
        assertNull(loadedRun.getErrorCode());
        assertNull(loadedRun.getErrorMessage());
        assertNull(loadedRun.getFinalMessageId());
        assertNull(loadedRun.getStartedAt());
        assertNull(loadedRun.getFinishedAt());
        assertNotNull(loadedRun.getCreatedAt());
        assertNotNull(loadedRun.getUpdatedAt());

        loadedRun.setStatus("COMPLETED");
        loadedRun.setTotalTokens(321);
        loadedRun.setFinishedAt(LocalDateTime.of(2026, 12, 23, 10, 5));
        assertEquals(1, runMapper.updateById(loadedRun));
        AgentRun updatedRun = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", updatedRun.getStatus());
        assertEquals(321, updatedRun.getTotalTokens());
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 5), updatedRun.getFinishedAt());

        AgentMessage message = insertMessage(conversation, run, "USER", "你好", null);
        assertNotNull(message.getId());
        AgentMessage loadedMessage = messageMapper.selectById(message.getId());
        assertEquals(conversation.getId(), loadedMessage.getConversationId());
        assertEquals(run.getId(), loadedMessage.getRunId());
        assertEquals(teacherId, loadedMessage.getTeacherId());
        assertEquals("USER", loadedMessage.getRole());
        assertEquals("你好", loadedMessage.getContent());
        assertNull(loadedMessage.getMetaJson());
        assertNull(loadedMessage.getActionId());
        assertNotNull(loadedMessage.getCreatedAt());
        loadedMessage.setContent("已编辑的消息");
        loadedMessage.setMetaJson("{\"sentSensitiveData\":true}");
        assertEquals(1, messageMapper.updateById(loadedMessage));
        AgentMessage updatedMessage = messageMapper.selectById(message.getId());
        assertEquals("已编辑的消息", updatedMessage.getContent());
        assertEquals("{\"sentSensitiveData\":true}", updatedMessage.getMetaJson());
        assertEquals(1, messageMapper.deleteById(message.getId()));
        assertNull(messageMapper.selectById(message.getId()));

        AgentRunEvent event = insertEvent(run.getId(), 1, "run.started");
        assertNotNull(event.getId());
        AgentRunEvent loadedEvent = eventMapper.selectById(event.getId());
        assertEquals(run.getId(), loadedEvent.getRunId());
        assertEquals(1, loadedEvent.getSeq());
        assertEquals("run.started", loadedEvent.getEventType());
        assertEquals("{\"status\":\"RUNNING\"}", loadedEvent.getPayloadJson());
        assertNotNull(loadedEvent.getCreatedAt());
        loadedEvent.setEventType("run.completed");
        assertEquals(1, eventMapper.updateById(loadedEvent));
        assertEquals("run.completed", eventMapper.selectById(event.getId()).getEventType());
        assertEquals(1, eventMapper.deleteById(event.getId()));
        assertNull(eventMapper.selectById(event.getId()));

        AgentToolCall toolCall = insertToolCall(run.getId());
        assertNotNull(toolCall.getId());
        AgentToolCall loadedToolCall = toolCallMapper.selectById(toolCall.getId());
        assertEquals(run.getId(), loadedToolCall.getRunId());
        assertEquals("call-1", loadedToolCall.getProviderCallId());
        assertEquals("student_search", loadedToolCall.getToolName());
        assertEquals("READ_ONLY", loadedToolCall.getToolType());
        assertEquals("STUDENT", loadedToolCall.getToolGroup());
        assertEquals("SUCCEEDED", loadedToolCall.getStatus());
        assertEquals("a".repeat(64), loadedToolCall.getArgumentsDigest());
        assertEquals("[1,2]", loadedToolCall.getObjectIdsJson());
        assertEquals("PARENT_PHONE,ADDRESS", loadedToolCall.getDataCategories());
        assertEquals(15, loadedToolCall.getDurationMs());
        assertNull(loadedToolCall.getErrorCode());
        assertNotNull(loadedToolCall.getCreatedAt());
        assertNotNull(loadedToolCall.getFinishedAt());
        loadedToolCall.setStatus("FAILED");
        loadedToolCall.setErrorCode("INTERNAL");
        assertEquals(1, toolCallMapper.updateById(loadedToolCall));
        AgentToolCall updatedToolCall = toolCallMapper.selectById(toolCall.getId());
        assertEquals("FAILED", updatedToolCall.getStatus());
        assertEquals("INTERNAL", updatedToolCall.getErrorCode());
        assertEquals(1, toolCallMapper.deleteById(toolCall.getId()));
        assertNull(toolCallMapper.selectById(toolCall.getId()));

        AgentAction action = insertAction(conversation, run, "trace-crud-001");
        assertNotNull(action.getId());
        AgentAction loadedAction = actionMapper.selectById(action.getId());
        assertEquals(run.getId(), loadedAction.getRunId());
        assertEquals(conversation.getId(), loadedAction.getConversationId());
        assertEquals(teacherId, loadedAction.getTeacherId());
        assertEquals("admin", loadedAction.getArea());
        assertEquals("EXECUTABLE", loadedAction.getMode());
        assertEquals("LESSON_COMPLETE", loadedAction.getKind());
        assertEquals("LESSON", loadedAction.getTargetType());
        assertEquals(12345L, loadedAction.getTargetId());
        assertEquals("{}", loadedAction.getPayloadJson());
        assertEquals("{\"title\":\"完成课次\"}", loadedAction.getPreviewJson());
        assertEquals("r".repeat(64), loadedAction.getRevision());
        assertEquals("i".repeat(64), loadedAction.getImpactDigest());
        assertEquals("PROPOSED", loadedAction.getStatus());
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 20), loadedAction.getExpiresAt());
        assertNull(loadedAction.getConfirmedAt());
        assertNull(loadedAction.getExecutedAt());
        assertNull(loadedAction.getResultJson());
        assertNull(loadedAction.getErrorCode());
        assertNull(loadedAction.getErrorMessage());
        assertEquals("trace-crud-001", loadedAction.getTraceId());
        assertNotNull(loadedAction.getCreatedAt());
        loadedAction.setStatus("SUCCEEDED");
        loadedAction.setConfirmedAt(LocalDateTime.of(2026, 12, 23, 10, 11));
        loadedAction.setExecutedAt(LocalDateTime.of(2026, 12, 23, 10, 11, 5));
        loadedAction.setResultJson("{\"summary\":\"已完成\"}");
        assertEquals(1, actionMapper.updateById(loadedAction));
        AgentAction updatedAction = actionMapper.selectById(action.getId());
        assertEquals("SUCCEEDED", updatedAction.getStatus());
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 11), updatedAction.getConfirmedAt());
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 11, 5), updatedAction.getExecutedAt());
        assertEquals("{\"summary\":\"已完成\"}", updatedAction.getResultJson());
        assertEquals(1, actionMapper.deleteById(action.getId()));
        assertNull(actionMapper.selectById(action.getId()));
    }

    @Test
    @Transactional
    void queriesFilterByTeacherAndRelationsAreReadable() {
        long teacherA = 950101L;
        long teacherB = 950102L;
        AgentConversation conversationA = insertConversation(teacherA, "admin", "A 的会话");
        AgentRun runA = insertRun(conversationA, "WAITING_CONFIRMATION");
        AgentAction actionA = insertAction(conversationA, runA, "trace-teacher-a");
        AgentMessage messageA = insertMessage(conversationA, runA, "ASSISTANT", "已生成动作预览", actionA.getId());
        insertEvent(runA.getId(), 1, "action.proposed");
        insertToolCall(runA.getId());

        AgentConversation conversationB = insertConversation(teacherB, "workbench", "B 的会话");
        AgentRun runB = insertRun(conversationB, "WAITING_CONFIRMATION");
        AgentAction actionB = insertAction(conversationB, runB, "trace-teacher-b");
        insertMessage(conversationB, runB, "ASSISTANT", "B 的回复", actionB.getId());
        insertEvent(runB.getId(), 1, "action.proposed");
        insertToolCall(runB.getId());

        List<AgentConversation> conversationsOfA = conversationMapper.selectList(
                new LambdaQueryWrapper<AgentConversation>().eq(AgentConversation::getTeacherId, teacherA));
        assertEquals(List.of(conversationA.getId()),
                conversationsOfA.stream().map(AgentConversation::getId).toList());

        List<AgentAction> actionsOfB = actionMapper.selectList(
                new LambdaQueryWrapper<AgentAction>().eq(AgentAction::getTeacherId, teacherB));
        assertEquals(List.of(actionB.getId()), actionsOfB.stream().map(AgentAction::getId).toList());
        assertNull(actionMapper.selectOne(new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getId, actionA.getId()).eq(AgentAction::getTeacherId, teacherB)),
                "按教师过滤不得读到其他教师的动作");

        AgentAction actionByRun = actionMapper.selectOne(
                new LambdaQueryWrapper<AgentAction>().eq(AgentAction::getRunId, runA.getId()));
        assertEquals(actionA.getId(), actionByRun.getId());
        assertEquals(conversationA.getId(), actionByRun.getConversationId());
        assertEquals(teacherA, actionByRun.getTeacherId());

        List<AgentMessage> messagesOfA = messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationA.getId())
                .eq(AgentMessage::getTeacherId, teacherA));
        assertEquals(1, messagesOfA.size());
        assertEquals(actionA.getId(), messagesOfA.get(0).getActionId());
        assertEquals(actionA.getId(), actionMapper.selectById(messagesOfA.get(0).getActionId()).getId());

        assertEquals(1, eventMapper.selectCount(
                new LambdaQueryWrapper<AgentRunEvent>().eq(AgentRunEvent::getRunId, runA.getId())));
        assertEquals(1, toolCallMapper.selectCount(
                new LambdaQueryWrapper<AgentToolCall>().eq(AgentToolCall::getRunId, runA.getId())));
        assertEquals(1, runMapper.selectCount(
                new LambdaQueryWrapper<AgentRun>().eq(AgentRun::getTeacherId, teacherB)));
    }

    @Test
    @Transactional
    void agentRunGeneratedColumnEnforcesOneRunningPerConversation() {
        AgentConversation conversation = insertConversation(950201L, "admin", "RUNNING 唯一测试");
        AgentRun first = insertRun(conversation, "RUNNING");
        Long generatedFirst = jdbcTemplate.queryForObject(
                "SELECT running_conversation_id FROM css_agent_run WHERE id = ?", Long.class, first.getId());
        assertEquals(conversation.getId(), generatedFirst, "RUNNING 时生成列应等于 conversation_id");

        assertThrows(DuplicateKeyException.class, () -> insertRun(conversation, "RUNNING"),
                "同一会话不得存在第二行 RUNNING");

        first.setStatus("COMPLETED");
        assertEquals(1, runMapper.updateById(first));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT running_conversation_id FROM css_agent_run WHERE id = ?", Long.class, first.getId()),
                "非 RUNNING 时生成列应为 NULL");

        AgentRun second = insertRun(conversation, "RUNNING");
        assertNotEquals(first.getId(), second.getId());
        assertEquals(conversation.getId(), jdbcTemplate.queryForObject(
                "SELECT running_conversation_id FROM css_agent_run WHERE id = ?", Long.class, second.getId()));
    }

    @Test
    @Transactional
    void runEventUniqueRunSeqRejectsDuplicateSeqAndAllowsSameSeqOnAnotherRun() {
        AgentConversation conversation = insertConversation(950301L, "admin", "事件唯一测试");
        AgentRun run1 = insertRun(conversation, "RUNNING");
        insertEvent(run1.getId(), 1, "run.started");
        insertEvent(run1.getId(), 2, "tool.started");
        assertThrows(DuplicateKeyException.class, () -> insertEvent(run1.getId(), 2, "tool.started"),
                "(run_id, seq) 必须唯一");

        AgentRun run2 = insertRun(insertConversation(950302L, "admin", "另一个会话"), "RUNNING");
        AgentRunEvent firstEventOfRun2 = insertEvent(run2.getId(), 1, "run.started");
        assertNotNull(firstEventOfRun2.getId());
        assertEquals(2, eventMapper.selectCount(
                new LambdaQueryWrapper<AgentRunEvent>().eq(AgentRunEvent::getRunId, run1.getId())));
    }

    @Test
    void agentRunEntityDoesNotMapGeneratedRunningConversationColumn() {
        assertThrows(NoSuchFieldException.class,
                () -> AgentRun.class.getDeclaredField("runningConversationId"),
                "AgentRun 不应映射数据库生成列 running_conversation_id");
        for (java.lang.reflect.Field field : AgentRun.class.getDeclaredFields()) {
            assertFalse(field.getName().toLowerCase().contains("runningconversation"));
        }
    }

    @Test
    void testDataCleanerRemovesCommittedAgentRowsButKeepsOtherTeacher() {
        long teacher = 950401L;
        long otherTeacher = 950402L;
        try {
            AgentConversation conversation = insertConversation(teacher, "admin", "待清理");
            AgentRun run = insertRun(conversation, "COMPLETED");
            AgentAction action = insertAction(conversation, run, "trace-cleaner");
            insertMessage(conversation, run, "ASSISTANT", "待清理消息", action.getId());
            insertEvent(run.getId(), 1, "run.completed");
            insertToolCall(run.getId());
            AgentConversation otherConversation = insertConversation(otherTeacher, "workbench", "其他教师");
            insertRun(otherConversation, "COMPLETED");

            assertTrue(conversationMapper.selectCount(new LambdaQueryWrapper<AgentConversation>()
                    .eq(AgentConversation::getTeacherId, teacher)) > 0);

            cleaner.cleanByTeacher(teacher);

            assertEquals(0, conversationMapper.selectCount(new LambdaQueryWrapper<AgentConversation>()
                    .eq(AgentConversation::getTeacherId, teacher)));
            assertEquals(0, runMapper.selectCount(new LambdaQueryWrapper<AgentRun>()
                    .eq(AgentRun::getTeacherId, teacher)));
            assertEquals(0, actionMapper.selectCount(new LambdaQueryWrapper<AgentAction>()
                    .eq(AgentAction::getTeacherId, teacher)));
            assertEquals(0, messageMapper.selectCount(new LambdaQueryWrapper<AgentMessage>()
                    .eq(AgentMessage::getTeacherId, teacher)));
            assertEquals(0, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM css_agent_run_event WHERE run_id = ?", Integer.class, run.getId()));
            assertEquals(0, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM css_agent_tool_call WHERE run_id = ?", Integer.class, run.getId()));
            assertEquals(1, conversationMapper.selectCount(new LambdaQueryWrapper<AgentConversation>()
                    .eq(AgentConversation::getTeacherId, otherTeacher)), "其他教师的数据不得被清理");
        } finally {
            cleaner.cleanByTeacher(teacher);
            cleaner.cleanByTeacher(otherTeacher);
        }
    }

    private void assertThatSelectCountsAreZero() {
        assertEquals(0L, conversationMapper.selectCount(null));
        assertEquals(0L, messageMapper.selectCount(null));
        assertEquals(0L, runMapper.selectCount(null));
        assertEquals(0L, eventMapper.selectCount(null));
        assertEquals(0L, toolCallMapper.selectCount(null));
        assertEquals(0L, actionMapper.selectCount(null));
    }

    private AgentConversation insertConversation(long teacherId, String area, String title) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea(area);
        conversation.setTitle(title);
        assertEquals(1, conversationMapper.insert(conversation));
        return conversation;
    }

    private AgentConversation insertConversationWithNullTitle(long teacherId, String area) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea(area);
        assertEquals(1, conversationMapper.insert(conversation));
        return conversation;
    }

    private AgentRun insertRun(AgentConversation conversation, String status) {
        AgentRun run = new AgentRun();
        run.setConversationId(conversation.getId());
        run.setTeacherId(conversation.getTeacherId());
        run.setArea(conversation.getArea());
        run.setStatus(status);
        run.setClientRequestId("req-" + UUID.randomUUID());
        run.setModel("fake-model");
        run.setPromptVersion("teacher-agent-v1");
        run.setToolSchemaVersion("teacher-tools-v1");
        assertEquals(1, runMapper.insert(run));
        return run;
    }

    private AgentMessage insertMessage(AgentConversation conversation, AgentRun run, String role,
                                       String content, Long actionId) {
        AgentMessage message = new AgentMessage();
        message.setConversationId(conversation.getId());
        message.setRunId(run.getId());
        message.setTeacherId(conversation.getTeacherId());
        message.setRole(role);
        message.setContent(content);
        message.setActionId(actionId);
        assertEquals(1, messageMapper.insert(message));
        return message;
    }

    private AgentRunEvent insertEvent(Long runId, int seq, String eventType) {
        AgentRunEvent event = new AgentRunEvent();
        event.setRunId(runId);
        event.setSeq(seq);
        event.setEventType(eventType);
        event.setPayloadJson("{\"status\":\"RUNNING\"}");
        assertEquals(1, eventMapper.insert(event));
        return event;
    }

    private AgentToolCall insertToolCall(Long runId) {
        AgentToolCall toolCall = new AgentToolCall();
        toolCall.setRunId(runId);
        toolCall.setProviderCallId("call-1");
        toolCall.setToolName("student_search");
        toolCall.setToolType("READ_ONLY");
        toolCall.setToolGroup("STUDENT");
        toolCall.setStatus("SUCCEEDED");
        toolCall.setArgumentsDigest("a".repeat(64));
        toolCall.setObjectIdsJson("[1,2]");
        toolCall.setDataCategories("PARENT_PHONE,ADDRESS");
        toolCall.setDurationMs(15);
        toolCall.setFinishedAt(LocalDateTime.of(2026, 12, 23, 10, 0, 3));
        assertEquals(1, toolCallMapper.insert(toolCall));
        return toolCall;
    }

    private AgentAction insertAction(AgentConversation conversation, AgentRun run, String traceId) {
        AgentAction action = new AgentAction();
        action.setRunId(run.getId());
        action.setConversationId(conversation.getId());
        action.setTeacherId(conversation.getTeacherId());
        action.setArea(conversation.getArea());
        action.setMode("EXECUTABLE");
        action.setKind("LESSON_COMPLETE");
        action.setTargetType("LESSON");
        action.setTargetId(12345L);
        action.setPayloadJson("{}");
        action.setPreviewJson("{\"title\":\"完成课次\"}");
        action.setRevision("r".repeat(64));
        action.setImpactDigest("i".repeat(64));
        action.setStatus("PROPOSED");
        action.setExpiresAt(LocalDateTime.of(2026, 12, 23, 10, 20));
        action.setTraceId(traceId);
        assertEquals(1, actionMapper.insert(action));
        return action;
    }
}
