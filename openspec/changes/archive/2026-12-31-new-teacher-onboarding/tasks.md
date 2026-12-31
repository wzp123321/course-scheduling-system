# Tasks

## 1. 后端：表结构、状态计算与已读标记

- [x] 1.1 `db/v1.0/01_auth.sql` 与 `docs/design/schema.sql` 的 `css_teacher` 建表语句补三列 `admin_checklist_dismissed_at` / `workbench_guide_seen_at` / `miniapp_guide_seen_at`（`DATETIME NULL DEFAULT NULL`）；验证：两文件 grep 到三列，并在交付说明给出本地存量库一次性 `ALTER TABLE css_teacher ADD COLUMN ...` 语句
- [x] 1.2 `Teacher` 实体与 `TeacherVO` 追加三个同名字段（空时返回 null），`TeacherVO.from` 透传；验证：`/api/teachers/me` 响应含三字段且既有字段（`profileCompleted` 等）不变
- [x] 1.3 新建 `com.css.onboarding` 包：`GET /api/teachers/me/onboarding` 返回 `{ hasStudent, hasLesson, hasCompletedLesson, hasPaidBill }`，只读调用 student / lesson / bill 既有 Mapper 做存在性计数，课次已完成口径复用既有状态常量；验证：新增 `OnboardingServiceTest`（或既有同包测试类）覆盖四布尔为空库全 false、分别置真、教师间数据不串
- [x] 1.4 `TeacherController` + `TeacherService` 新增 `POST /api/teachers/me/guide-ack`，请求体 `{ scene: ADMIN_CHECKLIST | WORKBENCH | MINIAPP }`，仅写当前教师对应列且已有值不覆盖，响应返回更新后的 `TeacherVO`；验证：同一测试类补 scene 枚举三值各写各列、重复调用时间不变、非法 scene 返回参数错误
- [x] 1.5 同步 `docs/design/api-contract.md`：`TeacherVO` 补三字段、新增 §onboarding 与 §guide-ack 两个接口条目（参考现有条目格式）；验证：文档可 grep 到新接口路径与字段名

## 2. Web：管理端清单、重看弹窗与工作台指引

- [x] 2.1 `types/teacher.ts` 的 `TeacherVO` 加三个可空字段；`api/auth.ts` 增加 `getOnboardingStatus()` 与 `ackGuide(scene)`；`stores/auth.ts` 暴露 `ackGuide(scene)`（成功用响应写回 teacher，失败抛出由调用方吞掉）；验证：类型编译通过，`auth.spec.ts` 补 ack 写回断言
- [x] 2.2 新增 `OnboardingChecklist.vue`：4 项（添加第一个学生 / 排第一周课 / 标记一节完成 / 完成一笔收款）带完成态、一句短说明与直达路由按钮，右上「不再显示」调 `ackGuide(ADMIN_CHECKLIST)`；在 `DashboardView.vue` 顶部接入，展示条件 = `profileCompleted` 为真且 `adminChecklistDismissedAt` 为空（四项全完成或状态接口失败仍展示，失败按未完成渲染）；验证：新增组件 spec 覆盖「全未完成展示 / 完成项打勾 / 全完成不渲染 / 关闭调用 ack 并隐藏 / 接口失败不渲染」
- [x] 2.3 新手指引以首页平铺卡片承载：`OnboardingChecklist.vue` 卡片标题改为「新手指引」，4 项清单下方平铺展示工作台三条说明，不使用弹窗（不设弹窗入口、不建弹窗组件）；账号菜单不放该项；验证：`DashboardView.spec.ts` 断言首页挂载指引卡片且无弹窗入口，`OnboardingChecklist.spec.ts` 断言三条说明内容，`AccountMenu.spec.ts` 断言菜单不含该项
- [x] 2.4 `WorkbenchLayout.vue` 挂一次性工作台指引 dialog：仅当 `profileCompleted` 为真且 `workbenchGuideSeenAt` 为空时弹出，同一次会话只弹一次，点「知道了」或关闭调 `ackGuide(WORKBENCH)`（失败静默关闭）；验证：布局/工作台相关 spec 补「首次弹 / 已读不弹 / 画像未完成不弹 / 关闭后写 ack」断言并跑一次
- [x] 2.5 管理端其余页面对账滚动条与全局样式不回归：确认清单与弹窗在深色驾驶舱主题（`html.dark`）下可读、沿用既有 token，不新增硬编码颜色；验证：清单组件与弹窗样式只用现有 CSS 变量、无内联色值

## 3. 小程序：首次导览与未注册提示

- [x] 3.1 `types/index.ts` 的 `Teacher` 补三个可空字段；`api/auth.ts` 增加 `ackGuide(scene)` 调用，成功后写回本地教师缓存（`utils/auth.ts` 既有 setTeacher 路径）；验证：`npx tsc --noEmit`（或项目现有 typecheck 脚本）通过，相关 helper 单测补一条写回用例
- [x] 3.2 新增一次性 4 格导览遮罩组件（今日可点课 / 月度只读 / 收费只读 / 重操作回电脑端），`pages/today` 首次进入且 `miniappGuideSeenAt` 为空时展示，关闭调 `ackGuide(MINIAPP)` 并写回缓存（失败静默）；`pages/mine` 加「新手指引」行复用该组件；`pages/today/today.wxml` 与 `pages/mine/index.wxml` 接入并补 wxss；验证：today/mine helper 或既有测试补「已读不展示 / 未读展示 / 关闭写缓存」断言
- [x] 3.3 `pages/auth/index.wxml` 绑定表单补一行提示「还没有账号？请先在电脑端完成注册，再回来绑定」；验证：明文抓取该 wxml 可见文案，未新增注册入口

## 4. 验证与交付

- [x] 4.1 `openspec validate new-teacher-onboarding --strict` 通过；只运行一次相关测试（后端 1 个测试类 + 前端新增/受影响的 spec + 小程序类型检查），失败最多修一轮重跑一次；交付说明记录：本地库需手动执行的 ALTER 语句、老用户首次进工作台会弹一次指引、清单在数据被删空后会重现
