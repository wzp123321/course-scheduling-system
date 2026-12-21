# W4 交叉评审与 W5 集成审计（前置）

- 审计日期：2026-12-21（只读静态审计，未改代码/测试/OpenSpec/docs/前端；未重跑 mvn/pnpm）。
- 证据：后端 223/223（`course-scheduling-server/target/surefire-reports/`，30 个 TEST-*.xml，0 failure/error）；前端 13 文件 89 测试、`pnpm build` 退出码 0（沿用交接证据）。
- 方法：逐端点读控制器 + 前端 `api/*.ts`/`types/*.ts` + `api-contract.md`；字段名、JSON 标量类型、可空/必填语义独立比对；测试通过不作为契约吻合的替代证据。

## 1. 结论摘要

- **🔴 阻断 0 项；🟡 轻微漂移 7 项**（均为 W1–W3 已知遗留，见 §5，不阻断静态准入）。
- **W4 结论：通过**（3.3、6.1–6.3、6.8、7.2、7.3 代码与测试证据齐备；6.10/7.1/7.4 代码非占位，浏览器运行时证据待 W5 实测，不计代码不通过）。
- **W5 集成准入：0 🔴，可进入 W5 交付**；但 6.10/7.1/7.4 浏览器实测为零阻断放行的必要条件，且须在 W5 关闭 🟡 遗留。
- 47/47 端点存在，方法与路径与契约一致；W4 及核心流程响应字段名/类型无阻断差异。

## 2. W4 逐任务四项检查

| 任务 | ①存在 ②非占位 ③契约吻合 | ④运行时事实/证据 | 结论 |
|---|---|---|---|
| 3.3 学生状态机 | StudentController.java:95-137 暴露 close/pause/resume/withdraw/reopen 5 端点；StudentStateService.java:82/109/140/172；withdraw 在 StudentService.java:363-579；均写操作记录、非占位，字段与 §5.6 一致 | StudentStateApiTest:106/151/202/334 等 11 例、StudentStateServiceTest 7 例覆盖合法/非法流转、42206、日志；223/223 通过 | 通过 |
| 6.1 排课查询+保存前半 | ScheduleController.java:33-47；ScheduleService.java:320-394 逐条处理、部分成功、冲突回填；测试锚点 ScheduleApiTest:116/329/383 | `ScheduleApiTest` 22 例覆盖网格、可编辑范围、冲突、部分成功、只读月；`ScheduleConflictCheckerTest:55/86` 覆盖同格跨学科、同学生跨学科重叠、相邻不重叠 | 通过 |
| 6.2 顺延补课 | ScheduleService.java:640-722 新建 MAKEUP、继承 billId、原记录转 DEFERRED_SCHEDULED、汇总 placed/left；冲突不转状态 | ScheduleApiTest:466/529/577/842 覆盖新建继承、冲突保持待排+原因回写、跨月多条与剩余计数、DEFERRED_NOT_PENDING | 通过 |
| 6.3 调课/顺延/收费后拒绝 | ScheduleService.java:434-528、530-636；MOVE→RESCHEDULED+新 PENDING 继承、REMOVE 已计费拒绝；冲突原因枚举与 §8.2 逐码一致 | ScheduleApiTest:629/688/782/814 覆盖调课留痕、顺延、BILLED_CANNOT_REMOVE、账单后换学生拒绝、模板删除回退快照 | 通过 |
| 6.8 退课结算 | StudentService.java:363-579 单事务覆盖已收退费、未收取消/重算、跨月、线下收取、折价转未挂账、状态联动；返回 WithdrawSettlementVO | StudentStateServiceTest/StudentStateApiTest:334 起 7 例以上覆盖各分支与整批回滚断言 | 通过 |
| 6.10 前端排课页 | ScheduleView.vue:173-270 学科选择/学生池/月历/HTML5 拖拽/冲突高亮/保存弹窗；`useScheduleBoard.ts`、`composables/useScheduleDraft.ts` 存在；DeferredConfirmDialog 只列清单与数量 | `useScheduleDraft.spec.ts` 合并冲突项/恢复/清除等用例（T01–T24），13 文件 89 测试通过；**真实浏览器“拖入→刷新恢复→保存→冲突修正→顺延拖入→弹窗”未实测，待 W5** | 通过（运行时待 W5） |
| 7.1 账务页 | BillsView.vue:179-300 月份/学生/已收未收筛选、展开明细与少上扣减、标记已收/撤销；RefundsView.vue 退费单与未挂账退款列表、标记已退/已转账弹窗，均接 api/billing.ts | 页面非占位；**收款/撤销/退费后刷新状态一致的真实浏览器证据未提供，待 W5** | 通过（运行时待 W5） |
| 7.2 看板 | DashboardController.java:28-32（month 必填）；DashboardView.vue 接 `getDashboardStats`，字段与 DashboardStatsVO 一致 | DashboardApiTest:70/87/97 覆盖口径、空月、缺参 40001/非法 40002 | 通过 |
| 7.3 工作台接口 | WorkbenchController.java:41-61 三查询；完成/部分/请假复用 api/lesson.ts 的 §7.3 端点，操作记录来源端由请求头写入；字段与 §14 一致 | WorkbenchApiTest:29/98/184/227 覆盖指标一致、学科/includeDead、未来只读、漏点独立入口、待办跨月；`WorkbenchView.vue` 三弹窗接线 | 通过 |
| 7.4 前端工作台 | WorkbenchView.vue:1-286 顶部三指标、今日课表三操作弹窗（备注+图片）、本月按学科、漏点入口、待办已转账 | workbenchLogic.spec.ts 与页面代码存在；**三种操作/补点/待办的真实浏览器证据未提供，待 W5** | 通过（运行时待 W5） |

