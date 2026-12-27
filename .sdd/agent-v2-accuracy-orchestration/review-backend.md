# 后端生产代码交叉评审报告（卡点③ · 只读）

- Change：`agent-v2-accuracy-orchestration`　日期：2026-12-27
- 评审方式：静态逐文件阅读 + 跨文件签名/调用核对；未运行 mvn / 编译 / 测试 / node / pnpm；未改动任何代码、测试、配置。
- 范围：仅本变更后端生产代码与新增文档段落；测试、评估脚本、前端与同工作区另一变更（`workbench-single-screen-layout`）的改动不在本次评审范围。

## 结论：通过（无 🔴 阻断；🟡 3 项应修/收敛；🟢 2 项建议）

| 级别 | 数量 | 摘要 |
|---|---|---|
| 🔴 阻断 | 0 | 未发现编译/语义阻断或违背 spec 硬约束 |
| 🟡 应修 | 3 | 轮次统计失败写侧未按详设写 null；补发评估缺工具预算/时限前置；详设冻结签名/原因码与实现不一致 |
| 🟢 建议 | 2 | `initial.groups` 是否含基础工具组口径歧义；`writeIntent` 查询词优先属细化需注记 |

## 必查五项逐项结论

| 项 | 结论 | 证据（文件:行） |
|---|---|---|
| ① 存在性 | 通过 | 新增：`V4__agent_tool_route.sql:28-30`；`AgentToolRouteMode.java:8-13`；`AgentToolRouteStage.java:8-19`；`AgentToolRouteDecision.java:18-37`；`AgentToolRouteSelector.java:30-623`；`AgentClarificationMetaCodec.java:20-132`；`AgentToolRouteJournal.java:19-158`。改动：`AgentProperties.java:211-227`；`AgentClarificationContext.java:14-43`；`AgentClarificationLoader.java:46-181`；`AgentRunContext.java:42-52`；`AgentRunLoop.java:89-118,183-189,253-257,421-512,575-603`；`AgentRunWorker.java:73-104`；`AgentRun.java:35-36`；`AgentToolContext.java:38-39`；`AgentToolCallExecutor.java:68-73`；`application.yml:91-94`；`.env.example:71-78`；`docs/agent-deploy.md:30-42,65,89`。 |
| ② 非占位 | 通过 | 选择器为真实词表/规则/优先级/门控（`:91-294,309-622`）；Journal 真实截断与序列化（`:51-153`）；Loader 六步判定（`:65-103,196-224`）；RunLoop 决策/补发/早退补写（`:183-257,421-512`）；无 TODO、无空实现、无写死结果绕过。 |
| ③ 契约吻合 | 通过（2 处偏差见 🟡3/🟢） | `AgentToolRouteSelector`：`detectGroups(area,page,msg):117`、`initial:125`、`expandAfterText:152`、`expandAfterReadResults:201`（参数类型偏差）、`full:274`、`explainOnly:283`、`static hasReferenceCue:292`；Journal `MAX_JSON_CHARS=16000/MAX_CALLS=16/append:51/currentJson:85/clear:97/RouteEntry:34`；Loader 5 参 `loadBefore:65` + `countUserTurns:171` + `parse:114` + 注入 `:46`；Codec 常量 `:23-30` 与 4 方法 `:42-111`；`allowedToolNames`：`AgentToolContext:39`；Executor 守卫位置与返回：`AgentToolCallExecutor.java:63-74`（`registry.find` 后、`auditService.begin` 前，`TOOL_NOT_ALLOWED`）。 |
| ④ 可编译性/运行时事实 | 未发现 🔴；2 处 🟡 | 跨文件核对通过：`new AgentToolRouteDecision` 6 参各调用点（Selector 4 处、RunLoop:433）与 record 一致；`AgentRunLoop` 新参 `routeSelector/agentClock` 有字段赋值（`:89,117-118`），Spring 构造注入类型齐全（`AgentConfiguration.java:25` Clock bean）；`AgentRunContext.builder` 新字段名与 getter 一致（RunLoop:433-434,477,584）；`selectCount` 为 `Long`（MP BaseMapper）且 null 已判空（Loader:219-223）；`Set.copyOf`/`List.copyOf`/record 紧凑构造器/`@Builder.Default` 用法合法；`AgentRun.getToolRouteJson` 由 `@Data` 生成；历史 meta 不写不删（Loader 只读）；日志仅 runId/conversationId/异常类（Loader:100,162,178；RunLoop:510；Worker:80）。语义核对：路由非授权（Executor:87-93 保留区域/类型/schema/候选）；`allowedToolNames==null` 兼容（Executor:70-71）；`full` 等价且不补发（Selector:274-280,384-387；RunLoop:515-530）；补发不重置 step/quota（RunLoop:446-454,467-475）；早退只写 `tool_route_json` 不改错误码（RunLoop:501-512）；生命周期字段仅 `pendingClarify != null` 写（RunLoop:577-586）。 |
| ⑤ 安全与边界 | 通过 | `git status` 中 agent 后端仅本变更清单文件；无 Agent Controller/DTO/SSE 事件/VO 改动，无 `AgentClarificationPolicy`/`AgentActionConfirmService`/业务 Service/ActionKind 改动；V4 仅 `ADD COLUMN ... TEXT NULL DEFAULT NULL AFTER context_json`、无索引、MySQL 5.7/8.0 兼容。边界说明：工作区另有 `course-scheduling-web/**` 与 `WorkbenchController/Service` 等改动，属并行变更 `workbench-single-screen-layout`，非本变更引入，未纳入评审。 |

