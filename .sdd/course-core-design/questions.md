# questions.md — course-core-design

> 问题账本（全程唯一事实源）：一个问题只问一次；新问题按 Qn 追加并回写；已闭环项直接引用结论，不重问。
> 模式：接力模式（OpenSpec change `course-core-design` 已确认）；Q1–Q13 由 openspec-propose 结论预填。

## 一、已闭环（openspec-propose / openspec-explore，不再重问）

| 编号 | 问题 | 结论 | 来源 |
|---|---|---|---|
| Q1 | 多科模型第一版是否做满 | 模型层建全（Subject / StudentPrice / Course.subject_id / 明细带学科 / 冲突带学科），交互层只跑通语文单科 | openspec-propose |
| Q2 | 加课是否受账单状态限制 | 不受限：未收账单并入原单重算；已收账单不动，新加课次进下一张账单「往月补计」 | openspec-propose |
| Q3 | 课程是否有独立管理入口 / 状态机 | 无；course 带 status + round，只随学生状态联动改写 | openspec-propose |
| Q4 | 少上折价是否会超过次月应付额 | 不会；总额不为负仅作防御 | openspec-propose |
| Q5 | 退课当月未收账单已上 > 0 节如何处理 | 选 A：按已上节数 × 单价重算，继续挂「未收」由教师线下收取 | openspec-propose |
| Q6 | 顺延补课交互 | 排课页「顺延待补」区拖入月历格定日期时段；保存弹窗只做清单确认（本次补 N 节 / 还剩 M 节），不选日期时段 | openspec-propose |
| Q7 | 顺延补课落库方式 | 原 DEFERRED_PENDING → DEFERRED_SCHEDULED 留痕；按落点新建 PENDING 行（origin_type=MAKEUP、origin_lesson_id 指向原待排、继承 bill_id） | openspec-propose |
| Q8 | 端范围 | 第一版 Web 两端（`/admin` 管理后台 + `/workbench` 工作台，同一 Vue 工程）；小程序后续 | openspec-propose |
| Q9 | 消息通知 / Excel 导出 / 欠费 | 第一版全部不做 | openspec-propose |
| Q10 | 课次状态集合 | PENDING / COMPLETED / PARTIAL / DEFERRED_PENDING / DEFERRED_SCHEDULED / RESCHEDULED / LEAVE / CANCELLED；无待确认、无旷课、无自动触发 | openspec-propose |
| Q11 | 时段模板引用方式 | 课次存时段快照（名称+起止+计划时长）；时段不设启用/停用 | openspec-propose |
| Q12 | 操作留痕范围 | 所有状态修改写 OperationLog（对象/动作/原→新状态/备注/图片/操作人/来源端/时间） | openspec-propose |
| Q13 | 接口约定 | 查询与统计统一带 `month=YYYY-MM`，不依赖服务器当前时间；后续导出与列表共用筛选参数 | openspec-propose |

## 二、卡点② 已确认（2026-12-21 用户回复「通过」，全部按建议/默认执行）