本轮已知修复复核：日期严格格式 `ScheduleService.java:76`（`uuuu-MM-dd`）；DEFER_MAKEUP 冲突原因回写 `ScheduleService.java:669-710` 与汇总 `:379-382`；UPDATE 删除模板回退快照 `ScheduleService.java:562-566,799`；工作台可变列表 `WorkbenchService.java:180-181`；`StudentStateService` 5 端点；V1 迁移及 schema 均为 `utf8mb4_unicode_ci`（Q41）；Q43 复课重复 prices 返回 `prices[i].subjectId`（StudentStateService.java:236-251）。**Q42 未做**：RefundService.java:126-153 仍用同一 remark 写退费单与 REFUND_GENERATE 日志。

## 3. 端点集成矩阵摘要（47/47，逐端点核对完成）

| 模块 | 端点数 | 后端/前端/契约一致性与结论 |
|---|---|---|
| auth | 2 | AuthController.java:30-41 ↔ api/auth.ts ↔ 契约 #1–2，路径/方法/字段一致 |
| teachers | 3 | TeacherController.java:33-50 ↔ api/auth.ts ↔ #3–5，一致 |
| meta | 1 | MetaController.java:25-28 ↔ api/meta.ts ↔ #6，一致 |
| subjects | 1 | SubjectController.java:28-32 ↔ api/subject.ts ↔ #7，一致 |
| students | 11 | StudentController.java:51-137 + OperationLogController.java:36-46 ↔ api/student.ts、oplog.ts ↔ #8–18；5 状态端点齐全，一致 |
| slots | 5 | SlotController.java:36-64 ↔ api/slot.ts ↔ #19–23，一致 |
| lessons | 8 | LessonController.java:43-111 ↔ api/lesson.ts ↔ #24–31，一致（列表 `hasNote`、操作 `LessonActionVO` 对齐） |
| schedule | 2 | ScheduleController.java:33-47 ↔ api/schedule.ts ↔ #32–33；变更字段 ADD/MOVE/REMOVE/UPDATE/DEFER_MAKEUP 与 §8.2 对齐 |
| bills | 4 | BillController.java:36-69 ↔ api/billing.ts ↔ #34–37，一致 |
| refunds | 3 | RefundController.java:35-57 ↔ api/billing.ts ↔ #38–40，一致 |
| refund-pendings | 2 | RefundPendingController.java:34-50 ↔ api/billing.ts ↔ #41–42，一致 |
| files | 1 | FileController.java:27-31 ↔ api/file.ts（multipart `file`）↔ #43，一致 |
| dashboard | 1 | DashboardController.java:28-32 ↔ api/dashboard.ts ↔ #44，一致 |
| workbench | 3 | WorkbenchController.java:41-61 ↔ api/workbench.ts ↔ #45–47，一致 |
| 合计 | **47** | 无端点缺失、无路径/方法错配、无空壳端点 |

