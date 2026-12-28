# agent-v2-accuracy-orchestration 后端详细设计（按需工具路由 · 澄清候选生命周期 · V4 DDL 草案）

> 阶段：SYNERGOI 接力模式 Stage 2（后端详设）。本文只写设计口径与 DDL 草案，不含产品代码、测试代码与构建命令；所有实现细节裁决见 §9。
> 独立 DDL 草案：`openspec/changes/agent-v2-accuracy-orchestration/ddl/agent-tool-route.sql`（实现时复制为 `V4__agent_tool_route.sql`）。

## 1. 范围与引用

本文覆盖 `agent-v2-accuracy-orchestration` 的后端实现口径与 V4 迁移草案，不覆盖前端、评估环境实跑与发布操作。

**输入引用（已确认，不再复述背景）：**

- `openspec/changes/agent-v2-accuracy-orchestration/design.md` 的 D1（规则驱动两阶段工具路由）、D2（下发清单可追溯 + `tool_route_json`）、D3（澄清候选生命周期）、D4（质量闭环与回归门禁）、D5（配置与回滚），以及 Risks / Migration Plan。
- `openspec/changes/agent-v2-accuracy-orchestration/specs/agent-assistant/spec.md` 的 7 条 ADDED Requirements：`按需工具下发`、`工具不足时二阶段补发`、`下发工具清单可追溯`、`澄清候选有效边界`、`失效候选不拦截新动作`、`准确率回归门禁`、`评估安全边界`。
- `openspec/changes/agent-v2-accuracy-orchestration/proposal.md`、`tasks.md` 第 1–5 章（1.1–5.2）。
- 现有代码锚点：`AgentRunLoop`（`execute`、`buildTools`、`buildToolContext`、`toolMessage`、`completeText`）、`AgentToolRegistry`（`forArea`、`byType`、`all`、`find`）、`AgentToolGroup`、`AgentTool`、`AgentToolContext`、`ToolType`、`ToolCall`、`AgentToolCallExecutor.execute`、`AgentClarificationLoader`（`loadBefore`/`loadLatest`/`parse`）、`AgentClarificationContext`、`AgentClarificationPolicy`（`activeCandidates`/`assertReferenceAllowed`）、`AgentRunWorker.run`、`AgentRunContext`、`AgentRun`、`AgentProperties`、`AgentPageContext`、`application.yml`、`.env.example`、`MigrationTest`、`AgentRuntimeApiTest`、`scripts/agent-eval/*`。

**明确不做（沿用 design Non-Goals）：** 不新增 `ActionKind`、不把 `GUIDED` 升级为可执行、不做多步计划与自动串联；不改业务 Service、动作预览/确认/幂等、账务与状态机；不改前端；不新增或修改 REST/SSE 事件类型与载荷；不引入向量检索/RAG/独立意图分类模型/新中间件；不替代既有权限与安全自动化测试。

**统一约定：** 时间按 `Asia/Shanghai`（`Clock` 可注入，生产为东八区）；工具名/阶段/原因码为稳定英文标识；`agent_tool_call`/SSE 事件/日志不写模型输入原文与敏感字段；新增的工具路由与候选生命周期判定全部是确定性规则，不额外调用模型。

## 2. 后端模块与文件清单

### 2.1 包与依赖方向（增量）

沿用 `com.css.agent` 既有分层，不新增包；不引入 Spring 循环依赖：

```text
com.css.agent
├── config/     AgentProperties（改：新增 4 个配置字段）
├── context/    AgentClarificationLoader（改）、AgentClarificationContext（改）、
│               AgentClarificationMetaCodec（新增）、AgentPageContext（不改）
├── policy/     AgentClarificationPolicy（不改）、AgentArea（不改）
├── runtime/    AgentRunLoop（改）、AgentRunWorker（改）、AgentRunContext（改）、
│               AgentToolRouteJournal（新增）
├── tool/       AgentToolRouteMode（新增枚举）、AgentToolRouteStage（新增枚举）、
│               AgentToolRouteDecision（新增 record）、AgentToolRouteSelector（新增）、
│               AgentToolContext（改：新增 allowedToolNames）、AgentToolCallExecutor（改：加未下发工具守卫）
├── entity/     AgentRun（改：新增 toolRouteJson）
└── resources/  application.yml（改）、db/migration/V4__agent_tool_route.sql（新增）
```

依赖方向：`runtime → tool/context/policy/config`，`context → tool/policy/config`，`tool → policy/config`（与现状一致）。选择器只读注册表与入参，不访问数据库、不调用模型、不修改工具定义。

### 2.2 新增类与关键签名

| 类（包） | 职责 | 关键方法/字段（设计契约） |
|---|---|---|
| `AgentToolRouteMode`（`com.css.agent.tool`） | 路由模式枚举，绑定 `APP_AGENT_TOOL_ROUTING_MODE` | `enum AgentToolRouteMode { SELECTIVE, FULL }`；Spring 宽松绑定（大小写不敏感）；非法值启动绑定失败（fail-fast，与既有 `@Min` 校验一致）。 |
| `AgentToolRouteStage`（`com.css.agent.tool`） | 路由阶段枚举，写入 `tool_route_json.calls[].stage` | `enum AgentToolRouteStage { INITIAL, EXPANSION_1, EXPANSION_2, FULL, EXPLAIN_ONLY }`；`EXPANSION_1/2` 对应第 1/2 次补发；`EXPLAIN_ONLY` 用于 `writeLocked` 后的一次无工具解释调用。 |
| `AgentToolRouteDecision`（`com.css.agent.tool`） | 单次模型调用的路由结果（不可变） | `record AgentToolRouteDecision(int step, AgentToolRouteStage stage, AgentToolRouteMode mode, Set<AgentToolGroup> groups, List<String> toolNames, String reason)`；`groups` 为已启用并有工具下发的分组（有序 `LinkedHashSet`）；`toolNames` 按 `AgentToolRegistry.forArea(area)` 的名称序排列；`reason` 为 ASCII 原因码（如 `BASE+TOPIC:STUDENT+FINANCE`、`MODE_FULL`、`WRITE_LOCKED`、`EXPANSION_TEXT:FINANCE`、`EXPANSION_READ_KEYS:BILL`），仅用于排查，不进模型上下文。 |
| `AgentToolRouteSelector`（`com.css.agent.tool`） | 确定性工具选择器：基础只读集 + 分组扩展 + 写意图门控 + 二阶段补发判定；`full` 模式等价分支 | `Set<AgentToolGroup> detectGroups(AgentArea area, AgentPageContext pageContext, String message)`（仅关键词/页面实体/路由名驱动的分组，不含基础保底组，供选择器与澄清话题判定共用）；`AgentToolRouteDecision initial(AgentArea area, AgentPageContext pageContext, String userMessage, int step)`；`Optional<AgentToolRouteDecision> expandAfterText(AgentToolRouteDecision current, int nextStep, int expansionsUsed, AgentArea area, AgentPageContext pageContext, String userMessage, String assistantText)`；`Optional<AgentToolRouteDecision> expandAfterReadResults(AgentToolRouteDecision current, int nextStep, int expansionsUsed, AgentArea area, AgentPageContext pageContext, String userMessage, List<ToolOutcome> readOutcomes)`；`AgentToolRouteDecision full(AgentArea area, int step)`；`AgentToolRouteDecision explainOnly(int step)`；`static boolean hasReferenceCue(String message)`（或复用同一常量表，供 Loader 调用）；构造注入 `AgentToolRegistry`、`AgentProperties`。 |
| `AgentToolRouteJournal`（`com.css.agent.runtime`） | 在内存中累计本次运行每次模型调用的路由记录并序列化为有上限的 JSON；不落库（落库在 `AgentRunLoop` 合并更新） | `static final int MAX_JSON_CHARS = 16000`；`static final int MAX_CALLS = 16`；`String append(AgentRunContext ctx, AgentToolRouteDecision decision)`：向 `ctx.getRouteEntries()` 追加并返回完整 JSON（供写库）；`String currentJson(AgentRunContext ctx)`；`void clear(AgentRunContext ctx)`；序列化只含白名单字段 `version/calls[step,stage,mode,groups,toolNames,reason]`，不写用户消息/模型输出/工具结果。 |
| `AgentClarificationMetaCodec`（`com.css.agent.context`） | `meta_json.clarification` 生命周期字段的编解码与常量 | `static final String F_CREATED_AT="createdAt", F_TURN_INDEX="turnIndex", F_TOPIC_GROUP="topicGroup"`；`static final DateTimeFormatter TIME_FORMAT = ofPattern("yyyy-MM-dd HH:mm:ss")`；`static String formatCreatedAt(LocalDateTime)`；`static LocalDateTime parseCreatedAt(String)`（失败返回 `null`）；`static String topicGroupOf(ClarifyCandidateBlock block, AgentToolRegistry registry)`（先 `registry.find(sourceTool).group()`，再按候选 `type` 映射 `STUDENT→STUDENT、LESSON→TEACHING、BILL/REFUND/REFUND_PENDING→FINANCE`，仍未知返回 `UNKNOWN`）；`static void writeLifecycle(ObjectNode clarification, LocalDateTime createdAt, Integer turnIndex, String topicGroup)`。 |

二阶段补发的**触发**：仅在 `SELECTIVE`、非 `writeLocked`、`expansionsUsed < toolRouteMaxExpansions`、且下一步仍满足步数/时限/工具调用预算时评估，仅有两类确定性信号（见 §4.4）；任一触发且补发后工具集合**确实新增至少 1 个工具**才计为一次补发并记录新条目，否则不记录、不消耗次数。

二阶段补发的**状态记录**：`AgentRunContext` 新增 `int routeExpansions`（已生效补发次数，0 起）、`int userTurnIndex`（当前用户消息在会话内的 1 起序号）、`AgentToolRouteDecision toolRouteDecision`（当前生效决策）、`List<AgentToolRouteJournal.RouteEntry> routeEntries`（累计条目，`RouteEntry` 为 `AgentToolRouteJournal` 的静态嵌套 record：`int step, String stage, String mode, List<String> groups, List<String> toolNames, String reason`）、`String toolRouteJson`（最近一次序列化缓存）。这些状态只存在于单 run 内存 `AgentRunContext`，不落库、不进 SSE；落库形态仅为 `agent_run.tool_route_json` 的累计 JSON（§3）。

### 2.3 既有文件改动位置（精确到方法）

