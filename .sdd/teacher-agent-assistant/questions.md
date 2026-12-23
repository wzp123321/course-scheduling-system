# teacher-agent-assistant 问题账本

> Change：`teacher-agent-assistant`
> 需求来源：OpenSpec change（proposal / spec / design / tasks 已由用户确认并补充）
> 账本建立：2026-12-23

| 编号 | 问题 / 决策 | 结论 | 来源 | 状态 |
|---|---|---|---|---|
| Q1 | 第一版业务范围 | 仅做已确认范围：只读查询、低风险动作预览确认、高风险操作只引导；不做自动排课、收入预测、主动推送、图片/语音、账号密码操作、绕过规则或直接改账务金额。不再扩大第一版功能。 | OpenSpec proposal/spec；用户在探索阶段确认“第一版暂时就做这么多功能” | 已闭环 |
| Q2 | “标记已收”是否可执行 | 保留为可执行动作，按资金动作收紧：预览展示账单号、学生、月份、服务端计算的金额、当前状态、收款日期；确认时重算 `impact_digest`，任意可见影响变化即 `STALE` 不写；确认不能修改金额或日期。 | 用户答复“可执行”；design D4/D5、spec 低风险预览/执行校验 | 已闭环 |
| Q3 | 教师未指定收款日期时的默认值 | 默认服务端当天，并在预览中明确标注；要改日期须重新发起预览生成新动作。 | design D4 提案，用户答复“动手”确认落盘 | 已闭环 |
| Q4 | “显式确认”的边界 | 只有点击动作卡上的确认按钮才构成确认；对话中输入“确认/可以”不触发；关闭抽屉、刷新或切页签不取消仍有效的待确认动作；仅显式取消、过期、新动作覆盖或 `STALE` 结束。 | 补充进 design D5/D9、spec 显式确认后执行；用户确认落盘 | 已闭环 |
| Q5 | 高风险动作范围 | 修改已有收费标准、暂停/恢复/结课/退课/复课、撤销已收、标记退费已退、标记未挂账退款已转账、批量资金/批量学生状态操作只引导原流程，不生成可执行动作。 | OpenSpec proposal/spec；设计阶段已确认 | 已闭环 |
| Q6 | 执行编排模式 | 用户明确选择“轻量接力”；核对后发现本变更新增 6 张表并含 DDL、且跨前后端，按 sdd-orchestrator §12.5 降级不适用，**升级为完整接力**，需求范围不重开。 | 用户 2026-12-23 “轻量接力”；sdd-orchestrator §12.5 | 已闭环（已向上说明） |
| Q7 | 参考代码锚点 | 后端参考现有 `student` / `slot` / `schedule` / `lesson` / `billing` / `workbench` 的 Service、`common.security.CurrentTeacher`、`OperationLogger`、`SourceClientFilter`；前端参考 `api/request.ts`、`stores/auth.ts`、`layouts/AdminLayout.vue`、`layouts/WorkbenchLayout.vue`。 | openspec-explore 阶段已实际查阅并用 `git show` 读明文；本账本记录以复用 | 已闭环 |
| Q8 | 动作确认后 run 是否迁移 | run 只表示模型生成阶段；生成出待确认动作后停在 `WAITING_CONFIRMATION`，动作确认/取消/过期/`STALE` 均不回写 run。前端停止轮询 run，改为单独轮询 action 到终态。 | 后端详设第 9 章技术裁决；不改变业务需求 | 已闭环 |
| Q9 | 是否接受新增 SSE 事件名 | 接受 `run.waiting_confirmation`、`run.cancelled`，引导成功发 `run.completed`；这些事件之后关闭事件流。 | 后端详设 6.7/第 9 章；design D8 允许“至少包括” | 已闭环 |
| Q10 | 详设补充列命名 | 采用 DDL 详设列名：`agent_action.target_type/target_id`、`agent_conversation.purged_at`、`agent_message.action_id`、`agent_tool_call.arguments_digest/object_ids_json/data_categories`、`agent_run.reserved_tokens`。 | 后端详设第 9 章；D7 未固定列名，属实现细节 | 已闭环 |
| Q11 | 页面上下文 `routeName` 口径 | 前后端统一用现有 Vue Router 的 `route.name` 白名单：`admin-dashboard/admin-students/admin-schedule/admin-lessons/admin-slots/admin-bills/admin-refunds/admin-subjects/workbench-home`；不用 path/标题。已核对 `src/router/routes.ts`。 | 前端详设 10.9；后端详设 6.3 已同步 | 已闭环 |
| Q12 | `LESSON_DAILY` / LEAVE 的 `LESSON_CORRECT` 引导 | 不猜写动作类型：`LESSON_DAILY` 仅滚动定位到原课次行，由教师点原有完成/部分/请假按钮；`LESSON_CORRECT` 仅在唯一合法目标可确定时打开原弹窗，否则只开课次详情。首版不扩 guide 参数。 | 前端详设 10.9 裁决；符合“引导不代执行” | 已闭环 |
| Q13 | 未挂账退款引导按 ID 定位 | 前端用现有分页列表逐页查找 `refundPendingId` 并校验状态后打开原“已转账”弹窗；不新增按 ID 只读接口，不取第一页猜行；size≤100。 | 前端详设 10.9 裁决 | 已闭环 |
| Q14 | SSE 心跳看门狗 | 前端固定 45 秒（默认 15 秒心跳的 3 倍）；首版不向 `AgentStatusVO` 加字段；部署保持心跳<45 秒，超出时前端用 Last-Event-ID 无害重连。 | 前端详设 10.9 裁决 | 已闭环 |
| Q15 | 卡点②：详细设计是否通过 | 用户选择“通过详设”。后端、接口契约、前端详设按 `design-detail.md` 冻结进入实现。 | 用户 2026-12-23 回复 ask_user_question | 已闭环 |
| Q16 | 卡点②：独立 DDL 是否通过 | 用户单独选择“通过 DDL”。按 `ddl/agent-assistant.sql` 起草 V3 迁移与对应实体；后续若发现阻塞需回账本。 | 用户 2026-12-23 回复 ask_user_question | 已闭环 |

## 新问题

（后续任何阶段新问题按 Q17、Q18…回写；子智能体不得直接问用户。）