## 4. 字段名与 JSON 标量类型核对

- 逐字段核对了 ScheduleGridVO/ScheduleSaveResultVO、StudentStateResultVO/WithdrawSettlementVO、LessonListItemVO/LessonDetailVO、Bill/Refund/RefundPending、Workbench*、DashboardStatsVO 及分页/统一响应体。
- 标量：后端 `int/Integer/Long` 均为 JSON number，前端为 `number`；`boolean/Boolean`（`pausedPending`、`isMakeup`、`hasNote`、`derivable`）为 JSON boolean，前端为 boolean；无 Boolean↔Integer、number↔String 冲突。
- 日期格式由 `JacksonConfig.java:26-45` 固定：LocalDate `yyyy-MM-dd`、LocalTime `HH:mm`、LocalDateTime `yyyy-MM-dd HH:mm:ss`，与前端字符串类型及契约一致；`billId lessonDate actualMinutes paidDate refundDate settlement` 等可空字段前后端均为 `T|null`。
- 分页体 `{list,total,page,size}`、统一体 `{code,message,data}` 一致；错误体 `data.fieldErrors` 存在 3 处缺失（见 §5-4），属已知 🟡，非字段类型阻断。

## 5. W1–W3 遗留 + Q42 核对（C 项）

| 项 | 状态 | 证据/说明 |
|---|---|---|
| studentTabs 直连 `/bills`、`/refunds` | 未修（🟡） | studentTabs.ts:24-42 仍直接 `request.get`，未复用 api/billing.ts；路径与契约一致，仅分层漂移 |
| FileService 孤儿文件 | 未修（🟡） | FileService.java:93 先落盘、:110 后 insert，insert 失败回滚会留孤儿文件 |
| TeacherService 改密顺序 | 未修（🟡） | TeacherService.java:73 先判新旧相同、:76 再验旧密码；旧密码错且与新风相同值会返回 40001，期望 40103 |
| 40001 fieldErrors | 未修（🟡） | FileService.java:60、OperationLogController.java:43-45（经 OperationObjectType.of:43）、OperationLogger.java:69-70 仍抛 `BizException.of(PARAM_INVALID)`，未带 `fieldErrors` |
| StudentService updatePrice 校验 | 未修（🟡） | StudentService.java:325-345 仅校验 student_price 存在，未校验该学科 course 存在（契约 §5.5 要求） |
| voidForWithdraw remark | 已修 | StudentService.java:535-537 对 `billId=null` 且已上课次传入“按当前单价线下向家长收取”原因 |
| StudentQueryMapper 常量复用 | 未修（🟡） | StudentQueryMapper.java:65-71 仍手写状态字符串，未复用 LessonQuery 常量（无接口影响） |
| Q42 RefundService remark 拆分 | 未修（🟡） | RefundService.java:126-153 单 remark 同时写退费单与 REFUND_GENERATE 日志，未按 backend-design §3.3.1 加独立日志备注 |

## 6. W4 待 W5 浏览器实测项（不计代码不通过）

1. 6.10：拖入 → 刷新恢复草稿 → 保存 → 冲突高亮修正 → 顺延待补拖入 → 保存前清单弹窗确认。
2. 7.1：收费单筛选（月份/学生/已收未收）、展开明细与少上扣减、标记已收/撤销、退费单标记已退，刷新后状态一致。
3. 7.4：今日课表完成/部分上课/请假三种操作、上月漏点补点、未挂账退款已转账。

## 7. 后续范围与 W5 准入

- `tasks.md` 8.1–8.4（业务闭环集成测试、隔离边界回归、单机部署、README）均未勾选，属 W5 交付范围，本次未审其实现。
- **准入结论：0 🔴，允许进入 W5；建议 W5 优先补上述浏览器实测并逐项关闭 7 项 🟡，特别在 8.1/8.2 前修复 Q42 与 fieldErrors 两处契约漂移。**
