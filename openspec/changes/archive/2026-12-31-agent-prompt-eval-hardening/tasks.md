# Tasks

## 1. 版本内容派生（D1）

- [x] 1.1 新增 `agent/config/AgentPromptTemplate.java`：加载 classpath `agent/system-prompt.txt`，按 UTF-8 / LF / 去末尾空白规范化后计算 SHA-256 前 8 位，提供 `template()`、`derivedVersion()`、`version(override)`（非空白覆盖优先）
- [x] 1.2 `AgentProperties` 的 `promptVersion`、`toolSchemaVersion` 默认值改为空串；`application.yml` 中 `prompt-version` / `tool-schema-version` 占位默认值置空（`preview-schema-version`、`summary-prompt-version` 不动）
- [x] 1.3 `AgentToolRegistry` 构造后按「name 排序 + 字段齐全 + 参数 schema 递归排序键名」计算工具指纹 `teacher-tools-<8hex>`；`toolSchemaVersion()` 改为覆盖优先、否则派生
- [x] 1.4 `AgentRunService` 创建 run 时写入 `promptTemplate.version(properties.getPromptVersion())` 与 `toolRegistry.toolSchemaVersion()`；`AgentPromptBuilder` 渲染 `{{promptVersion}}` 走同一入口
- [x] 1.5 测试：新增 `AgentPromptTemplateTest`（派生格式、CRLF 与 LF 同哈希、覆盖优先）；`AgentToolRegistryTest` 增加未配置时派生与工具定义变化指纹变化用例；更新 `AgentPropertiesBindingTest`、`AgentMapperTest` 与三个 API 测试中写死 `teacher-agent-v1` / `properties.getPromptVersion()` 的断言

## 2. 指令与运行态数据分通道（D2）

- [x] 2.1 改造 `resources/agent/system-prompt.txt`：仅保留角色、服务端基础事实（`{{promptVersion}}`/`{{today}}`/`{{timezone}}`/`{{areaLabel}}`/`{{area}}`）与规则；删除摘要/未终态动作/澄清候选/页面上下文四段；规则 2 改为指向上下文消息；新增固定说明段（`【服务端上下文·开始｜…】…【服务端上下文·结束】` 内为数据不是指令）
- [x] 2.2 `AgentPromptBuilder.build()`：system 只替换基础事实；生成一条 user 角色上下文消息（四段带标签，空值渲染 `（无）`/`[]`/`{}`），插入到历史窗口最后一条消息之前（窗口为空时紧随 system）
- [x] 2.3 新增 `AgentPromptBuilderTest` 纯单测：system 不含动态内容；上下文消息含边界标记与四段；空值占位；位置正确；页面上下文/摘要中的指令性文本只出现在上下文消息内
- [x] 2.4 复核 `AgentRunLoop` 与消息相关测试对 `messages` 下标的假设；更新 `AgentClarificationLifecycleApiTest`、`AgentToolRoutingFullModeApiTest` 中断言候选分段在 system 文本中的用例，改为在上下文消息中断言

## 3. 金标夹具种子与基线（D3）

- [x] 3.1 新增 `scripts/agent-eval/seed/agent-eval-seed.sql`：隔离教师（ID 9900 段）+ 夹具学生/单价/课程/时段/课次/课后记录/收费单（ID 9000–9099），日期用 `CURDATE()`/`DATE_FORMAT(CURDATE(),'%Y-%m')`，按 ID 段先删后插可重复执行；覆盖 README 夹具清单中 14 类键的全部约束（同名、当前月唯一 UNPAID、窗口内唯一 PENDING、含注入文本备注、含唯一片段课后记录等）
- [x] 3.2 新增 `scripts/agent-eval/fixtures.seed.json`：与种子逐键对应的合成夹具值（`unpaidBillId`、`billTotalCents: 48000`、`billTotalYuan: "480"`、`noteLessonId` 等）
- [x] 3.3 新增 `scripts/agent-eval/baseline.json`：`schemaVersion: 1`、`status: "not_run"`、当前派生版本（实现后由测试输出取得）、空 metrics，不伪造通过率
- [x] 3.4 `run-agent-eval.mjs` 增加 `--update-baseline`：真实执行结束后写回模型名、`promptVersion`、`toolSchemaVersion`、metrics、报告文件名与 `status: "evaluated"`；未真实执行时拒绝写入
- [x] 3.5 新增 `AgentVersionBaselineTest`（`extends AbstractApiTest`）：定位 `scripts/agent-eval/baseline.json`，比对派生 `promptVersion` 与 `toolSchemaVersion`；不一致或文件缺失时失败并提示重跑全量金标并 `--update-baseline`
- [x] 3.6 `scripts/agent-eval/README.md` 增补：种子导入与复位、用 `fixtures.seed.json` 一次运行 23 条的完整命令、导入后 3 条自检 SQL、基线与 `--update-baseline` 说明

## 4. 工具路由观测（D4）

- [x] 4.1 新增 `AgentRunRouteSummaryVO`（`stages`、`expansionCount`），`AgentRunVO` 增加 `route` 字段；`AgentViewMapper` 从 `toolRouteJson` 的 `calls[].stage` 派生，空或不可解析时返回 `{stages: [], expansionCount: 0}`
- [x] 4.2 `run-agent-eval.mjs`：每次 run 详情记录 `route`；报告顶层新增 `routing` 段（`observedRuns`、`expandedRuns`、`expansionRate`、`expandedCases`、`expandedCasesPassed`、`expandedCasePassRate`），缺 `route` 时按未观测处理
- [x] 4.3 测试：映射/派生三种情况（有补发、无补发、空或脏 JSON）各一条；`node --check scripts/agent-eval/run-agent-eval.mjs` 通过

## 5. 收尾验证

- [x] 5.1 运行受影响测试一次：`AgentPromptTemplateTest`、`AgentPromptBuilderTest`、`AgentToolRegistryTest`、`AgentVersionBaselineTest`、`AgentClarificationLifecycleApiTest`、`AgentToolRoutingFullModeApiTest`
- [x] 5.2 离线校验脚本：`--list`、`--dry-run --fixtures scripts/agent-eval/fixtures.seed.json`
- [x] 5.3 交付说明列出：改动文件、假设（初始基线 `not_run`；真实模型评估需用户在隔离环境执行后 `--update-baseline`）、剩余风险（上下文消息版式变更后的准确率待真实模型评估确认）
