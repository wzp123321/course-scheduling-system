# Proposal

## Why

教师助手的工具面、数据边界与确认语义已成型，但「它是否没变笨」目前缺少可复现的证据，且版本追溯靠人工维护：

- 23 条中文金标中只有 6 条无夹具用例实跑通过，其余 17 条因隔离夹具缺失无法执行，等于实际门禁只有 6 条。
- `prompt_version` / `tool_schema_version` 由 `application.yml` 写死默认值（`teacher-agent-v1` / `teacher-tools-v1`），修改提示词或工具定义忘记改版本时会静默错归因。
- 系统提示把摘要、未终态动作、澄清候选、页面上下文与稳定规则拼在同一个 system 字符串里，指令与动态数据在结构上没有隔离。
- 工具路由发生二阶段补发时缺少可观测指标，补发是否必要、补发后是否成功无从判断。

## What Changes

- **版本内容派生**：`prompt_version` 取 `system-prompt.txt` 规范化内容的 SHA-256 前 8 位，`tool_schema_version` 取全部已注册工具定义规范化内容的 SHA-256 前 8 位；仅显式配置可覆盖，`application.yml` 不再预置固定版本字面量；运行记录保存解析后的版本。
- **金标评估闭环**：新增可重复执行的隔离夹具种子 SQL 与配套夹具文件，23 条金标一条命令全量运行；新增评估基线 `baseline.json` 与离线版本一致性检查（单测）：提示词或工具定义变化后基线未更新即失败并提示重跑评估。
- **指令与数据分通道**：system 只保留稳定规则与服务端基础事实（日期、时区、区域、提示版本）；摘要、未终态动作、澄清候选、页面上下文移入带边界标记的独立上下文消息，紧邻当前用户消息之前送入。
- **工具路由观测**：运行详情返回工具路由摘要（阶段、是否补发、补发次数）；评估报告新增 `routing` 汇总段（补发发生率、补发运行通过率）。**不改**关键词路由策略本身。

不在范围：不新增工具、动作或业务功能；不重写工具路由选择器；不改确认语义、业务规则与数据库结构；不回填历史运行的版本字符串。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `agent-assistant`：新增「提示词与工具 schema 版本由内容派生」「运行上下文与系统指令分通道」「工具路由补发指标」三项要求；修改「准确率回归门禁」（隔离夹具一键全量运行、评估基线、离线版本一致性检查）。

## Impact

- 后端：`com.css.agent.config.AgentProperties`、`runtime.AgentPromptBuilder`、`runtime.AgentRunLoop`（消息插入位置）、`tool.AgentToolRegistry`（工具 schema 指纹）、`service.AgentRunService`（写入解析后的版本）、`vo.AgentRunVO` / `service.AgentViewMapper`（路由摘要）；新增版本解析组件；资源 `agent/system-prompt.txt`、`application.yml`。
- 评估脚本与数据：`scripts/agent-eval/` 新增 `seed/`（夹具种子 SQL）、`fixtures.seed.json`、`baseline.json`；`run-agent-eval.mjs` 增加 routing 汇总与 `--update-baseline`。
- 测试：新增 `AgentPromptBuilderTest`、`AgentVersionBaselineTest`；更新 `AgentClarificationLifecycleApiTest`、`AgentToolRoutingFullModeApiTest`（断言系统提示分段的用例）与 `AgentPropertiesBindingTest`、`AgentToolRegistryTest`、`AgentMapperTest`（写死 `teacher-agent-v1` / `teacher-tools-v1` 的断言）。
- 前端与接口契约：运行详情 VO 增加只读摘要字段，不删除或改变既有字段；前端无需改动。