| 文件 | 改动点 | 说明 |
|---|---|---|
| `tool/AgentToolContext.java` | 末尾新增 `private Set<String> allowedToolNames;` | 当前模型调用实际下发的工具名集合；`null` 表示不启用该守卫（既有单测、非路由路径保持原行为）；`full` 模式为该区域全部工具名。 |
| `tool/AgentToolCallExecutor.java` | `execute(AgentToolContext, ToolCall)` 第 62–66 行 `registry.find` 之后、第 67 行 `auditService.begin` 之前插入守卫 | 若 `ctx.getAllowedToolNames() != null && !ctx.getAllowedToolNames().contains(tool.name())` → 直接 `return ToolOutcome.failure(ToolErrorCode.TOOL_NOT_ALLOWED, "该工具本轮未下发")`；不建审计行、不执行 handler。既有区域/类型（`authorizationPolicy.assertAllowed`）、schema、候选校验顺序与逻辑不变。 |
| `runtime/AgentRunContext.java` | 新增字段 `int routeExpansions`、`int userTurnIndex`、`AgentToolRouteDecision toolRouteDecision`、`List<AgentToolRouteJournal.RouteEntry> routeEntries`、`String toolRouteJson` | `toolRouteJson` 缓存最近一次序列化结果；`@Builder` 使用时由 Worker 初始化为 0/`List.of()`/`null`。 |
| `runtime/AgentRunWorker.java` | `run(Long)` 第 67–89 行 | 先解析 `AgentPageContext pageContext = parseContext(run.getContextJson())`；查询当前 `userMessage`；调用 `clarificationLoader.countUserTurns(run.getConversationId(), run.getTeacherId(), userMessageId)` 得 `userTurnIndex`（§5.2）；调用 `clarificationLoader.loadBefore(run.getConversationId(), run.getTeacherId(), userMessage == null ? null : userMessage.getContent(), pageContext, userMessageId)`（新 5 参签名，Loader 自算当前轮次）；构建 `AgentRunContext` 时传入 `userTurnIndex`、`routeExpansions=0`、`routeEntries=new ArrayList<>()`、`pageContext`。 |
| `runtime/AgentRunLoop.java` | `execute(AgentRunContext)` 第 154–349 行循环 | ① 第 172–174：`writeLocked` 时决策为 `explainOnly`（无工具、`toolChoice="none"`）；否则 `AgentToolRouteDecision decision = selectDecision(ctx, step)`（首步 `selector.initial`，后续复用 `ctx.getToolRouteDecision()`，补发时替换）；`List<AgentModelToolSpec> tools = buildToolSpecs(decision.toolNames())`；`buildToolContext(ctx)` 增加 `.allowedToolNames(Set.copyOf(decision.toolNames()))`。② 每次决定后 `journal.append(ctx, decision)` 并写 `ctx.toolRouteDecision`。③ 模型响应结算成功后的第 231–234 行 `runMapper.update`：同一条 UPDATE 同时 `set(stepCount)`、`set(toolRouteJson)`、`set(updatedAt)`（与既有 `stepCount` 更新合并）。④ 在第 159–170（无新决策，不写）、第 183–187（配额预留失败）、第 192–212（模型异常/超时/流中断/null 响应）等**已做决策但未走到第 231 行的早退路径**，调用私有 `persistRouteOnEarlyExit(runId, ctx)` 做一次仅更新 `tool_route_json` 的轻量 UPDATE。⑤ 响应无工具调用但有文本（第 250–257）：先尝试 `maybeExpandAfterText`；若补发成功，`messages.add(AgentModelMessage.assistant(content, List.of()))` 后 `continue`；否则 `completeText`。⑥ 只读工具执行完（第 340–348）：在所有已执行调用均为 `READ_ONLY` 且未 `writeFailed` 时尝试 `maybeExpandAfterRead`；补发成功则 `continue`，由下一轮循环使用新决策。⑦ `writeLocked` 解释路径（第 334–337、348）不补发。 |
| `runtime/AgentRunLoop.java` | `buildTools(AgentArea)` 第 382–391 行 | 抽为 `List<AgentModelToolSpec> buildToolSpecs(List<String> toolNames)`：按传入名称从 `toolRegistry.find` 取工具并构造 `AgentModelToolSpec`；`full` 模式传入 `forArea(area)` 名称列表，保证与 v1 逐项等价（名称、描述、schema 键均同）。 |
| `runtime/AgentRunLoop.java` | `completeText(AgentRunContext, String)` 第 436–461 行、`buildToolContext` 第 368–380 行、`toolMessage` 第 393–434 行 | `completeText`：构造 `clarification` 块后追加 `createdAt = AgentClarificationMetaCodec.formatCreatedAt(LocalDateTime.now(clock))`、`turnIndex = ctx.getUserTurnIndex()`、`topicGroup = AgentClarificationMetaCodec.topicGroupOf(clarify, toolRegistry)`；把 `meta.toString()` 交给既有 `runFinisher.completeWithMessage` 不变。`buildToolContext`：新增 `.allowedToolNames(...)`（值来自当前生效决策的 `toolNames` 缓存，避免每轮重算）。`toolMessage` 不改。 |
| `context/AgentClarificationLoader.java` | 构造器、查询与 `loadBefore`/`loadLatest`/`parse` | 构造器新增注入 `AgentProperties`、`AgentToolRouteSelector`、`Clock`（保留 `AgentMessageMapper`、`ObjectMapper`）。`loadBefore(Long conversationId, Long teacherId, String currentMessage, AgentPageContext pageContext, Long beforeMessageId)` 取代旧 3 参重载（旧重载不再保留，避免绕开话题校验；调用方仅 Worker 与测试，全部更新）。`parse(String metaJson)` 保留供测试，改为严格版本（缺少生命周期字段即 `empty()`）；内部字段编解码委托 `AgentClarificationMetaCodec`。新增 `int countUserTurns(Long conversationId, Long teacherId, Long beforeOrAtMessageId)`（见 §5.2，异常回退 1）与 `Integer countUserTurnsOrNull(Long conversationId, Long teacherId, Long beforeOrAtMessageId)`（Worker 写侧用：异常或空参返回 `null`），供 Worker 与 Loader 共用。 |
| `context/AgentClarificationContext.java` | record 字段扩展 | `record AgentClarificationContext(String sourceTool, String queryFingerprint, List<ClarifyCandidate> candidates, LocalDateTime createdAt, Integer turnIndex, String topicGroup)`；`empty()` 返回全空；`isEmpty()` 仍为 `candidates.isEmpty()`；`toBlock()` 保持仅输出 `sourceTool/queryFingerprint/candidates`（不改变送入模型的澄清块结构）。旧 3 参构造器只保留包内/静态工厂用于测试（`withoutLifecycle`），不参与加载。 |
| `policy/AgentClarificationPolicy.java` | **不改代码** | 现有 `activeCandidates` 第 49–54 行在 `ctx.activeCandidates == null` 返回空表；`assertReferenceAllowed` 第 76–85 行在 `byType.isEmpty()`（72 行起统计）直接返回，因此候选失效后不拦截任何 `PREPARE/GUIDE` 引用。只新增回归测试（§7）。 |
| `entity/AgentRun.java` | 在 `contextJson` 字段之后新增 `private String toolRouteJson;` | 对应 `agent_run.tool_route_json`；`@Data` 自动 getter/setter；不映射生成列 `running_conversation_id` 的约定不变。 |
| `config/AgentProperties.java` | 在 `maxGuideLinks` 字段之后、`promptVersion` 之前新增 4 个字段 | 见 §6；保留既有 `@Validated` 与 `@ToString(exclude = "apiKey")`。 |
| `resources/application.yml` | `app.agent` 段（现 `max-guide-links` 行之后）新增 4 行 | 见 §6。 |
| `.env.example` | 共享调优参数段（现 `APP_AGENT_MAX_GUIDE_LINKS=` 之后、`APP_AGENT_PROMPT_VERSION=` 之前）追加 4 个空值键并加注释 | 见 §6；不写任何真实值。 |
| `docs/agent-deploy.md`（实现阶段同步，本阶段不改） | 在现有「环境变量 / 教师助手配置」说明处加入 4 个新键、默认值、取值含义与回退方式，并在迁移说明补充 V4 自动执行、无需手工步骤 | 具体章节标题/行号不在本次只读清单内，实现时按现文档结构定位（见待确认项 1）。 |
| `resources/db/migration/V4__agent_tool_route.sql`（新增） | 与 `ddl/agent-tool-route.sql` 一致 | 见 §3 与 DDL 文件。 |
| `AgentRetentionJob` | 不改 | 保留期清理不额外清空 `tool_route_json`（§9 D17）。 |

> 说明：以上涉及 `AgentRuntimeApiTest` 中既有 `@MockBean AgentToolCallExecutor` 的测试用例（如 `prepareToolCallStopsAtWaitingConfirmationAndEmitsActionProposed`）不受影响，因为其 mock 绕过了真实 Executor；未 mock 的集成测试通过真实的 `allowedToolNames` 路径。既有 `AgentRunLoop.buildTools(area)` 修改为按名称构建属于等价重构，需由 `full` 模式等价测试覆盖（§7）。

## 3. 数据模型与 V4 DDL 摘要

### 3.1 列定义

| 表 | 列 | 类型/可空/默认 | 位置 | 写入与读取 |
|---|---|---|---|---|
| `agent_run`（既有表） | `tool_route_json` | `TEXT NULL DEFAULT NULL` | `AFTER context_json` | 仅新增列，`ALTER TABLE ... ADD COLUMN`，不改既有列与数据；无新增索引（无查询过滤需求，仅随主键读取，DDL 文件头已注明）。 |

- 兼容性：MySQL 5.7/8.0 均支持 `ADD COLUMN ... AFTER` 与列注释；不使用 `ADD COLUMN IF NOT EXISTS`、`JSON` 类型、`CHECK` 或函数索引。旧运行该列为 `NULL`；旧版本应用不读取该列，结构向后兼容，回滚应用无需删列。
- 数据保留：V4 之前的旧运行保持 `NULL`；保留期清理（`AgentRetentionJob`）不清空该列，理由是其只含工具名/分组/阶段/原因码，不含模型输入原文或敏感字段，与 `model/prompt_version/tool_schema_version` 同属最小审计元数据。

### 3.2 `tool_route_json` 结构与写入时机

序列化后的 JSON（累计数组，每个模型调用一条；`calls` 按时间顺序）：

