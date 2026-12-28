# agent-v2-accuracy-orchestration 问题账本

> Change：`agent-v2-accuracy-orchestration`
> 需求来源：OpenSpec change（proposal / specs / design / tasks 已确认）
> 账本建立：2026-12-27

| 编号 | 问题 / 决策 | 结论 | 来源 | 状态 |
|---|---|---|---|---|
| Q1 | 执行编排模式与档位 | 用户回复「执行」进入完整接力；按重档执行（含 V4 DDL 新列 + 后端多模块 + 评估脚本），走详设 → 卡点② → 波次实现 → 交叉评审 → 集成审计 → 构建 → 卡点④。 | 用户 2026-12-27；sdd-orchestrator §4/§5 | 已闭环 |
| Q2 | 第二版范围 | 仅做 B4 质量闭环 + B2 澄清候选生命周期 + B1 工具按需下发；不做 B3 多步计划续接（拆 v2.1）；不新增/升级 `ActionKind`，不改业务规则与前端交互。 | 用户在 explore 阶段选「b」与「按推荐」；OpenSpec proposal | 已闭环 |
| Q3 | 参考代码锚点 | 沿用探索阶段已确认锚点：后端 `AgentRunLoop.buildTools/execute`、`AgentToolRegistry.forArea/byType`、`AgentToolGroup`、`AgentToolCallExecutor.execute`、`AgentClarificationLoader.loadBefore/parse`、`AgentClarificationPolicy.assertReferenceAllowed`、`AgentRun`、`AgentProperties`；测试 `AgentRuntimeApiTest` 等；评估脚本 `scripts/agent-eval`。 | 用户 2026-12-27 确认沿用；openspec-explore 已查阅 | 已闭环 |
| Q4 | 工具路由实现方式 | 规则驱动确定性选择器，不额外调用模型做意图分类；基础只读保底 + 分组扩展 + 写意图门控；二阶段补发最多 2 次；`APP_AGENT_TOOL_ROUTING_MODE` 默认 `selective`，可切 `full` 回退。 | OpenSpec design D1/D5 | 已闭环 |
| Q5 | 澄清候选失效口径 | 候选绑定 `createdAt`/`turnIndex`/`topicGroup`；默认 TTL 600 秒、仅下一轮有效（1 轮）、话题冲突即失效；失效不删除历史 `meta_json`。 | OpenSpec design D3 | 已闭环 |
| Q6 | 下发清单持久化 | 新增 Flyway V4 给 `agent_run` 增加可空 `tool_route_json`，不改既有列/数据；DDL 在卡点②单独确认。2026-12-27 用户回复「通过」：详设 + DDL 均通过。 | OpenSpec design D2；卡点②用户确认 | 已闭环 |
| Q7 | 质量门禁口径 | 真实模型金标评估为发布前必做项并归档报告，不设为 CI 硬门；工具链单测与前后端全量测试仍为必跑；6.3/4.1 收尾在 tasks 4.2/4.3。 | OpenSpec design D4 | 已闭环 |
| Q8 | 范围变更 | 本变更为后端 + 迁移 + 评估脚本，无前端页面/交互改动，前端设计门不触发；仅由后端设计子代理产出详设与 DDL 草案。 | OpenSpec proposal Impact | 已闭环 |
| Q9 | 详设 §10 六个待确认项 | 随卡点②「通过」按默认执行：①`docs/agent-deploy.md` 按现结构追加 4 行与回滚/迁移说明；②补发上限校验 `0..2`；③空匹配 + 明确指代词视为延续候选话题；④旧格式 meta 缺生命周期字段即失效、不清理历史；⑤评估脚本不扩展运行详情字段；⑥替换全部 `loadBefore` 调用点为新签名。 | 用户 2026-12-27 卡点②「通过」 | 已闭环 |
| Q10 | Loader 话题判定如何获取 `AgentArea` | 详设 `loadBefore` 5 参签名不含 area；实现细节：选择器新增重载 `detectGroups(AgentPageContext, String)` 做与区域无关的关键词/页面线索判定，`detectGroups(AgentArea, ...)` 保持；Loader 用无 area 重载做话题一致性判定。不改需求与签名契约。 | 编排层实现裁决（详设 §4.2/§5.3 落地细节） | 已闭环 |
| Q11 | 卡点③ 评审 🟡 处理 | ①Worker 轮次计数改用 `countUserTurnsOrNull`，失败写 `turnIndex=null`；②补发前置 `withinExpansionBudget`（step<maxSteps、now<deadline、toolCalls<maxToolCallsPerRun）；③详设记 D21/D22 对齐 `List<ToolOutcome>` 与 `EXPANSION_TEXT:<GROUP>`；④测试补「取消后不补发」与「超轮次失效」两段。 | 编排层返工（依据 review-backend/review-tests-eval） | 已闭环 |

| Q12 | Stage 5 构建门与 3 个既有失败 | 用户卡点④ 选「顺手修复这两个测试」。修复后 `mvn -B test` 462/462 全过、退出码 0；`mvn -B package -DskipTests` 成功。根因：①`AgentSchemaMigrationTest` 因 MySQL 5.7 `column_type` 带整数显示宽度（`bigint(20)`），断言归一化 `normalizeType`；②③`ActionLockedTimeIntegrationTest` 固定日期 `T0=2026-12-23` 已被真实系统时钟（`AgentActionService.getOwned()` 用 `DateTimeUtil.now()`）判为过期，改为取未来最近一个 23:59:30。生产代码混用可注入 `Clock` 与系统时钟的问题仅记录不改。 | 用户 2026-12-27 卡点④ 选择；编排层实跑 | 已闭环 |
| Q13 | tasks 4.2 真实模型评估 / 5.2 部署 | 本机无 `APP_AGENT_API_KEY`（无 `.env`），4.2 金标实跑无法执行；5.2 需部署到目标环境并验证 `APP_AGENT_TOOL_ROUTING_MODE` 切换，由用户执行。两项不勾选，按 `docs/agent-deploy.md` 收尾。 | 编排层环境核查 | 已闭环（handoff） |

## 新问题

（后续任何阶段新问题按 Q9、Q10…回写；子智能体不得直接问用户。）
