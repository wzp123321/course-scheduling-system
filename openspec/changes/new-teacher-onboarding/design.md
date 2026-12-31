# Design

## Context

见 proposal.md · Why。落地前查清的事实：

- 注册开放（`POST /api/auth/register` 注册即签发 JWT），注册时 `AuthService` 已 `SlotDefaults.seed` 写入默认时段模板，所以新账号不是「零配置」，而是「零学生、零课次、零收费单」。
- 登录后首落管理端 `/admin/analytics`（`routes.ts` 根路径重定向），`ProfileGuideDialog` 以 `profileCompleted` 为条件在 App 根层自动弹出，是现有唯一的首次引导。
- 管理端与工作台外壳共用 `AccountMenu`（两端布局各挂一份），账号菜单现有：使用反馈 / 修改密码 / 退出登录 / 注销账号。
- 管理端首页 `DashboardView.vue` 数据来自 `GET /api/dashboard/stats`（按单月聚合：`activeStudentCount / scheduledLessonCount / completedLessonCount / actualIncome`），按月统计，不适合判断「是否有课次 / 是否已收款」这类跨月存在性。
- 保存排课时会同步生成收费单，所以「有收费单」必然与「有课次」同时成立，不能当独立一步。
- 小程序为微信原生工程，`pages/auth` 绑定页复用 `POST /api/auth/login`，`pages/mine` 只读展示；教师信息缓存在 `storage`（`utils/auth.ts`）。
- 表结构无迁移工具（`db/migration` 为空），变更直接改 `db/v1.0/01_auth.sql` 与 `docs/design/schema.sql`；资金与课次状态枚举为既有常量（`LessonQuery.LIVE/TAUGHT`、`BillStatus.PAID`）。

## Goals / Non-Goals

**Goals:**
- 新注册教师在管理端首页一眼看到「下一步做什么」，4 项全部完成后清单自然退场。
- 三端指引只出现一次、跨设备一致；已读/关闭状态落服务端。

**Non-Goals:**
- 不做蒙层高亮、气泡定位、driver.js 类导览；不新增帮助中心/文档站。
- 不改注册、登录、画像流程，也不改既有业务接口语义。
- 不为管理端其余 10 个页面做首次说明（顶栏 `desc` 一句说明已有，刚做过 hint-copy-cleanup，不再铺常驻文案）。

## Decisions

### D1 清单完成态：服务端只读计算，不存进度

新增只读接口 `GET /api/teachers/me/onboarding`，返回四个布尔：

| 字段 | 判定（当前教师作用域） |
|---|---|
| `hasStudent` | 存在未删除学生记录 |
| `hasLesson` | 存在任意课次（不限月份、不限状态） |
| `hasCompletedLesson` | 存在状态为「已完成 / 部分上课」的课次（复用 `LessonQuery.TAUGHT` 同口径常量） |
| `hasPaidBill` | 存在已收收费单（`BillStatus.PAID`） |

- 第 ④ 项定为「完成一笔收款」而非「查看收费单」：收费单在排课保存时即生成，与第 ② 项天然同时成立，不构成独立步骤。
- 替代方案（弃）：复用 `/api/dashboard/stats` 按月计数——跨月排课会假阴性；用 localStorage 存进度——换设备丢失且与真实数据可背离。
- 实现：新建 `com.css.onboarding` 小包（Controller + Service），只读调用 student / lesson / bill 既有 Mapper 做 `exists` 计数，不写任何表。写操作不在此包。

### D2 已读标记：teacher 表三个可空时间列，随 `TeacherVO` 返回

`css_teacher` 新增：`admin_checklist_dismissed_at DATETIME NULL`、`workbench_guide_seen_at DATETIME NULL`、`miniapp_guide_seen_at DATETIME NULL`。`TeacherVO` 追加三个同名字段（camelCase），登录/注册/`/api/teachers/me`/画像保存的响应自动携带。

- 替代方案（弃）：单列 JSON 或单个 `onboarded` 布尔——三端各自已读粒度不同，布尔会串；localStorage——跨设备失效，且受众是会在公司/家里/手机之间切换的外来教师。
- 新增 `POST /api/teachers/me/guide-ack`，请求体 `{ scene: "ADMIN_CHECKLIST" | "WORKBENCH" | "MINIAPP" }`，幂等：仅当对应列为空时写入当前时间，已有值不覆盖；响应返回更新后的 `TeacherVO`。归属只取 `@CurrentTeacher`，不接受请求体里的教师 ID。
- 放在 `TeacherController` / `TeacherService`（改的是 teacher 行自身，与 D1 的跨表只读分开，不强行同包）。

### D3 管理端首页「新手指引」平铺卡片