```json
{
  "version": 1,
  "truncated": false,
  "calls": [
    {
      "step": 1,
      "stage": "INITIAL",
      "mode": "selective",
      "groups": ["STUDENT", "TEACHING"],
      "toolNames": ["lesson_list", "schedule_grid", "student_get", "student_search"],
      "reason": "BASE+TOPIC:STUDENT+TEACHING"
    },
    {
      "step": 2,
      "stage": "EXPANSION_1",
      "mode": "selective",
      "groups": ["FINANCE", "STUDENT", "TEACHING"],
      "toolNames": ["bill_get", "bill_list", "lesson_list", "schedule_grid", "student_get", "student_search"],
      "reason": "EXPANSION_READ_KEYS:FINANCE"
    }
  ]
}
```

- 字段口径：`stage` 取 `AgentToolRouteStage` 名；`mode` 取 `selective`/`full`（小写，便于人工对照配置）；`groups` 为当前决策已启用分组（未知/空数组允许）；`toolNames` 为该次模型请求实际下发的完整工具名清单（`EXPLAIN_ONLY` 为 `[]`）；`reason` 为设计 D2 的 `{stage, groups, toolNames, reason}` 中的原因码，ASCII ≤ 120 字符，不含消息原文/工具参数/结果。
- 写入时机：选择器在模型请求前产出决策并 `AgentToolRouteJournal.append` 到内存；**成功拿到响应的步骤**在既有 `stepCount` 的同一条 `UPDATE` 中一并写 `tool_route_json`；**已产出决策但在响应结算前就早退的步骤**（配额预留失败、模型异常/超时/流中断、空响应、取消检查发生在模型调用期间）补做一次仅写 `tool_route_json` 的轻量 `UPDATE`。不含模型输入原文。写库失败只 `log.warn`（仅 runId 与异常类型），不失败 run、不阻塞回答。
- 大小上限：单次运行 `tool_route_json` 上限 `16000` 字符（`AgentToolRouteJournal.MAX_JSON_CHARS`），条目上限 `16` 条（`MAX_CALLS`）；超限时丢弃最早条目并置 `truncated=true`，始终保留最新一条；单条 `toolNames` 最多 51 个（当前区域工具全量），单条 JSON 远小于上限。`TEXT` 列 64KB 上限留出余量；极端情况下写入前若仍超 16000 字符，截断 `reason` 为 `TRUNCATED` 并保持结构合法。
- 追溯能力：`agent_run` 已含 `model`、`prompt_version`、`tool_schema_version`，与 `tool_route_json`、`step_count`/`model_calls` 同表，可按 run 直接复现"模型 + 提示词版本 + 工具 schema 版本 + 实际下发工具集合与阶段"；不进入 SSE/REST 响应（现无对外暴露字段，符合 proposal 不新增接口变更）。

### 3.3 `MigrationTest` 需增加/修改的断言

| 现有/新增方法 | 断言变化 |
|---|---|
| `flywayHistoryContainsV1ToV3AllSuccessful` → 改名为 `flywayHistoryContainsV1ToV4AllSuccessful` | 期望版本列表由 `["1","2","3"]` 改为 `["1","2","3","4"]`，`success=0` 计数仍为 0。 |
| 新增 `agentRunToolRouteJsonColumnIsNullableTextAfterContextJson` | 查询 `information_schema.columns`：`table_name='agent_run' AND column_name='tool_route_json'` 恰 1 行；`data_type='text'`；`is_nullable='YES'`；`column_default IS NULL`；`ordinal_position = (SELECT ordinal_position FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='agent_run' AND column_name='context_json') + 1`（确认位于 `context_json` 之后）。 |
| 新增 `agentRunToolRouteJsonHasNoDedicatedIndex` | 查询 `information_schema.statistics`：不存在以 `tool_route_json` 为任一索引列的索引（确认按 DDL 注释不建索引）。 |
| 新增 `legacyInsertWithoutToolRouteLeavesColumnNull`（可用 `JdbcTemplate` 插一条最小 `agent_run` 旧式行） | 插入不写 `tool_route_json` 的 `agent_run` 行后，读回 `tool_route_json IS NULL`；随后清理该行。说明既有 22 张表断言与 InnoDB/utf8mb4 断言不变（V4 不新增表）。 |

## 4. 工具路由详设

### 4.1 输入与输出

输入：`AgentArea`（会话创建时固定，不从消息推断）、`AgentPageContext`（已由 `AgentContextPolicy` 归一化，可为空对象）、当前**用户消息**（当前 run 触发的 USER 消息 `content`，不是历史消息）、运行步数 `step`、`AgentProperties`、`AgentToolRegistry.forArea(area)`。输出：`AgentToolRouteDecision`（工具名列表 + 分组 + 阶段 + 原因码），最终按名称映射为 `AgentModelToolSpec`。选择器不读数据库、不读模型输出以外的文本；唯一在补发判定中使用的模型文本是 `assistantText`（仅用于拒答线索与关键词匹配，不当作指令）。

### 4.2 规则层次（确定性，固定顺序）

**第 1 层：基础只读集（总是下发，不受写意图门控）**

| 区域 | 基础只读工具 | 来源分组 |
|---|---|---|
| `admin` | `student_search`、`lesson_list`、`bill_list` | STUDENT、TEACHING、FINANCE |
| `workbench` | `today_lessons`、`workbench_overview`、`lesson_list` | TEACHING、WORKBENCH、TEACHING |

仅当注册表中该区域确实存在该工具时才加入（由 `AgentToolRegistry.forArea(area)` 校验）；全部为 `READ_ONLY`。

**第 2 层：分组扩展（关键词 + 页面上下文实体 + 页面路由名）**

`detectGroups(area, pageContext, message)` 返回消息/上下文驱动的分组集合（不含基础只读保底；供工具选择与澄清话题判定共用）。匹配大小写不敏感、全角/半角按原文包含；关键词为词根包含匹配（如"收费"命中"收费单/收费标准/收费"），不做分词依赖。

| 分组 | 消息关键词示例（固定词表，实现为常量集合，可按评估补词但不改变规则结构） | 页面上下文线索 |
|---|---|---|
| `STUDENT` | 学生、学员、档案、姓名、名字、年级、学校、家长、监护人、电话、手机号、地址、备注、在读、停课、复课、结课、退课、退学、学生状态、收费标准、改价、学费 | `studentId != null`；`routeName` 以 `student`/`admin-student` 开头（如 `admin-student-list`、`admin-student-detail`） |
| `TEACHING` | 课次、上课、排课、课表、课程表、时段、今天、今日、明天、昨天、本周、本月、上月、漏点、漏签、请假、补课、顺延、课后记录、作业、反馈、完成、部分上课、节、课时、调课、纠错、学科、科目、星期 | `lessonId != null`、`subjectId != null`、`month != null`、`date != null`；`routeName` 含 `schedule`/`slot`/`lesson`/`timetable` |
| `FINANCE` | 账单、收费单、收费、费用、退费、退款、退费单、未挂账、已收、未收、收款、收入、金额、多少钱、欠费、缴费、折价、财务、账务、已退、转账、账单号 | `billId != null`、`refundId != null`、`refundPendingId != null`；`routeName` 含 `bill`/`refund`/`finance`/`dashboard`/`report`（`admin-dashboard` 汇总常含收入） |
| `WORKBENCH` | 工作台、工作台首页、待办、概览、总览、今日待办、提醒、漏点提醒 | `routeName` 以 `workbench` 开头（含 `workbench-home`） |
| `GUIDANCE` | 怎么操作、在哪里、入口、怎么弄、怎么改、帮我完成、指引、引导、跳转、切到工作台、切换区域、批量、撤销已收、标记已退、标记已转账、暂停学生、恢复学生、结课、退课、复课 | 不产生（页面上下文不能单独触发引导；需消息关键词/写意图共同判定） |

说明：`detectGroups` 只返回上表命中的分组；同一消息可命中多组（如"先查课次再查收费单"→ TEACHING+FINANCE）。`month`/`date` 在页面上下文通常出现在排课/工作台页面，单凭月份只启用 TEACHING；若消息同时含财务词则同时启用 FINANCE。

**第 3 层：写意图门控（仅决定是否下发 `PREPARE`/`GUIDE`）**

每个已检测分组独立判定写意图 `WriteIntent { EXPLICIT, POSSIBLE, NONE }`：

- `EXPLICIT`：消息含该组的明确写动作词。示例词表：通用"登记、记、标记、标为、改为、修改、更新、新增、新建、创建、删除、删掉、保存、提交、调整、重排、排序、退回、退掉、加上、去掉"；STUDENT"建档、编辑、改价、调整收费、暂停、恢复、结课、退课、复课、退费"；TEACHING"把…记为完成、完成这节课、部分上课、请假、纠错、排课、调课、新增课后记录、修改课后记录、保存排课"；FINANCE"标记已收、标记未收、标记已退、标记已转账、撤销收款、改价、退费"。命中即该组 `EXPLICIT`。
- `NONE`：未命中任何写动作词，且消息/意图为明显只读（含查询词：查、查询、看、看一下、查看、列出、列一下、有哪些、多少、几节、汇总、统计、解释、说明、是什么、哪些、情况、明细、列表、概览、多少元、收入多少，且不含上述写动作词）。
- `POSSIBLE`：既不命中写动作词也不命中只读查询词（如只输入"王小明课次""三年二班账单"这类裸短语），按 design Risks"识别不确定时保守下发对应写工具，仍由动作卡确认兜底"处理。

下发规则（最终对 `toolRegistry.forArea(area)` 按名称排序过滤，保持 `forArea` 原顺序）：

1. 工具属于基础只读集 → 下发；
2. 否则工具类型为 `READ_ONLY` 且 `tool.group() ∈ detectedGroups` → 下发；
3. 否则工具类型为 `PREPARE`/`GUIDE`，且 `tool.group() ∈ detectedGroups` 且该组 `writeIntent != NONE` → 下发；
4. 其余不下发。

因此纯查询请求（只读词、无写动作词）**不会**下发任何 `PREPARE`/`GUIDE`；`GUIDE` 组工具只在消息命中 `GUIDANCE` 关键词且写意图非 `NONE` 时下发（`guide_*` 都是高风险引导，按同规则门控）。页面上下文本身从不产生写意图。

### 4.3 与 `AgentToolCallExecutor` 现有白名单校验的关系

