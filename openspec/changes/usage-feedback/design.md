# Design

## Context

系统只有教师账号，没有独立开发者角色；既有迁移测试固定校验 23 张业务表，不能新增表。教师助手模型配置与客户端已存在，但可能未启用。

## Goals / Non-Goals

**Goals:** 提供可持久化、可闭环、可筛选的反馈模块；AI 不可用时仍可完成反馈。

**Non-Goals:** 不新增数据库表或开发者角色；不做实时通知、附件上传和按教师分配处理人。

## Decisions

1. 反馈记录以每条一个 JSON 文件存储于 `app.feedback.dir`（默认 `./data/feedback`），进程内同步锁保证单实例一致性；`FeedbackStore` 原子替换写入，启动后按现有文件续递增 ID。
2. 教师接口使用现有 JWT 与当前教师 ID 隔离；开发者收件箱复用教师登录，再要求请求头 `X-Feedback-Inbox-Token`，与 `app.feedback.developer-token` 做 SHA-256 常量时间比较。口令为空时收件箱不可用。
3. `FeedbackAssistService` 在 `AgentAvailability.available()` 为真时调用既有 `AgentModelClient` 生成 JSON 追问；任何异常或格式不符都退回按类别生成的模板问题。模型调用不属于助手运行，不写助手会话表和配额。
4. 反馈状态为 NEW / TRIAGED / IN_PROGRESS / RESOLVED / CLOSED；开发者可在收件箱直接更新状态、备注并追加回复。用户追加说明仅写 USER 消息，不改变处理状态。
5. 前端账户菜单打开反馈弹窗（提交 + 我的反馈）；管理员布局“设置”分组提供开发者收件箱路由，页面用响应式表格、筛选与处理弹窗。
6. 开发环境默认收件箱口令为 `dev-feedback-inbox`，生产必须由 `APP_FEEDBACK_DEVELOPER_TOKEN` 注入；生产不提供默认口令。

## Risks / Trade-offs

- 文件存储依赖单实例本地持久化目录，多实例部署需共享存储或后续迁移到数据库表。
- 收件箱复用教师登录再校验口令，口令强度由部署方负责；开发默认口令仅用于本机验收。
- AI 生成追问可能被模型拒绝或返回异常格式，因此始终有模板回退。