## 问题清单（含修法）

### 🟡-1 轮次统计失败时写侧未写 `turnIndex=null`
- 位置：`AgentClarificationLoader.java:171-181`、`AgentRunWorker.java:75-81`、`AgentRunLoop.java:584`
- 问题：`countUserTurns` 内部吞掉所有异常并返回 1，Worker 的 `catch (RuntimeException)` 与 `userTurnIndex=0` 兜底永远不可达；SQL 失败时会向 `meta_json.clarification.turnIndex` 写入 1（对第 2 轮及以上是错误轮次），与详设 §5.2/§9 D15「计数异常 userTurnIndex 记为 null、completeText 写 turnIndex=null、下轮自动失效」不一致。测试 `AgentClarificationLoaderTest.java:310-312` 已锁定返回 1。
- 修法：保留公共 `countUserTurns`（≥1）兼容单测；新增供 Worker 使用、能标识失败的方法（如返回 `Integer`/`OptionalInt`，失败为 `null`/空），或让 Worker 调 `countUserTurnsOrThrow` 风格的透传方法；异常时 `ctx.userTurnIndex=0` → `completeText:584` 自然写 `null`。同步调整 `AgentClarificationLoaderTest.java:310-312`。

### 🟡-2 二阶段补发评估缺「下一步仍满足时限/工具调用预算」前置
- 位置：`AgentToolRouteSelector.java:390-400`、`AgentRunLoop.java:437-476`（调用点 `:279,376`）
- 问题：详设 §2.2/§4.4 要求补发仅在「下一步仍满足步数/时限/工具调用预算」时评估；`canExpand` 只校验 `nextStep <= maxSteps` 与补发次数，`maybeExpandAfterText/maybeExpandAfterReadResults` 未校验 `ctx.getToolCalls() < properties.getMaxToolCallsPerRun()`、deadline、cancel。触发 B 在工具调用预算已耗尽时仍会替换决策并进入下一轮模型调用（执行器随后才按 `AgentRunLoop.java:307-310` 终止，最终错误码与硬约束未被绕过，但与详设口径不符）。
- 修法：在两个 `maybeExpand*` 入口（或 `AgentRunLoop` 调用 `routeSelector` 前）增加 `LocalDateTime.now(clock).isBefore(ctx.getDeadline()) && ctx.getToolCalls() < properties.getMaxToolCallsPerRun()` 判定（cancel 已在循环头校验）；选择器保持纯函数。

### 🟡-3 详设 §2.2 冻结签名/原因码与实现不一致（功能等价，需对账）
- 位置：`AgentToolRouteSelector.java:201-204`、`:193`；对照 `design-detail.md:51,196`、`.sdd/.../waves.md:27`、`AgentToolRouteSelectorTest.java:257,271`、`AgentToolRoutingApiTest.java:282`
- 问题：① `expandAfterReadResults` 第 6 参实现为 `List<ToolOutcome> readOutcomes`，详设 §2.2 为 `List<ReadToolSignal> reads`（全库无 `ReadToolSignal` 类型；waves 冻结为 `List<ToolOutcome>`，但 `questions.md` Q10 未记录此裁决）。② 触发 A 的 `reason` 写 `EXPANSION_TEXT:<GROUP>`，详设 §2.2 示例为 `EXPANSION_TEXT_DENIAL:<GROUP>`；测试已按实现断言。
- 修法：在 `questions.md` 补记该签名与原因码裁决并回写 design-detail §2.2/Waves 冻结表；若坚持详设字面，则调整 `AgentToolRouteSelector.java:193` 前缀并同步两处测试断言。不阻断运行时语义。