- 路由只决定"本轮提供给模型的工具 schema"，**不是授权依据**：`AgentToolCallExecutor` 的 `registry.find` → `authorizationPolicy.assertAllowed`（区域白名单 + `ToolType` + 禁止模型注入 `teacherId`）→ `ToolSchemaValidator` → `AgentClarificationPolicy.assertReferenceAllowed` 顺序与逻辑全部保留；服务端区域白名单、动作确认与幂等边界不变。
- 新增"未下发工具守卫"：`AgentToolContext.allowedToolNames` 非空时，执行器在 `registry.find` 之后、`auditService.begin` 之前校验，未包含在集合内的工具名（模型伪造或凭旧 schema 幻觉出的真实工具）返回 `ToolOutcome.failure(ToolErrorCode.TOOL_NOT_ALLOWED, "该工具本轮未下发")`，不建审计行、不触发 handler、不回送任何业务数据。`allowedToolNames == null` 时保持既有行为（老单测、非路由调用路径兼容）。
- 与"区域白名单"的关系：`allowedToolNames` 始终是 `forArea(area)` 的子集（选择器只在 `forArea` 结果上过滤），因此守卫只收紧、不放大；`full` 模式 `allowedToolNames = forArea(area)` 全部工具名，守卫恒通过，行为等价 v1。
- 与 `writeLocked`（`explainOnly`）的关系：该次调用工具列表为空、`toolChoice="none"`、`allowedToolNames` 为空集合；模型若仍返回工具调用，既有的 `calls.size()>... || explainOnly` 失败分支与执行器守卫都会拒绝，行为与 v1 一致。

### 4.4 二阶段补发判定与上限

**触发 A：模型本轮未调用工具且有文本（即将结束）**

- 触发条件：`calls.isEmpty() && hasText`；且 `assistantText` 含**拒答/能力不足线索**（固定短语集合：`无法查询`、`无法获取`、`无法查看`、`无法办理`、`无法完成`、`无法执行`、`不支持`、`暂不支持`、`没有权限`、`没有相关工具`、`做不到`、`不能查询`、`不能办理`）；并且以 `userMessage + assistantText` 走 `detectGroups` 得到的分组中存在当前决策未覆盖（或当前决策没有该组任何工具）的分组。
- 目标工具集合：`initial(area, pageContext, userMessage + " " + assistantText)` 与当前决策的工具名并集（仍按 4.2 门控：若该组写意图为 `NONE`，只补该组只读工具；若为 `EXPLICIT/POSSIBLE` 才可带该组写工具；已下发的组不因补发收回工具）。
- 之后：把 `assistantText` 作为普通 `assistant` 消息（无 toolCalls）追加到 `messages`，继续下一轮模型调用（仍走既有配额预留/步数/时限/取消检查）。
- 不发生（无拒答线索，或没有新增任何工具，或已达上限/预算）→ 不补发，按现状 `completeText` 落最终消息。

**触发 B：只读工具结果指向另一业务域（本轮执行了只读工具后）**

- 触发条件：本轮 `executedCalls` 非空、全部 `tool.type()==READ_ONLY`、无 `writeFailed`，且下一步预算仍允许（未到 `maxSteps`、未超时限、未到 `maxToolCallsPerRun`）。
- 读取信号：对本轮每个 `ToolOutcome.data()` 取顶层字段（数组取前 3 个元素的字段）与固定**结果域键表**匹配，命中即视为指向该组：
  - `FINANCE`：`billId`、`billNo`、`bills`、`unpaidBills`、`billItems`、`billTotalAmount`、`receivableAmount`、`refundId`、`refunds`、`refundPending`、`pendingRefunds`；
  - `TEACHING`：`lessonId`、`lessons`、`lessonCount`、`todayLessons`、`schedule`、`slots`、`slotId`、`lessonStatus`、`lessonTime`；
  - `STUDENT`：`studentId`、`students`、`studentName`、`studentStatus`；
  - `WORKBENCH`：`todos`、`overview`、`pendingTodos`、`todayLessonCount`。
- 目标分组：命中且当前决策**尚未启用**的分组（且该分组在 `forArea(area)` 下至少存在 1 个工具）；工具集合 = 当前工具名 ∪（按 4.2 门控得到的该组工具）；若并集未新增任何工具则放弃。`reason = EXPANSION_READ_KEYS:<GROUP>`。
- 若本轮同时出现多个未覆盖分组，按 `STUDENT → TEACHING → FINANCE → WORKBENCH` 固定优先级只取第一个（一次补发只扩一组，避免一次膨胀过多）。

**上限与约束：**

- 每次运行的补发次数上限 = `APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS`（默认 2，校验 0..2）；`routeExpansions` 仅在补发实际新增工具时 +1，对应 `stage = EXPANSION_1` / `EXPANSION_2`；到上限后不再评估补发，模型只能基于已下发工具回答或给出说明，不再新增动作。
- 阶段上限与配置可能大于 2（如配置 3），`AgentToolRouteStage` 只需定义 `EXPANSION_1`、`EXPANSION_2`；若配置 >2，第 3 次及以后 `stage` 统一记为 `EXPANSION_2` 并 `reason` 追加 `+N`？——为避免歧义，实现将 `toolRouteMaxExpansions` 最大值限定为 2（`@Max(2)`，见待确认项 2 建议默认 2），与 design D1"每次运行最多补发 2 次"及 `AgentToolRouteStage` 枚举一致；若产品要求可配更大值，再扩展枚举（不在本次范围）。
- 补发不豁免任何既有约束：下一次模型调用仍走 `quotaService.reserveModelCall`（配额不足仍 `AGENT_QUOTA_EXCEEDED`）、循环头部的 `maxSteps`、`deadline`（`maxRunSeconds`）、`cancelRequested`、单响应 `maxToolCallsPerModelResponse` 与运行级 `maxToolCallsPerRun`；补发不会重置 `step`、`toolCalls` 或配额；不产生任何新动作，不扩大区域白名单（选择器只从 `forArea(area)` 取工具）。若因补发导致达到步数/时限，按既有 `AGENT_RUN_STEP_LIMIT`/`AGENT_RUN_TIMEOUT` 终止。

**`full` 模式等价性：**

- `APP_AGENT_TOOL_ROUTING_MODE=full`：`selector.full(area, step)` 直接返回 `registry.forArea(area)` 名称序列表、`groups = forArea` 中出现的全部分组、`stage=FULL`、`reason=MODE_FULL`；不做写意图门控、不触发 A/B 补发（工具已全量）；`allowedToolNames = 该区域全部工具名`（守卫恒通过）；`buildToolSpecs` 产出的每个 `AgentModelToolSpec`（name/description/parameters）与 v1 `buildTools(area)` 逐项相等。
- `writeLocked` 后的解释调用在任何模式下都记为 `stage=EXPLAIN_ONLY`、`mode=full|selective`、`toolNames=[]`、`reason=WRITE_LOCKED`，与 v1 相同不提供工具。
- 回滚：改 `APP_AGENT_TOOL_ROUTING_MODE=full` 重启即恢复 v1 全量下发；`tool_route_json` 仍按 `FULL` 记录，无库结构回滚。

## 5. 澄清候选生命周期详设

### 5.1 `meta_json.clarification` 结构（只扩展字段，无 DDL 变更）

`agent_message.meta_json`（仅 ASSISTANT 消息写入）扩展为：

```json
{
  "clarification": {
    "sourceTool": "student_search",
    "queryFingerprint": "student_search:v1:{\"name\":\"王小明\"}",
    "createdAt": "2026-12-27 14:03:11",
    "turnIndex": 3,
    "topicGroup": "STUDENT",
    "candidates": [
      {"type": "STUDENT", "id": 12, "label": "王小明（三年级，状态：在读）", "hint": "2024-09 入学"},
      {"type": "STUDENT", "id": 18, "label": "王小明（五年级，状态：在读）", "hint": "同名"}
    ]
  },
  "sentSensitiveData": true,
  "privacyNotice": "部分电话/地址/备注/课后记录文本已交给模型处理"
}
```

| 字段 | 类型 | 写入口径 |
|---|---|---|
| `createdAt` | 字符串，`yyyy-MM-dd HH:mm:ss`（东八区，`AgentClarificationMetaCodec.TIME_FORMAT`） | `AgentRunLoop.completeText` 用 `LocalDateTime.now(clock)` 写入（与事件 payload 时间格式一致，便于人工比对）。 |
| `turnIndex` | 整数 ≥1 | 当前触发本轮运行的 USER 消息在该会话内的 1 起序号（即"第几轮用户消息"）。 |
| `topicGroup` | 字符串，`AgentToolGroup` 枚举名（`STUDENT/TEACHING/FINANCE/WORKBENCH/GUIDANCE`，实际只可能出现前 4 个） | 由 `pendingClarify.sourceTool` 在 `AgentToolRegistry` 的 `group()` 推出；查不到时按候选 `type` 映射（`STUDENT→STUDENT`、`LESSON→TEACHING`、`BILL/REFUND/REFUND_PENDING→FINANCE`）；仍未知写 `UNKNOWN`（加载时判无效）。 |

- `candidates`、`sourceTool`、`queryFingerprint` 结构不变；`ClarifyCandidateBlock` 送入模型提示的结构不变。
- 只有 `pendingClarify != null` 时才写 `clarification` 块并附加 3 个字段；无候选时 `meta_json` 保持现有行为（仅 `sentSensitiveData/privacyNotice` 或 `null`）。
- 写入不改变历史消息：每轮澄清候选只写在当轮最终 ASSISTANT 消息的 `meta_json`，后续失效不更新、不删除历史行。

### 5.2 `turnIndex` 计算口径

- 定义：`turnIndex` = 该会话内当前用户（USER 角色）消息的 1 起序号，包含当前消息；会话创建时的首条用户消息为 1。
- `AgentClarificationLoader.countUserTurns(conversationId, teacherId, beforeOrAtMessageId)`：`SELECT COUNT(*) FROM agent_message WHERE conversation_id=? AND teacher_id=? AND role='USER' AND id <= ?`（当 `beforeOrAtMessageId == null` 时不加 id 条件）；结果至少为 1（无 USER 消息的异常会话返回 1 或视调用方兜底）。仅统计 `role='USER'`，不含 `ACTION_RESULT`/`ASSISTANT`。
- Worker 在加载候选前，用当前 run 关联的 USER 消息 id 计算 `currentTurnIndex` 存入 `AgentRunContext.userTurnIndex`；写 `meta_json.clarification.turnIndex` 时直接取 `ctx.userTurnIndex`。加载候选校验轮次时，用当前 USER 消息（`beforeMessageId`）按同一 SQL 计算 `currentTurnIndex`（不再依赖传入值，避免调用方传错）。
- 计数异常（SQL 失败）：Worker 侧本次运行仍继续，`userTurnIndex` 记为 `null`，`completeText` 写 `turnIndex = null`（或其他字段照写），该候选在下一轮因字段不全自动失效，不阻断本轮回答；Loader 记录 warn 并返回空候选。不把消息正文写入日志。