| 编号 | 问题 | 采用值 / 建议 | 状态 |
|---|---|---|---|
| Q14 | 本机 MySQL 连接与库名 | 127.0.0.1:3306 / root / 123456（已实测可连）；开发库 `course_scheduling`，测试库 `course_scheduling_test`；应用端口 8080 | 已确认（库已建） |
| Q15 | tasks.md 1.2「建 15 张表」但列出 16 个表名（多 bill_deduction） | 已改为「16 张表」，schema.sql 按 16 张建 | 已确认 |
| Q16 | tasks.md 无「时段模板管理页」前端任务（PRD 12.1 有该模块、3.4 只做后端、原型有页面；缺页则排课网格无列可选） | 已在 tasks.md 3.5 后补 3.6「实现管理后台时段模板页（列表展示起止时间与计划时长、新增/编辑/删除弹窗、排序）」，纳入 W1 FE-1 | 已补，已确认 |
| Q17 | 未计费课次（bill_id 为空）部分上课时折价单价来源未定义 | 取该生该学科当前 student_price.unit_price（backend-design P2） | 默认 |
| Q18 | UNPAID 账单并入新加课次时，已有明细行的单价取快照还是当前价 | 并入已有行沿用行内已锁定单价快照；新建行用当前单价（P3） | 默认 |
| Q19 | 退课后账单 CANCELLED，复课后同月再排课受唯一键限制 | 复活该已取消账单（CANCELLED→UNPAID，重建明细，写 BILL_REVIVE）（P4） | 默认 |
| Q20 | 纠错边界：PARTIAL→LEAVE 时折价已入账/已转未挂账；LEAVE→已完成/部分上课时顺延已补 | 前者拒绝 42208；后者拒绝 42209（P5/P6） | 默认 |
| Q21 | 看板「本月排课节数」含 DEFERRED_PENDING 但无日期，归属月份未定义 | lesson 增加 belong_month 列：顺延待排按来源月归属，顺延补课新行按落点月归属（P7） | 默认 |
| Q22 | PRD 写课次不存时段 ID 引用，但网格列定位需要 | lesson.slot_id 仅作网格列定位；展示/计划时长以快照为准；冲突区间用当前模板（删除回退快照）（P8） | 默认 |
| Q23 | 排课变更类型 UPDATE 语义未定义 | 改日期/时段按 MOVE（调课）；改学生仅 bill_id 为空允许；已计费换学生拒绝（P9） | 默认 |
| Q24 | 同一教师不同时段列时间相交是否拦截 | 不拦截（严格按 D6：一格一人 + 同学生同日区间相交）（P10） | 默认 |
| Q25 | 「暂停待排」是否作为第 9 个落库状态 | 不落库；= PENDING + paused_pending=1；字典下发派生码 PAUSED_PENDING(derived)（P11） | 默认 |
| Q26 | 系统定时任务写操作记录的来源端 | 枚举新增 `system`，仅服务端使用，禁止作为请求头（P12） | 默认 |
| Q27 | 学生结课时仍存在的未上课次如何处理 | 保持原状态，不自动作废（P13） | 默认 |
| Q28 | 退课时未计费且 PARTIAL 的课次：既提示线下按当前单价全额收取、又把折价转未挂账，可能不一致 | 默认按 D9 字面同时执行；若改为仅按实上比例线下收取或折价不转未挂账，请指出（P14） | 已确认按默认 |
| Q29 | 密码长度：契约原 6–20，原型/需求为 ≥8 | 已统一契约与前端为 8–20 位（api-contract §2.1/§2.2/§2.5、frontend-design §3.9） | 已改 |
| Q30 | 前端细节（默认即可）：登录默认落地 `/admin/analytics`；菜单分组以原型为准（学科管理在「设置」组）；收费单页不做应收/已收/未收汇总卡；工作台本月排课 `operable=true` 的行可操作 | 按默认（frontend-design §8 Q2/Q3/Q5/Q7） | 默认 |

## 三、实施期发现（W1，按契约默认执行，不阻断）

| 编号 | 问题 | 处理 | 状态 |
|---|---|---|---|
| Q31 | 学科列表 `studentCount` 口径：详设 §3.2 写「课程数」、契约 §4.1 写「修读人数」 | 按契约：`COUNT(DISTINCT course.student_id)`，限本人、`course.status='ACTIVE'`、学生状态在读/暂停 | 已按契约实现 |
| Q32 | 时段起止格式非法：契约 §1.2 规定 40002，全局 Jackson 解析失败会归 40004 | SlotSaveRequest 用 String 入参 + 服务层严格解析 `HH:mm`，格式非法→40002、缺字段→40001 | 已实现 |
| Q33 | 任务提示「student 表 id+teacher_id」与 schema 不符（student 无 teacher_id） | 学生归属统一按 `student JOIN course WHERE course.teacher_id=?` 校验（OperationLogController 等） | 已实现 |
| Q34 | 未认证且缺 `X-Source-Client` 的写请求先被 SourceClientFilter 拦成 40003（先于 401） | 保持现状（GET 严格 401+40101）；W5 8.2 若无令牌一律 401 的断言需按此口径调整 | 记录 |
| Q35 | `GET /api/students/{id}/operation-logs` 由 `common.log.OperationLogController` 暴露（common 不依赖 student 包，用自定义 SQL 校验归属） | 后续 student 泳道不得重复映射该路径；前端从 `@/api/oplog` 引用 | 已实现 |

### W1 评审遗留（P1/P2，不阻断进 W2，W5 统一收口）
- P1-1：少数 40001 未带 `data.fieldErrors`（FileService 空文件、OperationLogController 非法 objectType、OperationLogger 附件 >3），W5 统一改 `BizException.param(field,msg)`。
- P2-1：OperationLogger 未前置校验 studentId 非空；P2-2：FileService 先落盘后 insert，回滚留孤儿文件；P2-3：TeacherService 改密先判新旧相同再验旧密码（旧密码错且同值返回 40001）；P2-6：SlotService.sort 空数组被 @NotEmpty 拒（契约可接受）。

