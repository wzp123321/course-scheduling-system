# Tasks

## 1. 后端模型客户端流式改造

- [x] 1.1 在 `AgentModelClient` 新增 `default AgentModelResponse complete(AgentModelRequest, Consumer<String> onDelta)` 并默认委托原 `complete(AgentModelRequest)`；验证后端编译通过且既有模型测试替身无需改动。
- [x] 1.2 在 `AgentProperties` 与 `application.yml` 增加 `stream-flush-chars`（默认 32）与 `stream-flush-interval-ms`（默认 80）及对应 `APP_AGENT_STREAM_*` 覆盖项；验证属性绑定测试通过。
- [x] 1.3 改造 `OpenAiCompatibleAgentModelClient` 流式路径：JDK `HttpClient` 异步按行读取 `data:` 帧、`stream: true` 与 `stream_options.include_usage`、`delta.content` 按阈值/间隔聚合冲刷、`tool_calls` 按 `index` 拼接并复用现有严格校验、异常映射与取消中断；验证新增单测覆盖正常分片、工具参数分片、非法 JSON、超限、空响应、超时与取消。
- [x] 1.4 在 `AgentResilientModelClient` 覆写带 `onDelta` 的方法，首次推增量后禁止重试，保留熔断与成功计数；验证单测覆盖「首字节前重试」与「已推增量后不重试」。

## 2. 后端运行循环与事件

- [x] 2.1 `AgentRunLoop` 调用带增量回调的模型方法，将 flush 文本通过 `AgentRunEventService.append(runId, "message.delta", {"delta": ...})` 发布；回调内检查取消标记与 deadline 并中断上游流；验证既有 `AgentRuntimeApiTest` 与新增流式运行循环测试通过，事件 `seq` 连续。
- [x] 2.2 不改已执行的 `V3__agent_assistant.sql`（避免 Flyway checksum 不匹配导致线上启动失败），在 `docs/agent-deploy.md` 与 `course-scheduling-server/.env.example` 补充两个可选流式覆盖项；验证 Flyway 校验通过且文档明文 `NUL=0`。

## 3. 前端流式呈现

- [x] 3.1 在 `src/types/agent.ts` 增加 `'message.delta': { delta: string }`，在 `src/api/agent.ts` 的 `KNOWN_EVENTS` 与 `isValidEventPayload()` 增加该事件校验；验证 `agentStream.spec.ts` 新增用例通过。
- [x] 3.2 在 `src/stores/agent.ts` 增加 `streamingText` / `streamingRunId` 与 `applyEventPayload` 的 `message.delta` 分支，`message.completed`、终态失败/取消、切换会话与新建运行时清除临时态；验证 `agent.spec.ts` 新增用例通过。
- [x] 3.3 在 `AgentMessageList.vue` 与 `AgentDrawer.vue` 渲染临时流式助手气泡（含生成中标记）并在流式文本变化时自动滚动；验证组件测试与 `pnpm build` 通过。

## 4. 集成验证与上线

- [ ] 4.1 运行后端 `mvn test` 与前端 `pnpm test` 全量测试，确认无回归；验证全部通过（并发超时项单独复跑）。
- [x] 4.2 备份线上 `/opt/course-scheduling`、`course_scheduling` 数据库、systemd unit 与 Nginx 配置，替换新 jar 与前端 dist 并重启 `course-scheduling.service`；验证服务 active、`about.json` commitId 与本地 HEAD 一致。
- [x] 4.3 用真实 DeepSeek 跑一轮只读问答，验证 SSE 连续出现多条 `message.delta`、页面逐段增长、`message.completed` 仅出现一次且 `run.completed` 正常收尾；验证失败则按备份制品回滚。

实测备注：前端 397/397 全绿；后端 393/394 通过，唯一失败 `ActionLockedTimeIntegrationTest.expiryUsesServerTimeReadAfterWaitingOnActionLockAcrossExpiryAndMidnight` 因硬编码 T0=`2026-12-23 23:59:30` 已过、锁外预检按真实时间判过期而未进入等锁状态，与流式改动无关（既有时间依赖缺陷，未修）。

上线备注：备份 `/opt/backup/course-scheduling-20261224-1545/`；Flyway 3 迁移校验通过；旧前端留为 `web/courseSchedulingWeb.old-stream-20261224`。真模流式验收（run 6）：`run.started / tool.started / tool.completed / message.delta ×4 / message.completed / run.completed`，seq 1..9 连续落库，4 段增量拼接与定稿文本一致，回答「2026年12月实际收入为 1520.00 元（152000 分，按本月已收收费单口径）」。