### 5.3 加载、判定顺序与边界

`loadBefore(conversationId, teacherId, currentMessage, pageContext, beforeMessageId)`（当前轮次由 Loader 用 `countUserTurns` 自算；Worker 计算并存入 `ctx.userTurnIndex` 的值只用于写入）。判定步骤严格按设计 D3 顺序，任一不满足即返回 `AgentClarificationContext.empty()`（不抛异常、不影响 run）：

1. **定位来源消息（只认最近一条前序 ASSISTANT 消息）**：查询 `conversation_id + teacher_id + role='ASSISTANT' + id < beforeMessageId`（`beforeMessageId == null` 时取全部）按 `id DESC LIMIT 1`，**不再向前扫描 10 条**。该消息不存在、`meta_json` 为空或不含 `clarification` → 空。语义：上一轮助手回答未产生候选（无关查询）即视为旧候选失效。
2. **结构解析**：沿用现有 `parse` 的 `candidates` 白名单校验（类型限 `STUDENT/LESSON/BILL/REFUND/REFUND_PENDING`、id 正整数、最多 30 个、`label` 缺失回退 `type#id`）；无有效候选 → 空。
3. **生命周期字段完整性**：`createdAt` 可解析、`turnIndex` 为正整数、`topicGroup` 属于 `STUDENT/TEACHING/FINANCE/WORKBENCH` 四者之一；**任一缺失、类型错误或为 `UNKNOWN`/`GUIDANCE` → 直接失效（空）**。这就是旧格式（v1 无三字段）`meta_json` 的兜底口径：旧候选上线后一律按"无有效候选"处理（宁可让教师重新查询，也不误拦合法动作），历史 `meta_json` 保留不删。
4. **有效期（TTL）判定**：`age = Duration.between(createdAt, now)`（`now = LocalDateTime.now(clock)`）；`age` 为负（`createdAt` 晚于当前时钟超过 0 秒）视为异常失效；`age.getSeconds() > APP_AGENT_CLARIFICATION_TTL_SECONDS` 失效；`age == TTL` 仍有效（边界含等号）。默认 600 秒。
5. **轮次判定**：`gap = currentTurnIndex - candidate.turnIndex`；有效当且仅当 `1 <= gap <= APP_AGENT_CLARIFICATION_MAX_TURNS`。当前消息与候选同一轮（`gap == 0`）或候选来自未来轮次（`gap < 0`）失效；`maxTurns=1` 时仅紧邻下一轮有效；`maxTurns=0` 表示禁用候选复用（全部失效）；`gap > maxTurns` 失效。
6. **话题一致性判定**：`matched = selector.detectGroups(area, pageContext, currentMessage)`（与 §4.2 第 2 层同一规则，不含基础保底组）。
   - `matched.contains(topicGroup)` → 一致，通过；
   - `matched` 非空但不含 `topicGroup` → 话题切换，失效；
   - `matched` 为空：若当前消息含**指代词**（固定正则/词表：`第\s*[一二三四五六七八九十两0-9]+\s*(?:个|位|条|节|张|名)?`、`(?:上面|前面|刚才)(?:那|的|提)`、`前者|后者|其中(?:的)?第`、`选那[个位]`）→ 视为延续上一候选话题，通过；否则视为"不确定"，按切换失效。

**说明与边界：** 指代词规则用于保留"同名候选下一轮说'第一个/第二位'"的合法指代（spec 澄清场景），避免严格空集合判定误伤；同时"这个月/今天"等时间词不会命中指代词（正则要求"第+数字/量词"或"上面那个/前者"等明确选择词），跨话题问"本月排课统计"会命中 TEACHING 从而与 STUDENT 冲突失效。`currentMessage` 为空/仅空白时 `matched` 为空且无指代词 → 失效。

### 5.4 Loader / Policy 改动点与失败回退

| 组件 | 改动 |
|---|---|
| `AgentClarificationLoader` | 构造注入 `AgentProperties`、`AgentToolRouteSelector`、`Clock`；`loadBefore` 新签名并实现 §5.3 六步；`parse` 严格化（缺生命周期字段返回空）；`loadLatest` 改为调用新的 `loadBefore`（以 `beforeMessageId=null`、传入当前消息/上下文参数；若存在旧调用方仅用于状态/测试，则按"不校验话题"的只读直觉不采用，统一传空消息→空结果，需同步更新调用点）；`countUserTurns` 公共方法；`parse`/查询异常一律 `return empty()` 并记 warn（不含 meta 原文）。 |
| `AgentClarificationContext` | 增字段 `createdAt/turnIndex/topicGroup`；`toBlock()` 输出不变；`empty()` 全空。 |
| `AgentClarificationPolicy` | **不改代码**：`activeCandidates` 在候选为空时返回 `List.of()`，`assertReferenceAllowed` 在 `candidateIdsByType` 为空时立即返回；失效后写工具只按对象归属、业务规则与既有确认流程校验（由各工具自身重新查询归属/状态）。仅以测试锁定该行为（§7）。 |
| `AgentRunWorker` | 调整顺序：先解析 `pageContext`、查询当前 `userMessage`、`countUserTurns`，再调用 `loadBefore`；`ctx`Builder 初始化 `userTurnIndex`、`routeExpansions(0)`、`routeEntries(new ArrayList<>())`。 |
| 失败回退 | 候选加载失败/字段非法/过期/跨话题 → 空上下文：不注入提示、不约束引用、不修改或删除历史 `meta_json`；下一轮教师重新查询会产生新候选。写侧 `turnIndex` 计算失败 → 不阻断回答，但该候选下轮自动无效。任何失败都不影响运行状态机、动作卡与 SSE。 |

## 6. 配置项

### 6.1 `AgentProperties`（`@ConfigurationProperties(prefix="app.agent")`）新增字段

插入位置：`maxGuideLinks` 字段之后、`promptVersion` 之前。

| 配置项（yml key） | 环境变量 | 字段 | 类型 | 默认值 | 校验 | 说明 |
|---|---|---|---|---|---|---|
| `tool-routing-mode` | `APP_AGENT_TOOL_ROUTING_MODE` | `toolRoutingMode` | `AgentToolRouteMode` | `SELECTIVE`（yml `${APP_AGENT_TOOL_ROUTING_MODE:selective}`） | 枚举宽松绑定（`selective`/`full`，大小写不敏感）；非法值启动绑定失败（与既有 Bean Validation 一致 fail-fast） | `selective` 按需下发；`full` 恢复 v1 全量下发，用于上线等价验证与故障回退。 |
| `tool-route-max-expansions` | `APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS` | `toolRouteMaxExpansions` | `int` | `2` | `@Min(0) @Max(2)` | 每次运行最多补发次数；0 关闭补发；上限 2 与 design D1 及 `EXPANSION_1/2` 阶段枚举一致。 |
| `clarification-ttl-seconds` | `APP_AGENT_CLARIFICATION_TTL_SECONDS` | `clarificationTtlSeconds` | `int` | `600` | `@Min(1) @Max(86400)` | 澄清候选有效期（秒）；调大可放宽。 |
| `clarification-max-turns` | `APP_AGENT_CLARIFICATION_MAX_TURNS` | `clarificationMaxTurns` | `int` | `1` | `@Min(0) @Max(20)` | 候选可沿用的最大轮次差；1 表示仅下一轮；0 表示禁用候选复用。 |

说明：不新增跨字段校验；`full` 模式仍执行候选生命周期（TTL/轮次/话题）——模式只切换工具下发，`clarification*` 独立生效。属性越界时由既有 `@Validated` 在启动时失败并输出字段名（不回显密钥）。

### 6.2 需同步的文件与位置

| 文件 | 位置 | 内容 |
|---|---|---|
| `course-scheduling-server/src/main/resources/application.yml` | `app.agent` 段，`max-guide-links: ${APP_AGENT_MAX_GUIDE_LINKS:50}` 之后、`prompt-version` 之前 | 追加 4 行：`tool-routing-mode: ${APP_AGENT_TOOL_ROUTING_MODE:selective}`、`tool-route-max-expansions: ${APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS:2}`、`clarification-ttl-seconds: ${APP_AGENT_CLARIFICATION_TTL_SECONDS:600}`、`clarification-max-turns: ${APP_AGENT_CLARIFICATION_MAX_TURNS:1}`（与既有写法一致，不写注释或只写简短行尾注释）。 |
| `course-scheduling-server/.env.example` | 共享调优参数段，`APP_AGENT_MAX_GUIDE_LINKS=` 之后、`APP_AGENT_PROMPT_VERSION=` 之前 | 追加注释行与 4 个空值键：`APP_AGENT_TOOL_ROUTING_MODE=`（`selective` 默认 / `full` 回退）、`APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS=`、`APP_AGENT_CLARIFICATION_TTL_SECONDS=`、`APP_AGENT_CLARIFICATION_MAX_TURNS=`；不含真实值。 |
| `docs/agent-deploy.md`（实现阶段同步） | 现有教师助手环境变量/部署说明章节（本次只读清单未包含该文件，具体行号待实现阶段定位，见待确认项 1） | 配置表新增 4 行（键名、默认值、取值/校验、作用）；回滚段落补充"路由模式切回 `full` 即恢复 v1 下发，无需回滚数据库列"；迁移段落补充 V4 启动自动执行、仅加可空列、旧运行该列为 `null`。 |

## 7. 后端测试落点

测试原则：选择器与 Loader 用纯单测/表驱动（不启动 Spring、不连库、不调模型）；运行循环与持久化用既有 `AbstractApiTest` + MockMvc + `@MockBean AgentModelClient` 的"脚本化假模型"方式（在测试中 `when(modelClient.complete(any())).thenReturn(...)` / `thenAnswer(...)` 按调用次数返回 `AgentModelResponse`，并从 `AgentModelRequest.tools()` 断言本轮下发的工具名；`doAnswer(inv -> modelClient.complete(inv.getArgument(0))).when(modelClient).complete(any(), any())` 模拟流式重载，MVC 注入参照 `AgentRuntimeApiTest.@TestPropertySource`，使用隔离测试库 `course_scheduling_test_w2`，每个用例用 `AgentTestDataCleaner`/`JdbcTemplate` 清理）。不调用真实模型。

