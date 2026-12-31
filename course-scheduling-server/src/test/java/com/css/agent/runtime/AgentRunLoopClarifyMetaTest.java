package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.css.agent.action.AgentActionService;
import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentPageContext;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelToolCall;
import com.css.agent.policy.AgentArea;
import com.css.agent.policy.AgentPrivacyMetaPolicy;
import com.css.agent.service.AgentQuotaService;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolCallExecutor;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.AgentToolRouteDecision;
import com.css.agent.tool.AgentToolRouteMode;
import com.css.agent.tool.AgentToolRouteSelector;
import com.css.agent.tool.AgentToolRouteStage;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import com.css.agent.tool.ToolCall;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AgentRunLoop 澄清元数据写入：clarify 工具执行后进入下一轮无工具文本回答时，
 * completeText 仍能拿到跨轮保留的 clarify 工具入参并写入 meta_json.clarification.selectionMode。
 */
class AgentRunLoopClarifyMetaTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 27, 14, 0, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeAll
    static void initTableInfo() {
        // 纯 JUnit 不启动 Spring/MyBatis，手动初始化 AgentRun 的 TableInfo 以支持 Lambda 列解析
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AgentRun.class);
    }

    @Test
    void clarifyThenCompleteTextWritesSelectionModeFromClarifyArguments() throws Exception {
        AgentProperties properties = new AgentProperties();
        AgentModelClient modelClient = mock(AgentModelClient.class);
        AgentQuotaService quotaService = mock(AgentQuotaService.class);
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentConversationMapper conversationMapper = mock(AgentConversationMapper.class);
        AgentMessageMapper messageMapper = mock(AgentMessageMapper.class);
        AgentRunEventService eventService = mock(AgentRunEventService.class);
        AgentToolRegistry toolRegistry = mock(AgentToolRegistry.class);
        AgentToolCallExecutor toolExecutor = mock(AgentToolCallExecutor.class);
        AgentActionService actionService = mock(AgentActionService.class);
        AgentPromptBuilder promptBuilder = mock(AgentPromptBuilder.class);
        AgentConversationSummarizer summarizer = mock(AgentConversationSummarizer.class);
        AgentRunFinisher runFinisher = mock(AgentRunFinisher.class);
        AgentRunTerminalizer terminalizer = mock(AgentRunTerminalizer.class);
        AgentToolRouteSelector routeSelector = mock(AgentToolRouteSelector.class);
        AgentPrivacyMetaPolicy privacyMetaPolicy = new AgentPrivacyMetaPolicy();

        AgentRun run = new AgentRun();
        run.setId(1L);
        run.setConversationId(1L);
        run.setTeacherId(2L);
        run.setArea("workbench");
        run.setStatus(AgentRunStatus.RUNNING.name());
        run.setStartedAt(NOW.minusSeconds(5));
        run.setCancelRequested(false);
        when(runMapper.selectById(1L)).thenReturn(run);

        AgentConversation conversation = new AgentConversation();
        conversation.setId(1L);
        conversation.setTeacherId(2L);
        when(conversationMapper.selectById(1L)).thenReturn(conversation);
        when(messageMapper.selectList(any())).thenReturn(List.of());
        when(actionService.openByConversation(any(), any(), any())).thenReturn(List.of());
        when(promptBuilder.build(any(), any(), any(), any(), any())).thenReturn(List.of());

        AgentTool readTool = new AgentTool("student_search", "查询学生列表", "只读查询",
                AgentToolGroup.STUDENT, ToolType.READ_ONLY, Set.of(AgentArea.WORKBENCH),
                objectMapper.createObjectNode(), null);
        when(toolRegistry.find(any())).thenReturn(Optional.empty());
        when(toolRegistry.find("student_search")).thenReturn(Optional.of(readTool));

        when(routeSelector.initial(any(), any(), any(), anyInt()))
                .thenReturn(new AgentToolRouteDecision(1, AgentToolRouteStage.INITIAL,
                        AgentToolRouteMode.SELECTIVE, Set.of(AgentToolGroup.STUDENT),
                        List.of("student_search"), "test"));
        when(routeSelector.expandAfterReadResults(any(), anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(routeSelector.expandAfterText(any(), anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(Optional.empty());

        ClarifyCandidateBlock clarify = new ClarifyCandidateBlock("student_search", "fp",
                List.of(new ClarifyCandidate("STUDENT", 12L, "王小明", null)));
        ToolOutcome outcome = ToolOutcome.success(objectMapper.createObjectNode()).withClarify(clarify);
        when(toolExecutor.execute(any(AgentToolContext.class), any(ToolCall.class))).thenReturn(outcome);

        when(quotaService.reserveModelCall(any(), any(), anyInt(), anyInt()))
                .thenReturn(new AgentQuotaService.TokenReservation(1L, 1024));

        AgentModelToolCall call = new AgentModelToolCall("call-1", "student_search",
                "{\"studentIds\":[12,18]}");
        AgentModelResponse toolRound = new AgentModelResponse("",
                List.of(call), "tool_calls", null);
        AgentModelResponse textRound = new AgentModelResponse("请选择要查看的学生",
                List.of(), "stop", null);
        when(modelClient.complete(any(AgentModelRequest.class), any())).thenReturn(toolRound, textRound);

        AgentRunContext ctx = AgentRunContext.builder()
                .runId(1L)
                .conversationId(1L)
                .teacherId(2L)
                .area(AgentArea.WORKBENCH)
                .today(NOW.toLocalDate())
                .deadline(NOW.plusMinutes(5))
                .pageContext(AgentPageContext.empty())
                .userTurnIndex(1)
                .build();

        new AgentRunLoop(properties, modelClient, quotaService, runMapper, conversationMapper,
                messageMapper, eventService, toolRegistry, toolExecutor, actionService, promptBuilder,
                summarizer, runFinisher, terminalizer, privacyMetaPolicy, objectMapper, routeSelector, CLOCK)
                .execute(ctx);

        ArgumentCaptor<String> metaCaptor = ArgumentCaptor.forClass(String.class);
        verify(runFinisher).completeWithMessage(eq(1L), eq("请选择要查看的学生"), metaCaptor.capture());
        JsonNode clarification = objectMapper.readTree(metaCaptor.getValue()).path("clarification");
        assertEquals("student_search", clarification.path("sourceTool").asText());
        assertEquals("STUDENT", clarification.path("topicGroup").asText());
        assertEquals(1, clarification.path("turnIndex").asInt());
        assertEquals("MULTIPLE", clarification.path("selectionMode").asText());
    }
}
