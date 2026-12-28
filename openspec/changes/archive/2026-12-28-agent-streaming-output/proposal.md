# Proposal

## Why

线上第一版教师助手已部署并接通 DeepSeek，但模型适配器固定 `stream: false`，前端只收到运行阶段进度事件，最终回答一次性整段出现。用户要求改为逐字流式输出，使助手对话观感与主流对话产品一致。

## What Changes

- 模型适配器改为 OpenAI 兼容流式请求（`stream: true`），增量解析 `choices[0].delta.content`，并按 `index` 拼接流式 `tool_calls` 分片后沿用现有严格参数校验。
- 新增 `message.delta` 运行时事件：文本增量按字符阈值/时间间隔聚合后写入 `agent_run_event` 并实时经 SSE 推送，保持 `seq` 连续与 `Last-Event-ID` 补发语义。
- 运行循环与容错包装器接入流式回调：一旦已向用户推出文本增量，本次模型调用不再重试；取消、超时、配额中断时立即终止上游流且不落最终助手消息。
- 前端事件白名单、payload 校验、类型定义、状态 store 与消息列表接入临时流式气泡与自动滚动；`message.completed` 到达后以正式消息覆盖临时文本。
- 保留 `AgentModelClient.complete(request)` 非流式默认方法与流式重载，既有脚本化假模型与测试替身无需迁移。
- 重新构建前后端制品并替换线上部署，用真实 DeepSeek 验证流式事件与页面观感。

**BREAKING**：SSE 新增 `message.delta` 事件类型；旧前端忽略未知事件可继续工作，但看不到流式效果。

## Capabilities

### New Capabilities
- `agent-assistant`: 教师助手运行事件流与回答文本增量输出（沿用 `teacher-agent-assistant` 的能力路径，归档后合并为同一能力规格）

### Modified Capabilities

## Impact

- 后端：`com.css.agent.model.*`、`com.css.agent.runtime.*`；`agent_run_event.event_type` 注释补充 `message.delta`，无 DDL 变更。
- 前端：`src/api/agent.ts`、`src/types/agent.ts`、`src/stores/agent.ts`、`src/components/agent/AgentMessageList.vue`、`src/components/agent/AgentDrawer.vue`。
- 部署：线上 jar 与前端 dist 替换、后端重启一次；`deploy/nginx.conf` 已有 `/api/agent/` SSE 禁缓冲段，无需改动。
- 性能与成本：单次回答按 32 字符 / 80ms 聚合后约新增 15–30 条事件，模型 token 用量与配额口径不变。
