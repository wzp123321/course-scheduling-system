# Design

## Context

现有 `com.css.agent` 运行循环在 `AgentRunLoop.buildTools(area)` 中每步把区域全部工具（当前共 51 个）组装成 `AgentModelToolSpec` 传给模型；工具已按 `AgentToolGroup`（`STUDENT`/`TEACHING`/`FINANCE`/`WORKBENCH`/`GUIDANCE`）与 `ToolType`（`READ_ONLY`/`PREPARE`/`GUIDE`）分类，注册表启动时校验名称、schema、区域与类型。`AgentClarificationLoader.loadBefore` 取当前用户消息前最近 10 条内最后一条带 `meta_json.clarification` 的助手消息，`AgentClarificationPolicy` 只要候选非空即约束所有 `PREPARE`/`GUIDE` 的对象 ID 引用；`queryFingerprint` 已保存但未参与失效判定。运行记录含 `model`、`prompt_version`、`tool_schema_version`、`modelCalls`、`stepCount` 与用量；评估脚手架在 `scripts/agent-eval`（18 例 / 8 类），尚未实跑真实模型。业务写入、动作确认、SSE 事件协议与部署形态均保持不变。

## Goals / Non-Goals

**Goals:**

- 减少每轮工具 schema 体积，降低模型选错工具与误触发写准备的概率。
- 让澄清候选具备清晰的有效边界，避免旧候选跨话题误拦合法动作。
- 建立可重复的准确率评估与回归记录，为后续变更提供量化基线。

**Non-Goals:**

- 不新增 `ActionKind`、不把 `GUIDED` 升级为可执行、不引入多步计划状态或自动串联。
- 不引入向量检索、RAG、独立意图分类模型或新的中间件。
- 不改变业务 Service、动作预览/确认/幂等、SSE 事件类型与前端交互形态。

## Decisions

### D1 规则驱动的两阶段工具路由

在 `com.css.agent.tool` 新增确定性工具选择器，输入 `AgentArea`、`AgentPageContext`、当前用户消息与运行步数，输出本轮候选取工具子集。选择规则：

1. **基础只读集**：按区域给出最小必备查询工具（管理后台如 `student_search`、`lesson_list`、`bill_list`；工作台如 `today_lessons`、`workbench_overview`、`lesson_list`）。
2. **分组扩展**：按页面上下文与消息关键词/实体线索启用 `STUDENT`、`TEACHING`、`FINANCE`、`WORKBENCH`、`GUIDANCE` 组；例如提到账单/收入/退费时加 `FINANCE`，页面上下文含学生 ID 且问课次时加 `TEACHING`。
3. **写意图门控**：仅当识别出写意图时下发对应 `PREPARE`/`GUIDE` 工具；纯查询请求不下发任何写工具，从源头降低误写准备。
4. **二阶段补发**：若模型本轮未调用工具且文本表明需要未下发能力，或只读工具结果指向另一业务域（如查学生后问其账单），在下一步补发目标组工具；每次运行最多补发 2 次，仍受 `maxSteps`、`maxToolCallsPerRun`、`maxRunSeconds` 与配额约束。

`AgentToolCallExecutor` 的区域白名单、类型与 schema 校验保持原样：模型伪造未下发工具名一律拒绝，路由只影响"提供给模型什么"，不是授权依据。

*备选*：用小模型或规则外再调一次主模型做意图分类。会额外消耗一次模型调用与时限，且分类错误同样存在；本项目单人单机、固定 5 组，确定性规则更可控且可用假模型精确测试。

### D2 下发清单可追溯

新增 Flyway 迁移 `V4__agent_tool_route.sql`：给 `agent_run` 增加可空列 `tool_route_json`（`TEXT`），记录每次模型调用的 `{stage, groups, toolNames, reason}`；旧运行该列为 `null`。该列只写助手运行记录，不进入业务操作日志，不含模型输入原文或敏感字段。运行中每步调用前更新该列，便于按 `prompt_version`、`tool_schema_version` 与实际下发工具集合复现与对比评估失败样例。

### D3 澄清候选生命周期

