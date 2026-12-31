# Tasks

## 1. 后端账号绑定与数据模型

- [x] 1.1 直接在建表语句的 `teacher` 表新增 `openid VARCHAR(64) NULL` 与唯一索引 `uk_teacher_openid`（无独立 DDL 迁移），同步 `docs/design/schema.sql`
- [x] 1.2 为 Teacher Entity / Mapper / VO 增加 `openid` 字段，保持 Web 登录与注册流程不变；验证后端编译通过且既有登录逻辑不受影响
- [x] 1.3 实现 `WechatAuthService` 与 `POST /api/auth/wechat/bind`、`POST /api/auth/wechat/unbind`，在 SecurityConfig 放行绑定端点并保留 `SourceClientFilter` 校验；编写单测覆盖绑定成功、手机号未注册（40106 单独提示）、密码错误（40102）、`openid` 已被占用（40904）、解绑后重绑，验证单测通过且签发 JWT 与 Web 端一致
- [x] 1.4 在 `docs/design/api-contract.md` 补充绑定 / 解绑接口与 `teacher.openid` 字段说明；验证文档入参、出参、错误码与实现一致

## 2. 小程序工程骨架与请求层

- [x] 2.1 新建 `course-scheduling-miniapp/` 微信原生 WXML / WXSS + TypeScript 工程，配置 4 Tab（今日 / 月度 / 收费 / 我的）与主色 `#2b62e6`；验证微信开发者工具可编译打开且 Tab 切换正常
- [x] 2.2 实现统一请求封装：注入 `Authorization` 与写请求 `X-Source-Client: miniapp`，处理 `40003` 与 401，列表查询带请求序号防竞态、失败清空列表与总数、条件变化重置分页；验证用本地 mock 覆盖成功、来源端非法、令牌过期与竞态响应丢弃

## 3. 授权绑定与「我的」

- [x] 3.1 实现微信授权取得 `code`、手机号 + 密码绑定页、JWT 本地持久化与 `/api/auth/refresh` 续期，绑定成功后直达今日课表；验证首次绑定、密码错误、`openid` 重复提示与令牌过期回到授权页
- [x] 3.2 实现「我的」页：只读展示教师姓名、绑定手机号、微信绑定状态、解绑入口、前往 Web 后台引导与退出登录；验证页面不含建档 / 排课 / 收款 / 退费入口

## 4. 今日点课（miniapp-today-attendance）

- [x] 4.1 实现「今日」页课表与统计（`/api/workbench/overview`），按时间顺序展示时段、学生、年级、学科、状态与今日 / 待点节数，无课显示空态；验证与原型 `docs/design/explorations/miniapp-prototype/index.html` 呈现一致
- [x] 4.2 实现一键完成（`/api/lessons/{id}/complete`）与课后记录补录 / 修改（`/note`、`/note/update`、图片 ≤3 张与长度上限）；验证完成状态、课后记录保存与操作记录来源端 `miniapp`
- [x] 4.3 实现部分上课（`/api/lessons/{id}/partial`）：实上时长输入、实时展示少上时长与少上折价、课后记录选填；验证时长非法被拦截且折价与服务端计算一致
- [x] 4.4 实现请假半屏表单（`/api/lessons/{id}/leave`）：原因类目与原因说明（1–500 字）必填、图片 ≤3 张、提交后提示生成 1 节待排；验证必填校验与状态变更

## 5. 月度只读查询（miniapp-monthly-insights）

- [x] 5.1 实现「月度」页月份切换与「排课 / 实际上课」双视图共用月份状态；验证切换月份后两视图月份一致且均无写操作按钮
- [x] 5.2 实现「月度·排课」按日期分组的整月课次列表与学科筛选（`/api/workbench/month-lessons`，分页 size≤100）；验证整月数据完整呈现、无调课 / 取消 / 顺延入口
- [x] 5.3 实现「月度·实际上课」汇总（到课 / 部分 / 请假 / 待点、实上分钟、少上折价）与按学生明细、逐节课后记录只读展开（`/api/workbench/attendance`）；验证今日点课完成后对应汇总与明细同步变化

## 6. 收费只读查询（miniapp-monthly-insights）

- [x] 6.1 实现「收费」页月份切换、本月实际收费（已收合计）、已收 / 未收筛选与收费单明细 / 折价扣减只读展示（`/api/bills`、`/api/bills/{id}`）；验证实际收费只统计已收金额、不含退费单与未挂账退款、无「标记已收」等写按钮

## 7. 集成核对

- [x] 7.1 端到端核对三个能力规格：授权绑定 → 今日点课 → 月度排课与实际上课汇总 → 收费单明细与跨月折价 → 操作记录来源端 `miniapp`；验证仅运行与本次改动直接相关的测试并通过，记录未覆盖项

## Workflow follow-up

- 规划产物确认后如需执行，说「执行」交 `sdd-orchestrator` 进入接力；或说「轻量接力」走压缩波次。
- 验收完成后归档本 change，并核对归档后的主 spec。
