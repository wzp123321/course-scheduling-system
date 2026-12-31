# Proposal: miniapp-teacher-mobile

## Why

教师需要在课外（移动端）快速确认今日课次，并按月查看排课、实际上课情况与收费情况。现有 Web 工作台和管理后台覆盖全部功能，但在手机上查看月度上课与收费明细路径长、不便随时核对；PRD §13.3/§13.4 已确立小程序为教师自用移动入口，原型 `docs/design/explorations/miniapp-prototype/index.html` 已确认交互口径。

## What Changes

- 新增微信小程序工程（微信原生 WXML / WXSS + TypeScript），三端共用后端 REST API 与 JWT 鉴权，请求统一携带 `X-Source-Client: miniapp`。
- 微信授权登录后引导绑定同一手机号（复用 `POST /api/auth/login`），`openid` 作为附属标识落教师表；注册流程不变，仍以手机号为主账号。
- 「今日」页：展示今日课表，支持一键完成 / 部分上课（实上时长 + 课后记录）/ 请假（原因类目 + 原因说明 + 图片）/ 课后记录补录与修改；可点范围与工作台一致（本月内、日期 ≤ 今天，未来日期只读）。
- 「月度」页：月份切换，共用「排课」（按日期列出整月课次，只读）与「实际上课」（月度汇总 + 按学生列出到课 / 部分 / 请假 / 待点及实上分钟、少上折价，可展开逐节明细）两个视图。
- 「收费」页：按月份只读展示本月实际收费（已收合计）、已收 / 未收筛选、每生收费单明细行与折价扣减；不含退费单与未挂账退款。
- 「我的」页：教师信息、绑定手机号状态、前往 Web 后台处理重操作的引导、退出登录。
- 后端补充 `teacher.openid` 字段与微信授权绑定接口（不改动注册 / 登录主流程）；其余查询与点课能力复用现有接口，不新增业务接口。
- 同步更新 `docs/PRD.md` §10 / §13.3 / §13.4 三端边界口径（已完成）。

**Non-goals（明确不做）**：建档、排课编辑、调课、标记已收、撤销收款、退费 / 未挂账退款处理、家长端、消息通知与订阅消息授权、课后反馈与课前提醒；上述能力仍归 Web 后台 / 工作台，或按 PRD 延后。

## Capabilities

### New Capabilities

- `miniapp-auth-binding`：微信授权取得 `openid`、绑定既有手机号主账号、开放 `openid` 绑定状态与 JWT 会话复用。
- `miniapp-today-attendance`：小程序今日课表与课后点课（完成 / 部分上课 / 请假 / 课后记录），含可点范围与来源端留痕。
- `miniapp-monthly-insights`：小程序按月只读查看排课、实际上课情况与实际收费情况。

### Modified Capabilities

无。

## Impact

- 新增工程：`course-scheduling-miniapp/`（微信原生 + TypeScript）。
- 后端改动：`teacher` 表新增 `openid` 列（唯一、可空）+ 对应 Entity / Mapper / 绑定接口；`SourceClient.MINIAPP` 与 `SourceClientFilter` 已放行，无需改动。
- 复用接口：`POST /api/workbench/overview`、`POST /api/workbench/month-lessons`、`POST /api/workbench/attendance`、`POST /api/bills`、`POST /api/bills/{id}`、`POST /api/dashboard/stats`、`POST /api/lessons/{id}/complete|partial|leave|note|note/update`、`POST /api/files/upload`、`POST /api/meta/enums`、`POST /api/teachers/me`、`POST /api/auth/login`、`POST /api/auth/refresh`。
- 文档与原型：`docs/PRD.md`（已同步）、`docs/design/explorations/miniapp-prototype/index.html`（已确认口径）、`docs/design/api-contract.md`（待补绑定接口与 `openid` 字段说明）。