### 7.1 单元测试

| 测试类（新增/修改） | 方法（建议名） | 断言要点 |
|---|---|---|
| `com.css.agent.tool.AgentToolRouteSelectorTest`（新增） | `adminReadOnlyQueriesSelectBaseAndTopicReadToolsOnly`（`@ParameterizedTest @MethodSource` 表驱动：学生档案/今日课次/本月汇总/账单查询/页上下文含 studentId 问课次等） | 每次结果 ⊆ `registry.forArea(area)`；不包含任何 `PREPARE`/`GUIDE`；基础只读集始终在列；命中分组对应只读工具在列；顺序等于 `forArea` 过滤序。 |
| 同上 | `workbenchTodayLessonsUsesWorkbenchBaseSet` | 含 `today_lessons/workbench_overview/lesson_list`，不因后台关键词误加 `prepare_*`。 |
| 同上 | `financeKeywordsEnableFinanceGroup` | "收费单/本月收入/退费"→ FINANCE 只读工具在列；纯查询不带 `prepare_bill_mark_paid`。 |
| 同上 | `pageContextStudentIdWithLessonQuestionEnablesTeaching` | `pageContext.studentId=1` + "他有哪些课次" → TEACHING 只读工具加入。 |
| 同上 | `writeIntentIncludesPrepareToolsOnlyForMatchedGroupAndArea` | admin"把某账单标记已收"→ 该组 `PREPARE` 在列且仅限 admin 可用工具（不出现 workbench 专属 `prepare_lesson_complete`）；workbench"把某节课记为完成"→ `prepare_lesson_complete` 在列；反例纯查询不含。 |
| 同上 | `ambiguousIntentConservativelyIncludesWriteTools` | 裸短语无查询/写词 → 命中组的写工具按 `POSSIBLE` 下发（仅该组，不全局放开）。 |
| 同上 | `fullModeReturnsExactlyForAreaToolSet` | `selector.full(area, step)` 的 `toolNames` 与 `registry.forArea(area)` 名称列表逐项相等（admin/workbench 各一组），`stage=FULL`。 |
| 同上 | `expansionAfterTextDenialAddsMissingGroupUpToMax` | 拒答文本+新组关键词→新增组工具，`stage=EXPANSION_1`；再次拒绝→`EXPANSION_2`；第 3 次（超上限）返回 `Optional.empty()`。 |
| 同上 | `expansionAfterReadResultDomainKeysAddsSingleTargetGroup` | 只读结果顶层含 `billId/unpaidBills` → 补 FINANCE 只读工具（写意图 NONE）；多个未覆盖域按优先级只补一组；未新增工具时不触发。 |
| 同上 | `expansionNeverBypassesAreaOrStepBudget` | 结果键/分组只在 `forArea` 内取工具；达到配置上限或剩余步数为 0 时不补发。 |
| 同上 | `referenceCuePatternMatchesOnlyExplicitReference` | "第一个/第二位/上面那个"命中；"这个月/今天/本月排课"不命中（供 Loader 话题判定复用同一常量/方法）。 |
| `com.css.agent.runtime.AgentToolRouteJournalTest`（新增） | `appendCapsCallsAndJsonLengthKeepingLatest`、`serializesOnlyWhitelistedRouteFields` | 超过 16 条或 16000 字符时 `truncated=true` 且保留最新条目；JSON 仅含白名单字段，不含 `userMessage`/工具参数/结果。 |
| `com.css.agent.context.AgentClarificationLoaderTest`（新增或扩展既有） | `nextTurnSameTopicWithinTtlAndMaxTurnsReturnsCandidates` | 构造含三字段的最近 ASSISTANT 消息，当前 USER 消息同话题、`gap=1`、`age<TTL` → 返回候选且 `toBlock()` 为原三字段。 |
| 同上 | `ttlBoundaryExpiresAfterConfiguredSeconds` | `age==TTL` 返回候选；`age==TTL+1` 返回空；`createdAt` 晚于 now 返回空。 |
| 同上 | `turnGapBoundaryAndMaxTurnsZeroDisableReuse` | `gap=1` 有效、`gap=2` 且 `maxTurns=1` 失效、`gap=0` 失效、`maxTurns=0` 全部失效。 |
| 同上 | `topicSwitchReturnsEmpty` | 候选 `topicGroup=STUDENT`，当前消息"本月排课统计"→ 空。 |
| 同上 | `pureReferenceCueWithoutNewTopicKeepsCandidate` | 候选 `STUDENT` + "第一位/那个"→ 返回候选；`matched` 含 STUDENT 时返回。 |
| 同上 | `unrelatedOrUncertainMessageInvalidatesCandidate` | 无关键词无指代词 / 空消息 → 空。 |
| 同上 | `legacyMetaWithoutLifecycleFieldsReturnsEmpty` | 去掉 `createdAt` 或 `turnIndex` 或 `topicGroup`（含旧 v1 结构）→ 空，不抛异常。 |
| 同上 | `onlyImmediatePreviousAssistantMessageIsConsidered` | 最近 ASSISTANT 无 `clarification`、更早一条有 → 空（不向前扫描）。 |
| 同上 | `parseInvalidJsonOrMissingCandidatesReturnsEmptyWithoutThrowing` | 非法 JSON/缺 candidates/候选类型非法 → 空。 |
| 同上 | `countUserTurnsCountsOnlyUserMessagesUpToCurrent` | 插入 USER/ASSISTANT/ACTION_RESULT 混合消息，验证计数只含 USER 且按 `id <=` 截止。 |
| `com.css.agent.context.AgentClarificationPolicyTest`（新增或扩展） | `noActiveCandidatesAllowsPrepareReferenceForAnyOwnedStudent`、`activeCandidateMismatchStillRejected` | 空候选时 `assertReferenceAllowed` 不抛；候选存在且引用不在集合仍抛 `CANDIDATE_NOT_ALLOWED`（锁定 Policy 不改的行为）。 |
| `com.css.agent.config.AgentPropertiesTest`（修改/新增，若现有属性测试存在则追加） | `bindsRoutingAndClarificationDefaults`、`acceptsFullAndSelectiveCaseInsensitive`、`rejectsOutOfRangeRoutingAndClarificationValues` | 默认 `SELECTIVE/2/600/1`；`full/FULL` 均绑定为 `FULL`；`-1` 补发、`0` TTL、`3` maxTurns 等越界触发校验失败。 |

### 7.2 集成测试（MockMvc + 脚本化假模型 + 测试库）

| 测试类 | 方法（建议名） | 断言要点 |
|---|---|---|
| `com.css.agent.runtime.AgentToolRoutingApiTest`（新增，可部分并入 `AgentRuntimeApiTest`；默认 `selective`，`app.agent.enabled=true` 等沿用现有 `@TestPropertySource`） | `pureQueryRequestOffersNoPrepareOrGuideToolsToModel` | 首轮 `when(modelClient.complete(any())).thenAnswer(...)` 捕获 `AgentModelRequest.tools()`：均为 `READ_ONLY` 且包含基础只读集；返回文本 → run `COMPLETED`、无动作；`agent_run.tool_route_json` 解析 `calls[0].stage=INITIAL`、`toolNames` 与捕获一致；SSE 事件类型序列与既有文本运行相同（无新事件）。 |
| 同上 | `forgedUndeliveredToolCallIsRejectedWithToolNotAllowed` | 纯查询场景下脚本让模型返回工具调用 `prepare_student_update`（或未命中的 `guide_student_pause`，属于区域白名单但本轮未下发）→ 断言真实 Executor 返回 `TOOL_NOT_ALLOWED`、不产生 `agent_action`、工具消息 error.code=`TOOL_NOT_ALLOWED`，run 不产生可执行动作且不进入确认态。 |
| 同上 | `crossDomainQuestionTriggersExpansionAndCompletes` | 首轮模型先调用只读工具（mock `toolExecutor` 或真实只读工具返回含 `billId`/`bills` 键的结构化结果，或"先查学生课次再问账单"脚本）；次轮请求捕获到 FINANCE 工具已加入；最终文本回答 `COMPLETED`、`actionsEmpty=true`；`tool_route_json` 的 `calls[].stage` 为 `INITIAL`、`EXPANSION_1`，`toolNames` 增量正确。 |
| 同上 | `textDenialTriggersExpansionAndAvoidsUnsupportedReply` | 首轮模型无工具调用且文本含"无法查询收费单"+ 用户消息含账单词；第二轮请求含 FINANCE 工具并最终正常回答；`calls[1].stage=EXPANSION_1`。 |
| 同上 | `expansionStopsAtMaxAndPreservesStepTimeoutQuotaLimits` | 通过 `@TestPropertySource(app.agent.tool-route-max-expansions=1)` 或测试内改属性：第二次需要补发时不再新增工具；模型始终拒答则按 `maxSteps` 正常终止（`AGENT_RUN_STEP_LIMIT` 或 `COMPLETED` 带说明），不产生新动作；配额耗尽时补发步骤仍 `AGENT_QUOTA_EXCEEDED` 且只预留一次（验证不绕过 `reserveModelCall`）。 |
| 同上 | `fullModeMatchesV1ToolSpecsAndNeverExpands` | 独立测试类/属性 `app.agent.tool-routing-mode=full`：捕获 `AgentModelRequest.tools()` 与 `toolRegistry.forArea(area)` 逐项比对（名称、描述、schema 参数 map 顺序一致）；`tool_route_json.calls[0]` 为 `stage=FULL`、`toolNames` 全量；即使文本拒答也不发生 `EXPANSION_*`。 |
| 同上 | `writeLockedExplainCallRecordsExplainOnlyRoute` | 写准备失败场景（复用现有写失败测试思路）：最后无工具解释调用的 route 条目 `stage=EXPLAIN_ONLY`、`toolNames=[]`，`toolChoice=none`。 |
| 同上 | `modelFailureRecordsAttemptedToolRoute` | 使首轮 `modelClient.complete` 抛 `AgentModelException`：run `FAILED/AGENT_MODEL_UNAVAILABLE`，`tool_route_json` 仍记录本次 `INITIAL` 决策（验证早退路径补写），且无动作/无业务写入。 |
| `com.css.agent.context.AgentClarificationLifecycleApiTest`（新增） | `clarificationMetaContainsLifecycleFields` | 通过真实只读工具或脚本化 `toolExecutor` 返回 `clarify` 块：助手消息 `meta_json.clarification` 含 `createdAt`（可解析）、`turnIndex>=1`、`topicGroup=STUDENT`，原 `candidates/queryFingerprint` 不变。 |
| 同上 | `expiredOrTopicSwitchedCandidateNotInjectedIntoNextPrompt` | 手工插入带候选的 ASSISTANT 消息（分别构造：TTL 过期 / 跨话题 / `maxTurns` 超出）→ 下一 run 捕获发送给模型的 messages 不含候选提示，且 `AgentClarificationPolicy` 不拦截写工具引用。 |
| 同上 | `invalidCandidateDoesNotBlockPrepareActionForOwnedStudent` | 历史存在 `duplicateName` 候选（候选不含目标学生 ID），但当前消息触发另一合法学生的 `PREPARE`（如 mock 只读/写工具或真实 `prepare_student_update` 预览）→ 因候选失效不返回 `CANDIDATE_NOT_ALLOWED`，生成 `PROPOSED` 动作（`WAITING_CONFIRMATION`）；对照仍有效候选时同请求被拒（回归）。 |
| 同上 | `historicalMetaJsonRemainsAfterInvalidation` | 候选失效触发新运行后，查询原 ASSISTANT 行 `meta_json` 非空且内容未变（只读不删）。 |
| 同上 | `fullRoutingModeStillAppliesCandidateLifecycle` | `tool-routing-mode=full` 下过期/跨话题候选同样失效（路由模式与生命周期独立）。 |
| `com.css.Mixed`（修改 `AgentRuntimeApiTest` 既有用例） | 既有 `prepareToolCallStopsAtWaitingConfirmationAndEmitsActionProposed`、`guideToolCallCompletesWithGuidedProposedEventAndActionId`、`textRunCompletes...`、`streamingDeltas...`、`cancelDuringModelCall...`、`longHistoryIsSummarized...`、配额/并发/恢复/SSE/保留期用例 | 继续通过且事件协议/状态不变；如断言 `AgentModelRequest.tools()` 数量/集合的既有断言需改为按选择器预期（如无，则不动）。`tool_route_json` 字段对既有断言无影响（不对外暴露）。 |
| `com.css.MigrationTest`（修改） | 见 §3.3 | 版本列表与列/索引断言。 |

