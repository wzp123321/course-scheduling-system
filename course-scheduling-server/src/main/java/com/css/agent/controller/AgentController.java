package com.css.agent.controller;

import com.css.agent.action.AgentActionConfirmOutcome;
import com.css.agent.action.AgentActionConfirmService;
import com.css.agent.action.AgentActionService;
import com.css.agent.config.AgentAvailability;
import com.css.agent.config.AgentProperties;
import com.css.agent.dto.AgentActionConfirmRequest;
import com.css.agent.dto.AgentRunCreateRequest;
import com.css.agent.policy.AgentArea;
import com.css.agent.runtime.AgentRunStatus;
import com.css.agent.service.AgentConversationService;
import com.css.agent.service.AgentRunService;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.vo.AgentActionVO;
import com.css.agent.vo.AgentConversationDetailVO;
import com.css.agent.vo.AgentConversationSummaryVO;
import com.css.agent.vo.AgentRunCreatedVO;
import com.css.agent.vo.AgentRunDetailVO;
import com.css.agent.vo.AgentRunVO;
import com.css.agent.vo.AgentStatusVO;
import com.css.agent.vo.AgentToolSummaryVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.security.SourceClientContext;
import com.css.common.web.ApiResponse;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * /api/agent JSON 接口：状态、会话、运行创建/取消/查询、动作查询/确认/取消。
 * 所有读写都用 @CurrentTeacher（JWT）过滤；写请求的 X-Source-Client 已由 SourceClientFilter 校验。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentProperties properties;
    private final AgentAvailability availability;
    private final AgentToolRegistry toolRegistry;
    private final AgentConversationService conversationService;
    private final AgentRunService runService;
    private final AgentActionService actionService;
    private final AgentActionConfirmService confirmService;

    public AgentController(AgentProperties properties, AgentAvailability availability,
                           AgentToolRegistry toolRegistry, AgentConversationService conversationService,
                           AgentRunService runService, AgentActionService actionService,
                           AgentActionConfirmService confirmService) {
        this.properties = properties;
        this.availability = availability;
        this.toolRegistry = toolRegistry;
        this.conversationService = conversationService;
        this.runService = runService;
        this.actionService = actionService;
        this.confirmService = confirmService;
    }

    @PostMapping("/status")
    public ApiResponse<AgentStatusVO> status(@RequestParam(required = false) String area) {
        AgentArea parsed = AgentConversationService.requireArea(area);
        List<AgentToolSummaryVO> tools = new ArrayList<>();
        for (AgentTool tool : toolRegistry.forArea(parsed)) {
            tools.add(new AgentToolSummaryVO(tool.name(), tool.title(), tool.description(),
                    tool.type() == null ? null : tool.type().name(),
                    tool.group() == null ? null : tool.group().name()));
        }
        AgentStatusVO vo = new AgentStatusVO();
        vo.setEnabled(availability.enabled());
        vo.setModelConfigured(availability.modelConfigured());
        vo.setDisabledReason(availability.disabledReason());
        vo.setArea(parsed.code());
        vo.setAreaLabel(parsed.label());
        vo.setTools(tools);
        vo.setLimits(new AgentStatusVO.Limits(properties.getActionTtlSeconds(),
                properties.getMaxMessageChars(), properties.getRetentionDays()));
        return ApiResponse.ok(vo);
    }

    @PostMapping("/conversations")
    public ApiResponse<PageResult<AgentConversationSummaryVO>> conversations(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(required = false) String area,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(conversationService.page(teacher, area, page, size));
    }

    @PostMapping("/conversations/{id}")
    public ApiResponse<AgentConversationDetailVO> conversationDetail(
            @CurrentTeacher LoginTeacher teacher,
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int messagePage,
            @RequestParam(defaultValue = "30") int messageSize,
            @RequestParam(defaultValue = "1") int actionPage,
            @RequestParam(defaultValue = "20") int actionSize) {
        requirePositive(id, "id");
        return ApiResponse.ok(conversationService.detail(teacher, id, messagePage, messageSize,
                actionPage, actionSize));
    }

    @PostMapping("/runs")
    public ApiResponse<AgentRunCreatedVO> createRun(@CurrentTeacher LoginTeacher teacher,
                                                    @RequestBody(required = false) AgentRunCreateRequest request) {
        return ApiResponse.ok(runService.create(teacher, request));
    }

    @PostMapping("/runs/{runId}/cancel")
    public ApiResponse<AgentRunVO> cancelRun(@CurrentTeacher LoginTeacher teacher, @PathVariable Long runId) {
        requirePositive(runId, "runId");
        return ApiResponse.ok(runService.cancel(teacher, runId));
    }

    @PostMapping("/runs/{runId}")
    public ApiResponse<AgentRunDetailVO> runDetail(@CurrentTeacher LoginTeacher teacher, @PathVariable Long runId) {
        requirePositive(runId, "runId");
        return ApiResponse.ok(runService.detail(teacher, runId));
    }

    @PostMapping("/actions/{actionId}")
    public ApiResponse<AgentActionVO> action(@CurrentTeacher LoginTeacher teacher, @PathVariable Long actionId) {
        requirePositive(actionId, "actionId");
        AgentActionVO action = actionService.getOwnedVO(teacher.id(), actionId);
        if (action == null) {
            throw BizException.notFound();
        }
        return ApiResponse.ok(action);
    }

    @PostMapping("/actions/{actionId}/confirm")
    public ApiResponse<AgentActionVO> confirm(@CurrentTeacher LoginTeacher teacher, @PathVariable Long actionId,
                                              @RequestBody(required = false) AgentActionConfirmRequest request) {
        requirePositive(actionId, "actionId");
        if (request == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        if (!request.unknownFields().isEmpty()) {
            String field = request.unknownFields().keySet().iterator().next();
            throw BizException.param(field, "确认请求只能包含 expectedRevision");
        }
        if (request.getExpectedRevision() == null || request.getExpectedRevision().isBlank()) {
            throw BizException.param("expectedRevision", "expectedRevision 不能为空");
        }
        SourceClient source = SourceClientContext.current();
        AgentActionConfirmOutcome outcome = confirmService.confirm(teacher, source, actionId,
                request.getExpectedRevision());
        if (outcome == null) {
            throw BizException.of(ErrorCode.INTERNAL_ERROR);
        }
        if (outcome.isSuccess()) {
            return ApiResponse.ok(outcome.getAction());
        }
        ErrorCode code = outcome.getErrorCode() == null ? ErrorCode.INTERNAL_ERROR : outcome.getErrorCode();
        return ApiResponse.fail(code, outcome.getMessage(), outcome.getAction());
    }

    @PostMapping("/actions/{actionId}/cancel")
    public ApiResponse<AgentActionVO> cancelAction(@CurrentTeacher LoginTeacher teacher, @PathVariable Long actionId) {
        requirePositive(actionId, "actionId");
        return ApiResponse.ok(actionService.cancel(teacher.id(), SourceClientContext.current(), actionId));
    }

    private static void requirePositive(Long id, String field) {
        if (id == null || id <= 0) {
            throw BizException.param(field, "必须为正整数 ID");
        }
    }
}