### 🟢-1 `initial.groups` 是否应排除基础只读工具所在分组未明确
- 位置：`AgentToolRouteSelector.java:135-140`；对照 `design-detail.md:50,101-120`
- 说明：`groups` 由全部下发工具反推，admin 基础集跨 STUDENT/TEACHING/FINANCE，导致 admin 任意请求 `groups` 恒含三组；`isGroupCovered` 已正确排除基础工具不影响补发，但 `tool_route_json` 中 `groups` 难以区分「实际启用」与「因基础工具出现」。建议：要么在详设 §3.2 注明基础工具组计入，要么像 `topicGroups` 一样排除基础工具组；非安全问题。

### 🟢-2 `writeIntent` 查询词优先于组写词属实现细化，建议注记
- 位置：`AgentToolRouteSelector.java:349-351`；对照 `design-detail.md:172-174,408`
- 说明：命中查询词时仅 `commonWriteHit` 判 `EXPLICIT`，组写词（如「排课」「退费」）被忽略（如「查看排课」→`NONE`）。这比详设 §4.2/D7 字面更贴合 spec「纯查询不下发写工具」，属合理收紧；建议在详设 §4.2/D7 增加注记，避免后续被误判为回归缺陷。

## 已确认无问题的关键点

- 选择器只读 `forArea(area)`（`AgentToolRouteSelector.java:130,211,274,423`），顺序保持 `forArea` 名称序；`full` 由 `buildToolSpecs` 逐项映射，与 v1 等价（`AgentRunLoop.java:515-530`）；`full`/`explainOnly` 均不补发（Selector:384-387；RunLoop:279 仅 `!explainOnly`）。
- 触发器 A 仅 `calls.isEmpty() && hasText` 且非 explainOnly 时进入，追加 assistant 无 toolCalls 消息后 `continue`（`AgentRunLoop.java:273-284`）；触发器 B 仅全 READ_ONLY 成功时评估且不生成动作（`:373-378,479-495`）；两者均经下一轮循环头/配额预留/步数/时限检查。
- 成功路径 `stepCount` 与 `tool_route_json` 合并为一条 UPDATE（`AgentRunLoop.java:253-257`）；全部早退路径（配额、流中断、模型异常、null 响应、结算失败）均调用 `persistRouteOnEarlyExit`（`:199,210,222,228,234,243,248,501-512`），写库异常仅告警。
- Executor 守卫在 `registry.find` 之后、`auditService.begin`/`publishStarted` 之前返回 `TOOL_NOT_ALLOWED`，不建审计行、不执行 handler，后续 `assertAllowed`/schema/`assertReferenceAllowed` 顺序不变（`AgentToolCallExecutor.java:63-93`）；`GuideActionToolProvider:395`、`PrepareActionToolProvider:183` 未传 `allowedToolNames` 保持 null 兼容。
- Loader 六步：仅最近一条前序 ASSISTANT（`AgentClarificationLoader.java:183-194`）；`parse` 严格校验三字段与四类 topicGroup（`:124-130`、Codec:114-115）；TTL `age<0` 或 `getSeconds()>ttl`、等号有效（Loader:82-86）；轮次 `1<=gap<=maxTurns`、maxTurns=0 全失效（:88-92）；话题/指代复用 `detectGroups` 与 `REFERENCE_CUE`（:196-208；Selector:70-74,292-294）。
- 写侧生命周期：仅 `pendingClarify != null` 写三字段，`createdAt` 用注入 `Clock` 的东八区时间格式，`toBlock()` 仍只输出 sourceTool/queryFingerprint/candidates（`AgentRunLoop.java:577-598`；`AgentClarificationContext.java:41-43`；Codec:92-111）；无历史 `meta_json` 写/删路径。
- Journal 仅白名单字段 `version/truncated/calls[step,stage,mode,groups,toolNames,reason]`，`MAX_CALLS=16`、`MAX_JSON_CHARS=16000`、丢最早留最新、单条超限将 reason 置 `TRUNCATED`（`AgentToolRouteJournal.java:51-82,132-153`）。
- 配置绑定与校验：`AgentProperties.java:211-227` 4 字段默认值/范围与详设 §6/§9 D19 一致，位置在 `maxGuideLinks` 后、`promptVersion` 前，保留 `@ToString(exclude="apiKey")`；yml/env/docs 键名、默认值、回滚/迁移说明齐全且无真实值。
- V4 与草案 `openspec/changes/agent-v2-accuracy-orchestration/ddl/agent-tool-route.sql` 的 DDL 语句一致，仅头注释差异；可空 `TEXT`、`AFTER context_json`、无索引、不建外键、不清历史。
