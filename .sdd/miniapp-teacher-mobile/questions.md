# 问题账本 · miniapp-teacher-mobile

来源：`openspec-propose` 已确认产物 + 用户本轮「轻量接力」指令。一个问题只问一次，后续新问按 Qn 顺序追加。

| 编号 | 问题 | 结论 | 来源 |
|---|---|---|---|
| Q1 | 小程序为谁服务、包含哪些页面？ | 教师自用移动端；4 Tab：今日 / 月度（排课·实际上课）/ 收费 / 我的；教师自己看，不做家长端 | openspec-propose |
| Q2 | 读写边界？ | 只「看」与「点课」，不「办」：今日可完成 / 部分上课 / 请假 / 课后记录；排课、实际上课、收费只读；建档、调课、标记已收、退费、未挂账退款回 Web 后台 / 工作台 | openspec-propose |
| Q3 | 「实际上课情况」按什么粒度？ | 月度汇总 + 按学生列出到课 / 部分 / 请假 / 待点及实上分钟，可展开逐节明细与课后记录 | openspec-propose |
| Q4 | 「实际收费」口径？ | 只统计已收收费单合计（与看板 `actualIncome` 一致），未收单单独列状态供参考；不含退费单与未挂账退款 | openspec-propose |
| Q5 | 登录与账号绑定方式？ | 微信授权 + 手机号密码绑定既有账号，`openid` 附属存教师表；不引入短信验证码；注册流程不动 | openspec-propose |
| Q6 | 参考代码指认？ | 已在 propose 阶段指认并写入 `design.md` §3 接口复用映射：后端 `AuthService.java` / `TeacherMapper.java` / `SourceClientFilter.java` / `docs/design/api-contract.md`；前端原型 `docs/design/explorations/miniapp-prototype/index.html`；Web 工作台 `course-scheduling-web/src/views/workbench/WorkbenchView.vue` | openspec-propose |
| Q7 | 档位与执行模式？ | 重档（新增 `teacher.openid` 列 + 新增小程序工程 + 跨端），用户明确点名「轻量接力」：单波 ≤3 路、任务包带读取锚点、质量门不降级 | 本轮指令 |
| Q8 | 卡点授权？ | 接力模式卡点②（详设 + DDL）保留；卡点③逐模块交叉评审在轻量接力下与集成审计合并到同一只读子代理；卡点④提交门永不跳过 | 本轮「轻量接力」授权 |
| Q9 | 旧 `.sdd` 规约与 known-patterns 不可读？ | 旧 `.sdd/README.md`、`.sdd/STATUS.md`、`.sdd/known-patterns.md`、`AGENTS.md` 均为 E-SafeNet 密文，且 git pack 索引损坏导致 `git show` 取不到明文；按项目记忆与 OpenSpec 产物推进，跨波回归按当前无已知系统性模式处理 | 本轮探查 |
| Q10 | 卡点② 结论？ | 详设（design-detail.md）通过；DDL（teacher.openid 列 + uk_teacher_openid）允许在实施任务 1.1 时于本地 MySQL 8（18899 端口）执行，并同步 `docs/design/schema.sql` | 卡点② 用户确认 |

## 显式默认假设（用户未决项，按默认推进）

- 微信 AppID / AppSecret / HTTPS 请求域名由用户在配置阶段提供；`WechatAuthService` 抽象授权接口，联调前用本地测试实现跑通绑定流程，未配置时小程序仍可用手机号密码登录查看数据（见 `design.md` Risks）。
- 请假走必填 `reasonType` + `reasonDetail` 的半屏表单，不使用「一键请假」文案（见 PRD §13.3 与接口现状）。