### W2 实施期发现（已处理）
| 编号 | 问题 | 处理 | 状态 |
|---|---|---|---|
| Q36 | `DateTimeUtil.now()` 带纳秒，落库 DATETIME(0) 四舍五入进位后与内存值/JSON 秒级截断不一致（AuthApiTest 分钟边界偶发失败） | `DateTimeUtil.now()` 统一 `withNano(0)` 截断到秒，与 DATETIME(0) 及 JSON 格式一致 | 已修 |
| Q37 | 建档/改单价的写日志：任务提示要求写，契约 §5.2/§5.3/§5.5 未要求且 OperationAction 无 STUDENT_CREATE | 以契约与枚举表为准：建档/编辑/改单价不写操作记录；状态动作（5.6）才写 | 已按契约 |

### W2 评审遗留（不阻断，W5 收口）
- P1：前端单测缺落盘日志，W5 起保留 vitest 输出文件。
- P2-1：`StudentQueryMapper:64-76` summary 手写状态串，未复用 `LessonQuery` 常量（W5 统一）。
- P2-2：`StudentService:265-284` updatePrice 未校验该学科 course 存在。
- P2-3：`LessonStateService:553-565` voidForWithdraw 未追加「线下按当前单价收取」remark（Q28 口径）。

### W3 实施期发现
| 编号 | 问题 | 处理 | 状态 |
|---|---|---|---|
| Q38 | FE-3a 任务书误要求管理后台课次页提供完成/部分上课/请假入口与对应弹窗；冻结设计 frontend-design §4.7 明确这些入口只在 `/workbench`（任务 7.4） | 已纠正 FE-3a：后台只做查询/纠错/补录，仅建 CorrectLessonDialog + LessonNoteDialog；Complete/Partial/Leave 弹窗归 W4 工作台泳道 | 已纠偏 |

### W3 实施期发现
- 三处 billing 测试期望写错（非产品 bug）：① BillApiTest keyword「张三」对应学生有两张账单，期望 1→2；② RefundPendingApiTest 同一学生有两条未挂账退款，期望 1→2；③ RefundApiTest 用 2026-12-29 作到账日期晚于当天（2026-12-21），按契约 §10.3「不得晚于今天」改为 2026-12-20。已修，全量 167/167 通过。
- W5 待办：W2 的 `views/admin/students/studentTabs.ts` 直连 `/bills`、`/refunds`，改用 W3 的 `api/billing.ts` 与 `utils/billingText.ts`；保留 vitest 落盘日志。

### 接力续跑（2026-12-21 续）

| 编号 | 问题 | 处理 | 状态 |
|---|---|---|---|
| Q39 | 用户要求继续开发并使用多 Agent skill 节省 token | 采用**轻量接力**：单波 ≤3 路并行、任务包带读取锚点、每路完成即时回写 tasks/STATUS；§12.2 质量门不降级，卡点④提交门保留 | 已确认（用户指令） |
| Q40 | 本机测试库/开发库缺失（Q14 曾确认存在） | 按 Q14 的库名重建 `course_scheduling`、`course_scheduling_test`（3306 / root / 123456）；仅环境修复，不改产品代码 | 已处理 |
| Q41 | 本机 MySQL 实际为 5.7.17，V1 迁移用 MySQL 8 专属 `utf8mb4_0900_ai_ci`，Flyway 迁移失败 | 统一改为 5.7/8.0 均可用的 `utf8mb4_unicode_ci`（迁移 + `docs/design/schema.sql` + backend-design 同步），不改变字段/索引/业务口径；记为环境兼容修复 | 已定（编排层按环境约束） |
| Q42 | `RefundService.createRefund` 将同一 remark 同时用于退费单备注与 `REFUND_GENERATE` 日志 | 按 backend-design §3.3.1：退费单备注「学生退课，结算未上 N 节」，日志 remark 另带原收费单月份与金额；billing 包增加独立日志备注参数/重载，不动金额与状态 | 已定（按设计） |
| Q43 | 复课 `prices` 重复 subjectId 的错误码契约未规定 | 按 40001（字段 `prices[i].subjectId`）处理，与建档 prices 重复校验一致 | 默认（用户可改） |
| Q44 | `StudentService.updatePrice` 未校验该生该学科课程存在（W2 评审 P2-2） | 补校验：课程不存在按 40401 处理（与 student_price 不存在一致）；不改变已有合法路径 | 已定（按评审遗留收口） |
| Q45 | 8.1 集成测试自检发现：D9 退费按未上节数×单价快照，不扣该账单已入账的少上折价；例如次月账单 20000−15000=5000 已付，退未上 1 节却退 20000 | 经核算：前月多付 15000 已通过折价返还，次月退课再全额冲销未上 1 节，净额恰为「已完成 20000 + 部分上课 5000 = 25000」，与 D9 一致，不存在多退；保持设计口径，不改 D9 | 已核对（不修改） |
