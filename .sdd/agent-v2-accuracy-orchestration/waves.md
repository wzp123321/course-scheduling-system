# 波次排程（agents-v2-accuracy-orchestration）

> 模式：完整接力（重档）　进度真源：`openspec/changes/agent-v2-accuracy-orchestration/tasks.md` + `openspec status`
> 本文只映射 OpenSpec tasks 编号 → 波次 / 写作用域 / 派活路线，不改任务正文；完成后回写 tasks `[ ]`→`[x]`。
> 契约输入：`design.md` + `design-detail.md` + `ddl/agent-tool-route.sql`（卡点② 已通过）。

## 波次总览

| 波次 | 路线 | tasks | 写作用域（文件级） | 依赖 | 并行方式 |
|---|---|---|---|---|---|
| Wave 1 | W1-A 迁移 | 1.1 | `src/main/resources/db/migration/V4__agent_tool_route.sql`；`src/test/java/com/css/MigrationTest.java` | 无 | 2 路并行 |
| Wave 1 | W1-B 配置 | 1.2 | `tool/AgentToolRouteMode.java`（新建）；`config/AgentProperties.java`；`application.yml`；`.env.example`；`docs/agent-deploy.md`；`AgentPropertiesBindingTest`、`AgentPropertiesValidationTest` | 无 | 同上 |
| Wave 2 | W2-A 选择器 | 2.1 | `tool/AgentToolRouteStage.java`、`AgentToolRouteDecision.java`、`AgentToolRouteSelector.java`（新建）；`AgentToolRouteSelectorTest`（新建） | Wave 1（配置字段、`AgentToolRouteMode`） | 2 路并行（契约冻结） |
| Wave 2 | W2-B 候选加载 | 3.1（context 侧） | `context/AgentClarificationMetaCodec.java`（新建）；`context/AgentClarificationContext.java`；`context/AgentClarificationLoader.java`；`AgentClarificationLoaderTest`（新建） | Wave 1；依赖 W2-A 冻结签名 `detectGroups/hasReferenceCue` | 同上 |
| Wave 3 | W3-A 运行集成 | 2.2 + 3.1（runtime 写侧） | `runtime/AgentToolRouteJournal.java`（新建）；`tool/AgentToolContext.java`；`tool/AgentToolCallExecutor.java`；`runtime/AgentRunContext.java`；`entity/AgentRun.java`；`runtime/AgentRunLoop.java`；`runtime/AgentRunWorker.java`；`AgentToolRouteJournalTest`、`AgentToolRoutingApiTest`（新建） | Wave 2 | 3 路并行 |
| Wave 3 | W3-B 失效与全模式测试 | 2.3（测试侧）+ 3.2 | 仅新建/改测试：`AgentClarificationPolicyTest`、`AgentClarificationLifecycleApiTest`、`AgentToolRoutingFullModeApiTest` | Wave 2；依赖 Wave 3 冻结接口（按详设签名静态编写） | 同上 |
| Wave 3 | W3-C 评估清单 | 4.1 | `scripts/agent-eval/golden-cases.json`、`run-agent-eval.mjs`、`README.md` | 无（清单与判定键按详设 §8） | 同上 |
| Stage 5 | 统一门禁 | 4.3、5.1、4.2、5.2 | 编排者执行：确认评审 → 集成审计 → `mvn -B test`/`mvn -B package`/`node --dry-run`/`pnpm test`/`pnpm build` → 4.2 实跑（或 handoff 用户）→ 5.2 部署记录 | Wave 3 全绿 | 顺序门禁 |

## 并行与依赖说明

- **Wave 1 两路无写作用域交集**：迁移 + 迁移测试 vs 配置枚举 + 属性 + 配置样例 + 部署文档 + 属性测试。
- **Wave 2 并行的契约前提（硬冻结，由详设 §2.2 / §4.2 / §5 固定）**：
  - `AgentToolRouteMode { SELECTIVE, FULL }`（W1-B 创建）。
  - `AgentToolRouteStage { INITIAL, EXPANSION_1, EXPANSION_2, FULL, EXPLAIN_ONLY }`。
  - `AgentToolRouteDecision(int step, AgentToolRouteStage stage, AgentToolRouteMode mode, Set<AgentToolGroup> groups, List<String> toolNames, String reason)`。
  - `AgentToolRouteSelector`：构造注入 `AgentToolRegistry`、`AgentProperties`；方法 `Set<AgentToolGroup> detectGroups(AgentArea, AgentPageContext, String)`、`AgentToolRouteDecision initial(AgentArea, AgentPageContext, String, int)`、`Optional<AgentToolRouteDecision> expandAfterText(AgentToolRouteDecision, int, int, AgentArea, AgentPageContext, String, String)`、`Optional<AgentToolRouteDecision> expandAfterReadResults(AgentToolRouteDecision, int, int, AgentArea, AgentPageContext, String, List<ToolOutcome>)`、`AgentToolRouteDecision full(AgentArea, int)`、`AgentToolRouteDecision explainOnly(int)`、`static boolean hasReferenceCue(String)`。
  - `AgentClarificationLoader`：`loadBefore(Long conversationId, Long teacherId, String currentMessage, AgentPageContext pageContext, Long beforeMessageId)`、`int countUserTurns(Long conversationId, Long teacherId, Long beforeOrAtMessageId)`、`parse(String)`、`loadLatest(Long, Long)`；构造注入 `AgentMessageMapper`、`ObjectMapper`、`AgentProperties`、`AgentToolRouteSelector`、`Clock`。
  - `AgentClarificationContext(String sourceTool, String queryFingerprint, List<ClarifyCandidate> candidates, LocalDateTime createdAt, Integer turnIndex, String topicGroup)` + `empty()` + `toBlock()`（三字段块结构不变）。