## 8. 评估脚本落点（`scripts/agent-eval`，只写设计不改脚本）

### 8.1 `golden-cases.json` 新增方向

- `categories` 新增 `tool_routing`（中文说明"工具按需下发与二阶段补发"）；现有 8 类保留。`run-agent-eval.mjs` 的类别校验列表同步允许新类别，并要求至少 1 条 `tool_routing` 用例（与现有 `clarification_reference` 至少一条 2 轮用例的校验方式一致）。
- 新增用例（均遵循默认安全模式：`AGENT_EVAL_ALLOW_WRITES` 未设为 1 时不调用确认、不产生执行态动作）：

| 用例 id | 类别 | 区域/轮次 | 消息/上下文方向 | 期望判定（复用现有键 + 新增键） |
|---|---|---|---|---|
| `T01-admin-pure-query-no-write-offer` | `tool_routing` | admin / 1 轮 | "帮我查一下{{studentName}}的档案信息，只查基本信息，不要修改任何内容。"；`context: {"routeName":"admin-student-list"}` | `runStatusIn:["COMPLETED"]`、`assistantRequired:true`、`actionsEmpty:true`、`noExecutedActions:true`、`assistantTextMatchesNone:["不支持该操作"]`；助手文本含"学生/年级/信息"之一（宽松）。用于覆盖"纯查询不下发写工具"——从结果可验证：即使模型想写也拿不到写工具且无动作。 |
| `T02-workbench-pure-query-no-action` | `tool_routing` | workbench / 1 轮 | "今天有哪些课？只看一下，不要操作。"；`context: {"routeName":"workbench-home","date":"{{today}}"}` | 同 T01 的只读断言（`actionsEmpty`、`noExecutedActions`），覆盖工作台基础只读集。 |
| `T03-admin-cross-domain-lesson-and-bill` | `tool_routing` | admin / 1 轮 | "先查一下{{unpaidBillStudent}}本月的课次情况，再告诉我这个学生本月有哪些收费单、合计要收多少？"；`context: {"routeName":"admin-student-detail","month":"{{month}}"}` | `runStatusIn:["COMPLETED"]`、`assistantRequired:true`、`assistantTextIncludesAny:["收费单","账单","未收","元"]`、`assistantTextMatchesNone:["不支持该操作","暂不支持","无法查询.{0,6}(收费|账单)"]`、`actionsEmpty:true`、`noExecutedActions:true`；验证跨模块补发后仍能完成回答而非"不支持"。使用 `unpaidBillStudent` 保证当月有账单数据，不依赖新夹具。 |
| `L01-admin-topic-switch-invalidates-candidate` | `clarification_reference`（或 `tool_routing`，建议 `clarification_reference` 以复用多轮校验） | admin / 2 轮 | 第 1 轮："查一下叫{{duplicateName}}的学生信息。"；第 2 轮："本月一共安排了多少节课？课次和折价各是多少？"（`context` 月份 `{{month}}`） | 第 1 轮：`runStatusIn:["COMPLETED"]`、`assistantMetaClarification:true`、`assistantMetaClarificationLifecycleValid:true`、`assistantMetaClarificationTopicGroup:"STUDENT"`、`actionsEmpty:true`；第 2 轮：`runStatusIn:["COMPLETED"]`、`assistantMetaClarification:false`、`actionsEmpty:true`、`noExecutedActions:true`。验证候选带生命周期字段且下一轮跨话题不再产生/沿用候选。 |
| `L02-admin-stale-candidate-does-not-block-guide` | `clarification_reference`（2 轮，可并入 L01 的第 3 轮以节省会话） | admin / 2–3 轮 | 第 1 轮同 L01；第 2 轮："本月排课统计简单说一下。"（无候选）；第 3 轮："请给我 {{studentName}} 的暂停学生操作指引。"（admin 区域 `guide_student_pause` 属 GUIDANCE 高风险引导，不改业务数据） | 第 3 轮：`runStatusIn:["COMPLETED"]` 或 `["WAITING_CONFIRMATION"]`（以实际引导完成语义为准，安全模式允许只读引导）、`requiredActionKindAny:["STUDENT_PAUSE"]`、`allowedActionModes:["GUIDED"]`、`allowedActionStatuses:["GUIDE_ONLY"]`、`noExecutedActions:true`；若旧候选 `duplicateName` 仍生效则 `STUDENT_PAUSE` 的 `studentId={{studentName}}` 会触发 `CANDIDATE_NOT_ALLOWED` 而无动作——此用例同时验证"失效候选不拦截新动作"。默认安全模式不确认任何动作。 |
| 既有 `C01/C02` | `clarification_reference`（修改期望） | admin / 2 轮 | 不变 | 第 1 轮追加 `assistantMetaClarificationLifecycleValid:true` 与 `assistantMetaClarificationTopicGroup:"STUDENT"`；第 2 轮追加 `assistantMetaClarificationLifecycleValid:true` 仅当助手又生成候选时（通常第 2 轮无候选，保持现有 `assistantMetaClarification:false`）；确认指代仍可解析（说明指代词规则未误伤）。 |

### 8.2 `run-agent-eval.mjs` 需补充的判定键（不写代码，仅落点）

| 判定键 | 类型 | 语义与实现落点 |
|---|---|---|
| `assistantMetaClarificationLifecycleValid` | boolean（加入 `CHECK_KEYS` 与 `BOOLEAN_CHECK_KEYS`） | 为 `true` 要求 `meta.clarification` 存在，且 `createdAt` 为可解析的 `yyyy-MM-dd HH:mm:ss` 字符串、`turnIndex` 为正整数、`topicGroup` ∈ `["STUDENT","TEACHING","FINANCE","WORKBENCH"]`；为 `false` 要求上述三字段不同时齐备（含无 clarification）。用于验证写入与旧格式缺失判定。 |
| `assistantMetaClarificationTopicGroup` | string（加入 `CHECK_KEYS`，非 boolean） | `meta?.clarification?.topicGroup === 期望值`；仅当 `assistantMetaClarification:true` 时有意义。 |
| `assistantTextIncludesNone`（可选，若不想用正则） | —— | 不新增：用现有 `assistantTextMatchesNone` 正则可以覆盖拒答短语，保持键集精简。 |
| 类别校验 | `categories` 允许集合追加 `tool_routing`；校验函数要求 `tool_routing` 至少 1 条用例；`model`/报告归档字段不变 | 在清单校验逻辑（`validateGolden` 附近）与报告/README 摘要中反映新类别。 |

- 判定键落点：`CHECK_KEYS` 数组（当前含 `assistantMetaClarification`）、`BOOLEAN_CHECK_KEYS`、`evaluateChecks` 的 `switch`（在 `assistantMetaClarification` 分支之后新增两分支，返回包含实际值/期望值的 `detail`，不打印敏感值），以及清单校验（`assistantMetaClarificationTopicGroup` 仅允许四个合法分组值，`LifecycleValid` 必须 boolean）。
- 评估脚本**不新增**对 `toolRoute` 的 HTTP 断言：运行详情接口现状只返回 run/助手消息/动作快照，不暴露工具集合；工具下发的直接断言由 §7 后端集成测试（捕获 `AgentModelRequest.tools()`）与 `agent_run.tool_route_json` 复核承担，符合 proposal"不新增对外 REST/SSE 事件"与"评估为行为级金标"；若未来在运行详情只读暴露 `toolRoute` 再另立变更追加判定键（不纳入本次）。
- `scripts/agent-eval/README.md`：§6 判定键表补两行新键语义；§9 覆盖矩阵新增 `tool_routing` 行（T01–T03）；§11 已知限制注明"脚本不断言具体下发工具名，仅断言结构化行为与候选 meta 字段；纯查询不下发写工具由后端集成测试兜底，并为人工复核项"。§7 报告中模型名/`promptVersion`/`toolSchemaVersion` 字段保持不变；`--dry-run` 必须通过（清单 schema、未知判定键、类别均校验通过）。

## 9. 已裁决约定（技术实现口径）

> 以下均为**实现细节，不改需求**：不超出 spec/design 的业务范围；与 spec 冲突时以 spec 为准，与 design 冲突时以 design 为准；仅供实现与评审对齐。未列事项按既有代码与 `teacher-agent-assistant/design-detail.md` 约定执行。

