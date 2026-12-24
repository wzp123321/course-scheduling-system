# Design

## Context

当前后端模型适配器 `OpenAiCompatibleAgentModelClient` 固定 `stream: false`，用 `RestClient.body(String.class)` 一次性等待完整 JSON；`AgentResilientModelClient` 在其外层提供超时/限流/5xx 重试与熔断；`AgentRunLoop` 是唯一调用点。

事件链路以数据库为序号真源：`AgentRunEventService.append()` 在 per-run 锁内取 `maxSeq(runId) + 1` 写 `agent_run_event`，随后 `publishAfterCommit()` 交给 `AgentEventStreamService.publish()`；`subscribe()` 用 `Last-Event-ID` 补发漏掉的事件。前端 `src/api/agent.ts` 要求每条事件信封含正整数 `seq`，`src/stores/agent.ts` 检查序号连续性，出现缺口即中断并重连补发。`deploy/nginx.conf` 已对 `/api/agent/` 关闭缓冲。

## Goals / Non-Goals

**Goals:**
- 让 DeepSeek 生成的回答文本以增量事件逐段到达页面，观感接近逐字输出。
- 不破坏既有事件序号、断线补发、显式确认、配额结算、取消与超时语义。
- 既有脚本化假模型与测试替身零迁移即可继续运行。

**Non-Goals:**
- 不改动工具调用对模型与前端的既有协议形态，不新增前端可点击的流式工具参数展示。
- 不改变业务动作、权限与数据出域策略，不改提示词与工具 schema。
- 不改动 `scripts/agent-eval` 金标脚本与既有事件表结构。

## Decisions

### 1. `message.delta` 落库并分配连续 seq
选择让增量事件走既有 `AgentRunEventService.append()`，与 `run.started` / `message.completed` 共用 `seq` 与 `Last-Event-ID` 补发机制。

- **理由**：前端事件解析器、连续性校验、断线重连全部无需放宽，序号仍是单一真源；断线期间未看到的增量可在重连后补齐，最终仍由 `message.completed` 定稿。
- **备选（否决）**：瞬时事件不落库、不带 seq。虽然省 DB 写入，但要放宽前端信封校验、定义无序号事件与补发/缺口判定的边界，改动面与回归风险更大。
- **代价**：单轮新增约 15–30 条事件，由下方聚合阈值控制，且受既有保留期清理覆盖。

### 2. 增量聚合阈值与冲刷点
模型每返回一个 `delta.content` 不立即落库，而是按 **32 字符或 80ms** 先到者 flush 一次 `message.delta`；空增量跳过；在工具调用开始、模型响应结束、取消或超时前强制 flush 剩余缓冲。阈值与间隔作为 `AgentProperties` 默认值，可由环境变量覆盖。

- **理由**：DeepSeek 通常按 token 分片，逐帧落库会产生数百条事件；32 字符/80ms 在单人单机场景下观感连续，DB 与 SSE 开销可控。
- **备选（否决）**：固定按 token 帧推送（事件过多）；固定按整句推送（中文无稳定句界，延迟不可控）。

### 3. 模型客户端接口向后兼容
`AgentModelClient` 保留 `complete(AgentModelRequest)` 为默认非流式方法，新增 `default AgentModelResponse complete(AgentModelRequest, Consumer<String> onDelta)` 默认委托前者；`AgentRunLoop` 调用带回调版本。真实适配器覆写流式版本，`AgentResilientModelClient` 覆写带回调版本。

- **理由**：21 个后端测试类、假模型与评估脚本无需改动，流式专用行为用新增测试覆盖。
- **备选（否决）**：直接把所有实现改成流式接口，会牵动大量既有测试替身。

### 4. 流式 HTTP 读取与中断
`OpenAiCompatibleAgentModelClient` 的流式路径改用 JDK `HttpClient.sendAsync` + 按行读取响应体，替代 `RestClient.body(String.class)`；保持 `followRedirects(NEVER)`、连接超时与异常到 `AgentModelErrorKind` 的映射不变，请求体增加 `"stream": true` 与 `"stream_options": {"include_usage": true}`。增量到达时重置读空闲看门狗，整次请求仍受 `modelTimeoutMs` 与运行 `deadline` 约束；取消或超时时 `cancel(true)` 中断上游流。