- **Wave 3 三路写作用域不重叠**：W3-A 仅生产代码 + 两个测试；W3-B 仅新增三个测试文件；W3-C 仅 `scripts/agent-eval/`。
- **Wave 3 与 Wave 2 严格串行**：runtime 消费选择器与 Loader 的实际签名。
- **开发阶段不跑任何校验命令**（mvn / node / pnpm 一律留 Stage 5 统一执行）。

## 任务映射（tasks × 波次）

| tasks | 归属 | 交付物 | 验收去向 |
|---|---|---|---|
| 1.1 | W1-A | V4 SQL（`TEXT NULL DEFAULT NULL AFTER context_json`，无索引）+ MigrationTest 断言（V1–V4、列可空位于 context_json 后、无索引、旧式 insert 为 null） | Stage 5 `mvn test` 的 MigrationTest |
| 1.2 | W1-B | 4 个配置键（`AgentToolRouteMode` 枚举 + `AgentProperties` 校验 0..2 / 1..86400 / 0..20 + yml + `.env.example` + `docs/agent-deploy.md` 4 行表 + V4/回退说明）+ 属性绑定/校验测试 | Stage 5 `mvn test` 属性测试 |
| 2.1 | W2-A | 选择器（基础只读集 / 分组扩展 / 写意图三态 / 两类补发 / full / explainOnly）+ 表驱动单测 | 评审抽查 + Stage 5 `mvn test` |
| 2.2 | W3-A | 选择器接入 `AgentRunLoop`（`buildToolSpecs` 按名构建、每步决策、早退补写 `tool_route_json`、A/B 补发、`writeLocked`→`EXPLAIN_ONLY`）+ `allowedToolNames` 守卫（`TOOL_NOT_ALLOWED` 不建审计）+ Journal（≤16 条、≤16000 字符）+ 集成测试 | 评审 + 集成审计 + `mvn test` |
| 2.3 | W3-B | full 模式与 v1 逐项等价、不补发；纯查询无写工具；SSE 事件与动作预览/确认不变（`AgentToolRoutingFullModeApiTest` + 既有 `AgentRuntimeApiTest` 回归） | 评审 + `mvn test` |
| 3.1 | W2-B + W3-A | meta 生命周期三字段写入（`completeText` + `AgentClarificationMetaCodec`）；`turnIndex` 计数（`countUserTurns`）；Loader 六步判定（最近一条 ASSISTANT → 结构 → 字段完整 → TTL → 轮次 → 话题/指代）；单测 | 评审 + `mvn test` |
| 3.2 | W3-B | 候选失效后 Policy 不拦截（`AgentClarificationPolicyTest`）；合法对象照常生成预览/引导卡与历史 meta 保留（`AgentClarificationLifecycleApiTest`，含 full 模式仍执行生命周期） | 评审 + `mvn test` |
| 4.1 | W3-C | `tool_routing` 类别 + T01–T03/L01–L02 用例 + 判定键 `assistantMetaClarificationLifecycleValid` / `assistantMetaClarificationTopicGroup` + README 更新 | Stage 5 `node --dry-run`（退出码 0） |
| 4.2 | Stage 5 | 真实模型金标评估实跑与归档；无模型密钥时标 blocking handoff | 证据归档 / 用户确认 |
| 4.3 | Stage 5 | `agent-streaming-output` 4.1 全量回归与勾选 | `mvn test` + `pnpm test` 退出码 |
| 5.1 | Stage 5 | `mvn -B test` / `mvn -B package` / `pnpm test` / `pnpm build` | 退出码 0 |
| 5.2 | Stage 5 | `full → selective` 部署与回退验证、发布/回滚步骤记录 | 用户确认 / handoff |

## 风险与兜底

- Wave 2 并行存在「选择器签名 × Loader 调用」契约耦合 → 签名已在上面硬冻结；Stage 5 编译若暴露不匹配，只允许改调用侧适配，不改语义。
- Wave 3-B 测试按冻结合约静态编写，若 runtime 有偏差 → 返工归入 W3-A 或测试侧，评审记录。
- `AgentRuntimeApiTest` 既有断言若与新下发集合冲突 → 只改断言以对齐路由语义，不改事件协议（在 W3-A 中覆盖并回报）。
- 4.2 真实模型评估依赖本机密钥/网络 → 拿不到即 blocking handoff，不静默跳过。