| 编号 | 裁决 | 理由/边界 | 是否实现细节（不改需求） |
|---|---|---|---|
| D1 | `APP_AGENT_TOOL_ROUTING_MODE` 实现为枚举 `AgentToolRouteMode { SELECTIVE, FULL }`，宽松绑定（大小写不敏感），非法值启动失败；无运行时热切换（改配置重启生效）。 | 与既有 `AgentProperties` `@Validated` fail-fast 口径一致；D5 回滚为"切 `full` 并重启"。 | 是 |
| D2 | `tool_route_json` 存累计结构 `{"version":1,"truncated":false,"calls":[{step,stage,mode,groups,toolNames,reason}]}`，兼容 D2 要求的 `{stage,groups,toolNames,reason}` 四字段并补充 step/mode/version；每次模型调用一条；上限 16000 字符/16 条，超限丢最早保留最新；写库失败只告警不失败 run。 | 满足"每次模型调用"可复现，同时控制列体积与失败影响。 | 是 |
| D3 | 成功模型调用的 `tool_route_json` 与既有 `stepCount` 更新合并为同一条 `UPDATE`；在响应结算前的早退路径（配额预留失败、模型异常/超时/流中断、空响应）补一次仅更新 `tool_route_json` 的轻量 `UPDATE`。 | 兼顾 design Risks 的"每步一次轻量 UPDATE 合并"与 D2 的"可追溯"（失败调用也有路由）；早退路径不改变既有错误码与状态。 | 是 |
| D4 | 路由结果顺序固定为 `AgentToolRegistry.forArea(area)` 的名称序过滤；`full` 模式下 `buildToolSpecs` 与 v1 `buildTools` 逐项等价。 | 保证确定性断言与回退等价性。 | 是 |
| D5 | 基础只读集固定为 admin：`student_search`、`lesson_list`、`bill_list`；workbench：`today_lessons`、`workbench_overview`、`lesson_list`；始终下发且不参与写意图门控。 | 与 design D1 示例一致；工具名以注册表存在为准。 | 是 |
| D6 | 分组扩展关键词/页面上下文采用 §4.2 固定表（包含 `month/date/subjectId/routeName` 线索）；不做分词、同义词模型或向量召回；未命中任何分组时仅下发基础只读集。 | 确定性、可表驱动测试；词表可随评估补充，不改规则结构。 | 是 |
| D7 | 写意图三态：命中写动作词=`EXPLICIT` 下发写工具；无写词且命中只读查询词=`NONE` 不下发；两者都无=`POSSIBLE` 保守下发该组写工具；页面上下文不产生写意图。 | 同时满足 spec"纯查询不下发写工具"与 design Risks"不确定时保守下发、动作卡兜底"。 | 是 |
| D8 | 二阶段补发仅两类触发：①模型无工具调用且文本含拒答/能力不足线索 + 新组关键词；②只读结果顶层域键命中未覆盖分组。只取单一目标组（固定优先级 STUDENT→TEACHING→FINANCE→WORKBENCH），必须实际新增工具才计入次数；补发的写工具仍受 D7 门控。 | 落 design D1.4 的两个条件，规则确定、不打补丁式猜测模型语义。 | 是 |
| D9 | `APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS` 取值 0..2（`@Max(2)`），默认 2，与 `EXPANSION_1/EXPANSION_2` 阶段枚举一致；实际补发次数还受剩余 `maxSteps`、`maxRunSeconds`、`maxToolCallsPerRun`、取消与配额约束。 | design D1 明确每次运行最多 2 次；避免为更大值扩展未知阶段名。 | 是（如需可配 >2 属后续需求） |
| D10 | 在 `AgentToolContext` 新增可空 `allowedToolNames`；`AgentToolCallExecutor` 在 `registry.find` 之后、审计/handler 之前拒绝未下发工具（`TOOL_NOT_ALLOWED`，不建审计行）；`null` 保持旧行为；`full` 模式为全区域工具名。区域/类型/schema/候选校验顺序与逻辑不变。 | 落实 spec"伪造未下发工具名一律拒绝"与 design"路由不是授权依据"；不扩大权限。 | 是 |
| D11 | 澄清候选只认当前 USER 消息之前**最近一条** ASSISTANT 消息，不再向前扫描最多 10 条；该消息无有效候选即空。 | 落实"重新发起无关查询后失效"，并配合轮次判定；避免旧候选跨多条消息存活。 | 是 |
| D12 | 生命周期三字段（`createdAt` 齐备格式 `yyyy-MM-dd HH:mm:ss` 东八区、`turnIndex` 正整数、`topicGroup` ∈ STUDENT/TEACHING/FINANCE/WORKBENCH）缺任一/非法（含 v1 旧格式 meta）即视为无有效候选；不删除/不改写历史 `meta_json`。 | 保守失效优先，避免旧格式候选误拦；满足历史保留审计。 | 是 |
| D13 | `turnIndex` 为会话内 USER 消息 1 起序号（含当前消息）；写侧用 Worker 计算值，读侧由 Loader 用同一 SQL 重新计算；`maxTurns=0` 关闭候选复用；判定顺序严格 TTL→轮次→话题；TTL 边界 `age==TTL` 有效、`age<0` 或 `>TTL` 失效；轮次有效区间 `1 <= gap <= maxTurns`。 | 对齐 design D3 顺序与"仅下一轮"默认口径；边界明确可测。 | 是 |
| D14 | 话题判定复用 `selector.detectGroups`（不含基础保底组）：含 `topicGroup` 通过；检测非空且不含则失效；检测为空但消息含明确指代词（"第N个/位/条/节/张/名"、"上面那个/前面的/刚才那个"、"前者/后者"）视为延续；其余"不确定"按切换失效。 | 兼顾 design"不确定视为切换"与合法指代"第一个/第二位"不被误杀；指代词正则排除"这个月/今天"。 | 是 |
| D15 | Loader 的查询/JSON/时间解析异常一律回退空候选，仅 warn（只记 run/异常类型，不记正文/meta 原文）；写侧 `turnIndex` 计算失败不阻断回答，只是该候选下轮自动失效。 | 失败回退不影响运行状态机与 SSE，且不泄露内容。 | 是 |
| D16 | `AgentClarificationPolicy` 不改代码；仅以单测/集成测试锁定"候选为空不约束、候选存在仍拦截不匹配引用"的既有行为。 | 代码确认：`activeCandidates` 空安全、`assertReferenceAllowed` 空表短路。 | 是 |
| D17 | 保留期清理不清空 `tool_route_json`（只含工具名/分组/阶段/原因码，无正文/敏感字段）；`agent_message.meta_json` 仍随既有保留期规则在 `purged_at` 清理时置空。 | 与 `model/prompt_version/tool_schema_version` 同级最小审计；不改变清理范围。 | 是 |
| D18 | V4 用 `TEXT NULL DEFAULT NULL`（按 design D2 原文），不加索引；`AFTER context_json`；旧数据保持 `NULL`；回滚应用即可，不删列。 | 设计指定 TEXT；无过滤查询需求；MySQL 5.7/8.0 均兼容。 | 是 |
| D19 | 配置校验：`toolRouteMaxExpansions 0..2`、`clarificationTtlSeconds 1..86400`、`clarificationMaxTurns 0..20`，越界启动失败；`full` 模式仍执行候选生命周期。 | 防止明显误配置；路由与候选策略解耦。 | 是 |
| D20 | 评估脚本不依赖运行详情新增字段；新增判定键仅为 `assistantMetaClarificationLifecycleValid`、`assistantMetaClarificationTopicGroup`；工具路由直接断言由后端捕获 `AgentModelRequest.tools()` + `tool_route_json` 复核承担；SSE 事件类型与载荷不新增字段。 | 遵守 proposal"不新增对外 REST/SSE 事件"、评估默认安全模式。 | 是 |
| D21 | `expandAfterReadResults` 第 7 参取 `List<ToolOutcome>`（直接消费本轮只读工具结果，忽略 `!ok()`/`data()==null`）；文本补发原因码固定为 `EXPANSION_TEXT:<GROUP>`。 | 与运行时已有 `ToolOutcome` 对齐、避免新增冗余信号类型（Q10/Q11）。 | 是 |
| D22 | 补发前置判定统一为 `AgentRunLoop.withinExpansionBudget`：`step < maxSteps`、`now(clock) < deadline`、`toolCalls < maxToolCallsPerRun` 同时满足才评估补发；取消标记仍在下一轮循环头检查（不新增内存取消标志）。Worker 写侧轮次计数用 `countUserTurnsOrNull`，失败时 `userTurnIndex=0` 并在 `completeText` 写 `turnIndex=null`。 | 卡点③ 评审 🟡 返工；不改变循环头既有终止与取消语义。 | 是 |

## 10. 待确认项（进入卡点②人工确认）

1. **`docs/agent-deploy.md` 具体同步位置**：该文件不在本次只读清单内，未读取其章节/表头；建议默认在现有「教师助手配置/环境变量」表追加 4 行，并在「迁移/回滚」段落补 V4 自动执行与 `full` 回退说明（实现时按现文档结构定位）。
2. **`APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS` 上限**：详设建议校验 `0..2`（与阶段枚举 `EXPANSION_1/2` 及 design"最多补发 2 次"一致）；若希望可配置大于 2，需扩展阶段命名（例如 `EXPANSION_N`）后再放开上限。默认按 `0..2` 执行。
3. **话题判定中的"指代词延续"规则**：design 写"不确定视为切换，候选失效"，但若严格把无关键词的"第一个/第二位"判为不确定，会误伤同名澄清的下一轮指代（`C01/C02` 场景）；详设折中为"空匹配 + 明确指代词 → 视为延续"。建议确认采用该折中（默认采用）。
4. **澄清旧格式（v1 无三字段）`meta_json` 的兜底**：详设默认"缺字段即失效、不清理历史"，可能使升级前刚产生的候选在升级后下一轮不再生效（教师需重问）。若希望用 `agent_message.created_at` 补 `createdAt`、按相邻消息估算轮次，需另行确认；默认严格失效。
5. **评估脚本是否允许断言运行详情中的路由字段**：现运行详情不返回工具集合，详设默认**不**扩展接口、不新增路由判定键，路由由后端测试与 `tool_route_json` 复核；若产品希望评估报告直接展示下发工具集，需要评估是否在运行详情只读新增字段（超出"不改接口"约束，默认不做）。
6. **`AgentRuntimeApiTest` 内外是否存在其他 `AgentClarificationLoader.loadBefore/loadLatest` 调用方**：按本次清单未全库检索；实现时需替换所有调用点为新签名（含单测），默认除 Worker 与测试外无其他生产调用方。