`DashboardView` 顶部、统计卡片之上挂 `<OnboardingChecklist>` 平铺卡片（不是弹窗）：标题「新手指引」+ 4 项上手清单 + 底部「工作台怎么用」三条说明。展示条件：`profileCompleted === true` 且 `teacher.adminChecklistDismissedAt === null`；不因四项已全部完成或完成态接口失败而隐藏（接口失败按未完成渲染）。

- 每项：序号/完成态图标 + 标题 + 一句短说明 + 「去…」文字按钮直达对应路由（学生管理 / 排课管理 / 工作台今日视图 / 收费单）。
- 已完成项保留可点、样式弱化，不隐藏。
- 清单右上「不再显示」：直接调用 `guide-ack(ADMIN_CHECKLIST)`，成功后本地 `teacher` 字段置位并提示「已关闭新手指引，不再展示」。不做二次确认弹窗。
- 四项全部完成：卡片保留展示（4 项打勾、副标题改为已完成提示），**不写** dismiss 标记；需要隐藏由教师点「不再显示」。

### D4 不设弹窗重看入口

新手指引只以首页平铺卡片承载（见 D3），不做弹窗式重看，也删去 `OnboardingGuideDialog`。账号菜单不提供该项（`AccountMenu` 仅保留 使用反馈 / 修改密码 / 退出登录 / 注销账号）。卡片关闭后不再出现，教师如需恢复指引可由反馈入口联系。

### D5 工作台首次指引：一次性的轻量 dialog

- 触发：工作台挂载时满足 `profileCompleted === true` 且 `workbenchGuideSeenAt === null` 且当前 session 未弹过，弹 `WorkbenchGuideDialog`（`App.vue` 的 `ProfileGuideDialog` 优先，画像未完成时不弹）。
- 内容三条：左侧视图各自看什么（驾驶舱/今日课程/月度/明细）；左下切换去管理后台在哪里操作；右下 AI 按钮是教师助手。
- 「知道了」与右上关闭等效：调用 `guide-ack(WORKBENCH)`，用响应写回 auth store；请求失败时仍关闭弹窗并本次会话不再弹，不阻塞使用。

### D6 小程序：4 格导览 + 未注册提示

- 导览为今日页内的自定义遮罩弹层（原生 `view`，不用 `wx.showModal`，因为要 4 格图文），状态由 `teacher.miniappGuideSeenAt` 驱动；首次绑定成功进入今日页且该字段为空时展示，关闭/知道了调用 `guide-ack(MINIAPP)` 并写回本地教师缓存；失败静默，不阻塞操作。
- 复看：`pages/mine` 加一行「新手指引」，点击直接展示同一弹层组件。
- `pages/auth` 绑定表单标题下补一行文字「还没有账号？请先在电脑端完成注册，再回来绑定」——纯文案提示，不给小程序内注册入口。

### D7 数据与测试边界

- 既有前端类型 `TeacherVO`（web `types/teacher.ts`、miniapp `types/index.ts`）同步加 3 个可空字段，视为非破坏扩展。
- 本地存量库：随 tasks 给出一次性 `ALTER TABLE css_teacher ADD COLUMN ...` 语句（开发机手动执行）；`01_auth.sql` 建表语句与 `docs/design/schema.sql` 同步补齐。
- 测试只跑直接相关的一份：后端 1 个测试类（ack 幂等、三 scene 各写各列、onboarding 四布尔、他人数据不串）；前端新增清单组件 1 个 spec + 既有 dashboard/AccountMenu 断言同步。

## Risks / Trade-offs

- [老教师升级后第一次进工作台会弹一次指引] → 只弹一次、点关闭即落已读，成本可接受；不为此回填已读数据。
- [清单在「已全部完成但未关闭」后若数据被删空会重现] → 概率低且语义正确，不特判；已手动关闭过的不会重现。
- [`TeacherVO` 扩字段影响登录/注册/刷新所有响应] → 只增不改，既有断言不需要改语义，仅同步类型。
- [工作台 dialog 与画像弹窗同时满足条件] → 以 `profileCompleted` 为准门控，画像完成前不判定工作台指引。
- [跨端同一教师不同设备的时间显示] → 只关心是否为空，不比较时间先后，无时钟偏差问题。

## Migration Plan

1. 改 `01_auth.sql` / `docs/design/schema.sql` 加三列；本地库执行一次 `ALTER TABLE`。
2. 后端先上线只读接口与 ack 接口（旧前端无感，新字段为空）。
3. 前端与管理端清单、工作台指引、小程序导览按 tasks 顺序接入。
4. 回滚：新列可空且无业务依赖，直接回退代码即可；列保留不影响运行。

## Open Questions

（无）