- **理由**：RestClient 的一次性正文读取无法边收边推；JDK HttpClient 的异步流可主动取消，且不引入新依赖。
- **备选（否决）**：引入 WebClient/Reactor，会与当前单体同步运行模型产生额外并发范式。

### 5. 流式响应解析与工具调用拼接
逐行解析 `data:` 帧，遇 `[DONE]` 结束：`choices[0].delta.content` 交给增量回调；`choices[0].delta.tool_calls[]` 按 `index` 累积 `id`、`function.name` 与 `function.arguments` 分片；末帧 `usage`（若有）采纳，否则保留 `null` 由 `AgentTokenEstimator` 兜底。流结束后按现有非流式 `parse()` 同一套规则校验拼装结果（参数必须是 JSON 对象、id/name 非空、id 不重复、数量不超上限）。

- **理由**：工具调用的参数分片属于模型内部协议，前端只关心 `tool.started` / `tool.completed` 与动作卡；复用既有校验避免流式与非流式行为漂移。
- **备选（否决）**：把工具参数分片也作为 `message.delta` 推送，会污染对话文本并暴露内部协议。

### 6. 已推增量后禁止重试
`AgentResilientModelClient` 在 `onDelta` 首次被调用后置位 `deltaEmitted`；该次调用后续异常直接抛出，不再进入重试循环；熔断与成功计数仍按既有规则维护。

- **理由**：重试同一请求会把同一段回答重复推给用户，且无法撤回已显示的增量。
- **边界**：重试只允许发生在尚未推送任何增量之前（如首字节前连接失败）。

### 7. 前端临时流式气泡
`src/stores/agent.ts` 新增 `streamingText` 与 `streamingRunId`：`message.delta` 追加文本，`message.completed` 清除临时态并 upsert 正式消息，`run.failed` / `run.cancelled` / 切换会话 / 开始新运行均清除。`AgentMessageList.vue` 在消息尾部渲染临时助手气泡（带「生成中」标记），内容变化与消息数量变化都触发自动滚动到底部；`src/api/agent.ts` 的 `KNOWN_EVENTS` 与 `isValidEventPayload()` 增加 `message.delta` 校验（`delta` 为字符串）。

- **理由**：不把半成品文本写进 `messages`，避免与分页加载、消息 ID、历史持久化混在一起；`message.completed` 到位后天然去重。
- **备选（否决）**：用负数 ID 伪造临时消息插入 `messages`，会污染消息总数与分页计数。

### 8. 安全与载荷最小化
`message.delta` 的 payload 仅含增量文本 `delta`；信封沿用 `runId` / `seq` / `type` / `createdAt`。`AgentRunEventService` 不写提示词、工具原文或密钥的既有约束不变；旧前端遇到未知事件类型按现有白名单机制忽略，仍凭 `message.completed` 正常显示。

## Risks / Trade-offs

- [风险] `agent_run_event` 单轮事件数上升 → [缓解] 32 字符 / 80ms 聚合，且既有保留期清理任务覆盖事件表。
- [风险] 流式工具调用分片拼接与非流式校验不一致 → [缓解] 共用同一套参数校验规则，补分片、多调用、非法 JSON、超限等单测。
- [风险] 增量推送后流中断，页面残留半截文本 → [缓解] `run.failed` / `run.cancelled` 时前端清除临时气泡并显示既有错误提示，数据库不落半截消息。
- [风险] JDK HttpClient 超时语义与 RestClient 不同 → [缓解] 增量到达重置读空闲看门狗，并受 `modelTimeoutMs` 与运行 `deadline` 双重封顶。
- [风险] 供应商忽略 `stream_options.include_usage` → [缓解] 该字段可选，usage 缺失时回退 `AgentTokenEstimator` 估算，配额结算行为不变。

## Migration Plan

1. 完成后端与前端单测、全量测试及构建。
2. 线上先备份 `/opt/course-scheduling`、`course_scheduling` 数据库与 systemd/Nginx 配置到 `/opt/backup/course-scheduling-<时间戳>/`。
3. 替换 jar 与前端 dist，重启 `course-scheduling.service`；无 Flyway 新迁移，业务数据不改。
4. 用真实 DeepSeek 跑一轮只读问答，确认 SSE 连续出现多条 `message.delta`、页面逐段增长、`message.completed` 与 `run.completed` 正常收尾。
5. 若验证失败，将备份的 jar 与前端目录移回并重启，即可回滚。