扩展 `agent_message.meta_json.clarification` 结构（无 DDL 变更），增加 `createdAt`、`turnIndex`（会话内用户消息序号）与 `topicGroup`（产生候选的 `AgentToolGroup`）。`AgentClarificationLoader.loadBefore` 返回候选时依次校验：

- 距生成时间不超过 `APP_AGENT_CLARIFICATION_TTL_SECONDS`（默认 600 秒）；
- 距生成轮次不超过 `APP_AGENT_CLARIFICATION_MAX_TURNS`（默认 1 轮，即仅下一轮有效）；
- 当前消息话题与 `topicGroup` 不冲突（按 D1 的分组判定；不确定视为切换，候选失效）。

任一条件不满足即返回空上下文。`AgentClarificationPolicy` 无需改动：候选为空时自动不施加引用约束，写工具按对象归属与业务规则校验。候选失效不删除历史消息 `meta_json`，仅影响运行期解析，保证审计与历史可回看。

*备选*：在用户切换话题时显式写一条"清除候选"消息。会污染对话记录且依赖模型判断，不可靠；按时间与轮次保守失效更稳，且宁可让教师重新查询，也不误约束。

### D4 质量闭环与回归门禁

- 完成 `teacher-agent-assistant` 6.3：在隔离环境用固定中文金标集跑真实模型评估，登记模型名、`promptVersion`、`toolSchemaVersion`、用量、通过率、跳过项与失败样例；完成 `agent-streaming-output` 4.1 全量测试。
- 扩展 `scripts/agent-eval/golden-cases.json`：增加工具路由与候选失效类用例（跨话题旧候选失效后无候选办理、纯查询不下发写工具等），同步 `ACTION_KINDS` 与判定项；保持默认安全模式不调用确认。
- 门禁口径：修改 `prompt_version`、`tool_schema_version`、工具路由或澄清候选策略时，发布前必须跑一次金标评估并归档脱敏报告；因需隔离数据与真实模型，不设为 CI 硬门，工具链单测与后端 `mvn test`、前端 `pnpm test` 仍为 CI 必跑。

### D5 配置与回滚

新增可选配置：`APP_AGENT_TOOL_ROUTING_MODE`（`selective` 默认 / `full` 回退全量）、`APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS`（默认 2）、`APP_AGENT_CLARIFICATION_TTL_SECONDS`（默认 600）、`APP_AGENT_CLARIFICATION_MAX_TURNS`（默认 1）。线上异常时把路由模式切回 `full` 并重启即恢复 v1 下发行为；候选失效参数调大可放宽约束。无需回滚数据库列，新增列可空且旧代码忽略。

## Risks / Trade-offs

- [工具收敛导致漏工具、误判"不支持"] → 基础只读集保底 + 二阶段补发 + `full` 模式一键回退；金标评估增加跨模块用例验证。
- [纯查询不下发写工具导致教师需要多说一句] → 写意图关键词与页面上下文覆盖常见说法，识别不确定时保守下发对应 `PREPARE`/`GUIDE` 工具，仍由动作卡确认兜底。
- [候选失效过于激进导致多轮澄清需重问] → 默认 1 轮与 600 秒与 v1 "下一轮指代"口径一致；参数可调，且旧候选从未在服务端被当作授权依据。
- [下发清单增加运行期写库开销] → 每步一次轻量 UPDATE，与既有 `stepCount` 更新合并为同一条语句；不写模型原文。
- [真实模型评估仍未实跑] → 把评估作为发布前必做项并明确跳过不算通过；无真实评估时不宣称准确率提升。

## Migration Plan

1. 部署后端时执行 `V4__agent_tool_route.sql`，仅给 `agent_run` 增加可空列，不修改既有表与数据；保持 `APP_AGENT_ENABLED=false` 验证原接口无回归。
2. 启用 `APP_AGENT_TOOL_ROUTING_MODE=full` 先验证新旧下发行为等价，再切 `selective` 灰度观察工具调用与回答质量。
3. 在隔离环境跑真实模型金标评估与全量测试，归档报告后再面向教师启用候选失效与 `selective` 默认配置。
4. 回滚：切回 `full` 或把 `APP_AGENT_ENABLED=false`；新列与既有业务数据无需删除，已确认动作不受影响。
