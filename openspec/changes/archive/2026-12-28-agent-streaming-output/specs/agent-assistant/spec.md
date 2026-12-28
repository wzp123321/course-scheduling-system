# Spec Delta

## Purpose

教师助手在生成回答时以增量方式向用户呈现文本，保持既有 SSE 事件序号、断线补发、工具调用与显式确认语义不变。

## ADDED Requirements

### Requirement: 回答文本增量推送
系统 SHALL 在模型生成回答文本期间推送 `message.delta` 事件，使客户端逐段显示内容；`message.completed` MUST 仍携带完整文本并作为唯一持久化的助手消息。

#### Scenario: 正常流式回答
- **WHEN** 用户发起一次纯文本问答且模型开始返回文本增量
- **THEN** 客户端在收到 `message.completed` 之前持续收到多条 `message.delta`，随后收到含完整文本的 `message.completed` 与 `run.completed`

#### Scenario: 无文本的答案
- **WHEN** 本轮模型只返回工具调用或引导动作而不生成文本
- **THEN** 不推送 `message.delta`，原有 `tool.started`、`action.proposed`、`guided.proposed` 与终态事件照常发生

### Requirement: 增量事件聚合与顺序
`message.delta` SHALL 按字符阈值或时间间隔聚合推送，空增量 MUST 不推送；在工具调用开始、模型响应结束或运行终止前 MUST 冲刷已缓冲文本，且增量顺序与模型生成顺序一致。

#### Scenario: 缓冲冲刷
- **WHEN** 已缓冲不足阈值的文本片段而模型随即结束或转入工具调用
- **THEN** 系统先推送剩余文本的 `message.delta`，再推送后续工具或终态事件

### Requirement: 事件序号与断线补发兼容
`message.delta` MUST 与既有持久化事件共用同一运行内连续递增的 `seq`，并支持以 `Last-Event-ID` 补发；客户端重连后 MUST 不重复、不丢失最终助手消息。

#### Scenario: 流式过程中断线重连
- **WHEN** 客户端在收到若干 `message.delta` 后断开 SSE 并按最后序号重连
- **THEN** 服务端按序号补发未收到的事件，随后继续推送新增量，最终 `message.completed` 仅出现一次

### Requirement: 流式工具调用拼接
模型流式返回的工具调用参数分片 MUST 按调用索引完整拼接后沿用既有参数与数量校验；工具参数分片 MUST NOT 作为 `message.delta` 推送给用户，工具执行与动作预览确认语义不变。

#### Scenario: 流式工具调用
- **WHEN** 模型以多个分片返回 `tool_calls` 的函数名与 JSON 参数
- **THEN** 系统拼接后执行合法工具并发出 `tool.started` / `tool.completed`，参数分片不出现在对话文本中

#### Scenario: 非法工具参数
- **WHEN** 拼接后的工具参数不是合法 JSON 对象或调用数量超过上限
- **THEN** 系统按既有模型响应非法处理，不执行工具，运行以 `AGENT_MODEL_UNAVAILABLE` 失败

### Requirement: 流式中断与不可重试边界
一旦向用户推送过文本增量，本次模型调用 MUST NOT 重试；取消、超时、配额不足或上游流中断时 MUST 停止读取上游流、不落最终助手消息，并以既有终态事件收尾。

#### Scenario: 流式生成中取消
- **WHEN** 已收到至少一条 `message.delta` 后用户取消运行
- **THEN** 系统终止上游模型流，不写入助手消息，推送 `run.cancelled`，页面清除临时流式内容

#### Scenario: 流式生成中上游错误
- **WHEN** 已推送增量后上游模型连接异常或超时
- **THEN** 系统不重试该次调用，不落最终消息，推送 `run.failed` 并给出既有不可用提示

### Requirement: 前端流式呈现
前端 SHALL 在收到 `message.delta` 时显示临时助手气泡并跟随内容自动滚动；`message.completed` 到达后 MUST 以正式消息替换临时气泡，运行失败、取消或切换会话时 MUST 清除临时气泡。

#### Scenario: 逐段显示与定稿
- **WHEN** 客户端依次收到 `message.delta`、`message.completed`
- **THEN** 对话区先显示增长中的临时文本，定稿后仅显示一条正式助手消息，不出现重复段落

### Requirement: 事件载荷最小化与兼容性
`message.delta` 载荷 MUST 仅包含增量文本与运行标识，不含密钥、提示词、工具结果或完整模型请求；不识别该事件的旧客户端 MUST 忽略它而不破坏既有事件流解析。

#### Scenario: 旧客户端兼容
- **WHEN** 旧版前端连接包含 `message.delta` 的运行事件流
- **THEN** 旧版前端忽略未知事件，仍可依据 `message.completed` 与终态事件正常显示完整回答
