# Design

## Context

本仓库当前只有需求文档（`docs/PRD.md`、`docs/flowchart.md`）与 HTML 原型（`prototype/index.html`），没有业务代码与数据库。动机见 `proposal.md`，行为契约见 `specs/`。

约束来自三处：
- 架构约束：单体单机、不引入 MQ / 分布式任务；后端 Spring Boot 3.4 + Java 21 + MyBatis-Plus + MySQL 8 + Spring Security / JWT；前端 Vue 3 + TypeScript + Vite + Element Plus，一个工程两个路由区（`/admin`、`/workbench`）；小程序第一版不交付。
- 需求口径（PRD 第 9 节已定）：课次是唯一事实源，进度实时统计不建表；四套状态独立存储；时段存快照；按月预收、每生每月一张收费单、`bill_id` 作为唯一计费归属；部分上课次月扣减；少上折价无处可挂时转未挂账退款。
- 已与用户确认的四条口径：① 任何月份无论账单是否已生成/已收都可继续加课（未收并入原单重算，已收原单不动、新加课次并入下一张账单「往月补计」）；② 课程带状态与轮次，只在学生状态联动时改写，无独立入口；③ 不存在少上折价超过次月应付额的情况，不设超额转出分支；④ 退课时未收账单已上 > 0 节，按已上节数重算后继续保留「未收」由教师线下收取。

## Goals / Non-Goals

**Goals:**
- 用一套不变量支撑课次流转、计费、退课三条链路，不需要对账脚本或人工修正数据。
- 排课保存的全部副作用（课次落库、冲突部分成功、顺延确认、生成收费单、写操作记录）在单个数据库事务内原子完成。
- 前后端枚举、字典单源，前端不复制业务状态定义。
- 排课拖拽与本地草稿在刷新、误关页面后可恢复。

**Non-Goals:**
- 不拆微服务、不引入多模块 Maven 结构、不引入 Redis / MQ / xxl-job。
- 不做小程序端与消息通知，不设计跨端组件复用。
- 不做 Excel 导出、欠费相关能力、部分收款。
- 不追求多实例部署与水平扩展（单人单机使用）。

## Decisions

### D1 后端按业务分包的单体应用

`com.css` 下按业务能力分包：`auth`（账号与 JWT）、`subject`、`student`（档案、收费标准、学生状态机）、`slot`、`schedule`（排课保存编排）、`lesson`（课次状态流转、课后记录）、`billing`（收费单、退费单、未挂账退款、月度结算任务）、`dashboard`、`common`（统一响应、异常、操作记录写入器、枚举字典、附件）。

跨模块联动（排课保存 → 生成收费单、退课 → 逐张结算）由编排服务在同一进程、同一事务内直接调用领域服务，不经过消息队列或事件总线。`common` 不得反向依赖业务包。

*备选*：多模块工程或按层分包（controller / service / mapper 全局分层）。前者对单人项目运维成本高；后者在课次、账务、退课联动时容易把领域规则散落到各层。按业务分包更贴合当前规模。

### D2 课次单表承载全部状态与派生关系

`lesson` 表字段：`teacher_id`、`student_id`、`course_id`、`lesson_date`（可空）、时段快照 `slot_name / slot_start / slot_end / planned_minutes`、`actual_minutes`、`short_minutes`、`status`、`bill_id`、`origin_type`、`origin_lesson_id`、`paused_pending`、`deduction_state`。

状态枚举（只此一份，通过 `/api/meta/enums` 下发）：

| code | 含义 | 是否活记录 |
|---|---|---|
| `PENDING` | 待上课（有日期；`paused_pending=1` 时为暂停待排） | 是 |
| `COMPLETED` | 已完成 | 是 |
| `PARTIAL` | 部分上课 | 是 |
| `DEFERRED_PENDING` | 顺延待排（无日期） | 是 |
| `DEFERRED_SCHEDULED` | 顺延已补（原顺延待排留痕） | 否 |
| `RESCHEDULED` | 调课-原课次留痕 | 否 |
| `LEAVE` | 请假-原课次留痕 | 否 |
| `CANCELLED` | 已作废（取消排课 / 退课 / 纠错作废） | 否 |

**核心不变量：一个被收费单计费的课次，任意时刻全表有且仅有一条活记录。**
- 调课：原记录 → `RESCHEDULED`，新记录 `PENDING`、`origin_type=RESCHEDULE`、继承 `bill_id`。
- 请假：原记录 → `LEAVE`（可从 `PENDING`/`COMPLETED`/`PARTIAL` 改判），新增 `DEFERRED_PENDING`、`origin_type=DEFER`、继承 `bill_id`。
- 顺延补课确认：排课页带「顺延待补」区，列出该教师全部 `DEFERRED_PENDING` 记录；教师像拖学生一样把它拖进当月某天某格（日期与时段在格子上定，走同一套占格与冲突校验），草稿里记为 `DEFER_MAKEUP` 项。保存时弹窗只做清单确认（本次补 N 节、还剩 M 节没补），不含表单；确认后落库：原 `DEFERRED_PENDING` 记录 → `DEFERRED_SCHEDULED` 留痕，新建一条 `PENDING` 课次（日期时段 = 拖入的格子）、`origin_type=MAKEUP`、`origin_lesson_id` 指向原待排记录、继承 `bill_id`。新记录上的 `origin_type=MAKEUP` 就是「顺延课次」的标记（日历角标 + 课次列表标签）。与调课/请假同构：旧记录转死、新记录活，活记录唯一不变量由状态决定，不靠特例。
- 暂停：学生在读且暂停时，其 `PENDING` 课次打 `paused_pending=1`，不改状态，仍算未上；恢复时清标记并转 `DEFERRED_PENDING`。
- 退课：该生全部活记录 → `CANCELLED`。

进度按 `count(status IN (COMPLETED, PARTIAL))` 实时统计，不建进度表。

*备选*：顺延待排建独立表。拆表后计费、退课结算、纠错查询都要在两处 union，且「待排消账」需要跨表搬数据，容易破坏不变量。同表 + 可空日期 + 状态枚举代价最小。

### D3 课程带状态与轮次，只随学生联动

`course` 字段：`teacher_id`、`student_id`、`subject_id`、`status`（`ACTIVE` / `CLOSED`）、`round`。唯一约束 `(student_id, subject_id, round)`。学生建档时自动生成 `round=1, ACTIVE` 的课程；学生结课或退课时，其名下 `ACTIVE` 课程置 `CLOSED`；暂停不改课程；复课时创建 `round = max+1` 的新课程并写入当天的 `student_price`。课程不提供增删改接口。

*备选*：课程不存状态，完全靠学生状态派生。无法区分复课后的新旧两门课，也无法记录「这轮课已结束、复课是新单价」。因此保留字段但限定只能由 `StudentStateService` 改写。

### D4 金额与时长类型

金额统一存整数「分」（`unit_price`、`total_amount`、折价金额等），时长存整数分钟。少上折价公式 `round(short_minutes / planned_minutes × 对应收费单明细行单价快照)`，四舍五入到分。扣减入账时总额不小于 0（业务上不会触发截断，只作防御）。

### D5 状态流转集中管理

课次状态流转由 `LessonStateService` 唯一入口负责，内置合法流转表；学生状态流转由 `StudentStateService` 负责。两者每次成功流转在同一事务里调用 `OperationLogger` 写操作记录（对象类型、对象 ID、动作、原状态 → 新状态、备注、附件列表），再提交。

*备选*：各接口各自 set 状态后手工补操作记录。很快就会漏记或状态口径不一致。

### D6 排课保存编排

`POST /api/schedule/save` 请求体：`{ subjectId, month, changes: [{ type: ADD | MOVE | REMOVE | UPDATE | DEFER_MAKEUP, ... }] }`。`DEFER_MAKEUP` 项带 `originLessonId`（待排记录）与落点 `date / slotId`。

单事务顺序：
1. 校验可编辑范围（下月、当月今天及之后；历史月与当月已过日期拒绝）。
2. 校验冲突：同格占用；同学生同日、按时段模板当前起止时间计算区间相交（跨学科同样校验）。每条冲突返回 `{ date, slotId, reason, occupant }`。
3. 应用无冲突变更到课次表；`DEFER_MAKEUP` 项通过冲突校验后新建 `PENDING` 课次（`origin_type=MAKEUP`、继承 `bill_id`、`origin_lesson_id` 指向原待排），同事务把原 `DEFERRED_PENDING` 转 `DEFERRED_SCHEDULED`；冲突的该项失败、原记录保留 `DEFERRED_PENDING`；未拖入排课的在弹窗里只作剩余提示，状态不变。
4. 调课/取消/顺延均调用 `LessonStateService` 并写操作记录。
5. 调用 `billing.generateForMonth(teacherId, month)`（见 D7）。
6. 返回 `{ saved: [...], conflicts: [...], bills: [...] }`。

*备选*：整批失败回滚。用户明确要求冲突格不导致整批失败，所以采用部分成功。

### D7 收费单生成与计费归属

`generateForMonth(teacherId, month)` 逻辑：
1. 取当月内 `bill_id IS NULL` 的课次，按学生分组；同时取这些学生更早月份遗留的未计费课次（往月补计）与 `deduction_state = PENDING` 且 `short_minutes > 0` 的课次（少上折价）。
2. 对学生逐人处理：
   - 该生该月已有账单且状态 `UNPAID`：把本次课次数并入对应学科明细行、重算小计与总额（往月补计加一行带来源月份的明细；折价加负向明细）。
   - 无账单：新建 `bill`（月份 = month，状态 `UNPAID`），明细行按学科汇总 `节数 × 当前 student_price`，往月补计单独成行，折价成负向明细；总额 = 明细小计合计 − 折价合计。
   - 已有账单且 `PAID`：跳过该月；新加课次保持 `bill_id IS NULL`，将在该生下一张生成的账单里成为往月补计。
3. 将本次纳入账单的课次回写 `bill_id`，折价课次 `deduction_state = BILLED`；写操作记录。

幂等保护：`bill_id` 非空不再被扫到；账单唯一 `(student_id, month)`。

*备选*：用定时任务统一出账。与「保存即出账单」的需求不符，且会出现排完课但无账单的空窗。

### D8 少上折价双通道结算

- 主路径：次月调用 `generateForMonth` 时，把 `deduction_state = PENDING` 的折价挂到新账单（见 D7）。
- 兜底：`cron = 0 0 1 1 * ?` 的 `@Scheduled` 月度任务（月初），扫描上月仍为 `PENDING` 的折价；若对应学生无法生成当月账单（停课 / 退课 / 无排课），逐条生成 `refund_pending`，`deduction_state = UNBILLED_REFUND`。
- 互斥条件：只有 `PENDING` 会被两条路径之一消费，消费时用条件更新 `WHERE deduction_state = 'PENDING'` 防重复。单机单实例运行。

### D9 退课结算事务算法

`StudentService.withdraw(studentId)` 单事务：
1. 遍历该生全部 `bill`（状态不为 `CANCELLED`），按 `bill_id` 统计该单活记录中 `COMPLETED` / `PARTIAL` 的数量为已上节数，剩余 `计费节数 − 已上` 为未上节数（`PENDING`、`DEFERRED_PENDING`、`paused_pending` 均计入未上）。
2. `PAID` 且 `未上节数 × 单价快照 > 0`：生成 `refund`（`PENDING_REFUND`，明细行按学科），否则不生成。
3. `UNPAID`：已上 = 0 → 账单置 `CANCELLED`；已上 > 0 → 明细按已上节数 × 单价快照重算、总额重算，保持 `UNPAID`（用户确认的口径 A）。
4. 该生 `bill_id IS NULL` 的活记录：已上（`COMPLETED` / `PARTIAL`）按当前单价线下收取、记入操作记录备注并在结果中返回提示；未上直接作废。不建账单。
5. 该生 `deduction_state = PENDING` 的折价 → 逐条转 `refund_pending`，置 `UNBILLED_REFUND`。
6. 全部活记录 → `CANCELLED`；`ACTIVE` 课程 → `CLOSED`；学生 → `WITHDRAWN`；操作记录写入（学生状态、每张受影响账单、每张退费单）。

### D10 统一留痕与附件

`OperationLogger.write(...)` 为唯一写操作记录入口，同一事务保存 `operation_log` 与 `attachment`（附件存相对 URL）。图片上传走 `/api/files/upload`，落本机磁盘目录并通过静态资源映射对外提供，第一版不做对象存储。

### D11 前端结构与拖拽实现

- 路由：`/admin/*`（管理后台，深色侧栏布局）、`/workbench/*`（工作台布局）；共用 `stores/auth.ts`（Pinia，localStorage 存 token）、`api/request.ts`（注入 `Authorization` 与 `X-Source-Client`）、`stores/enums.ts`（拉取 `/api/meta/enums`）。
- 排课页拆成 `StudentPool.vue`、`ScheduleGrid.vue` 与 `useScheduleDraft.ts`（composable）。拖拽使用原生 HTML5 `dragstart / dragover / drop`，不引入 `vue-draggable-next`：Sortable 类库面向列表排序，二维「池 → 格」「格 → 格」「拖出取消」用原生事件更直接。
- 草稿：key 为 `draft:{teacherId}:{month}:{subjectId}`，保存变更队列到 localStorage；进入页面检测到草稿则恢复并提示「已恢复未保存草稿」；保存成功后清除。
- 冲突展示：保存响应的 `conflicts` 标红对应单元格并悬浮显示原因与占用者。
- 视觉沿用原型：克制、深色侧栏、低饱和主色；组件用 Element Plus，提示统一 `ElMessage` / `ElMessageBox`。

### D12 接口与错误约定

- 前缀 `/api`，JSON；月份查询参数统一 `month=YYYY-MM`。
- 统一响应体 `{ code, message, data }`；业务错误以错误码区分（如冲突、状态不可流转、未认证）。
- 枚举字典接口 `GET /api/meta/enums` 返回状态、学科、动作等 code + 中文标签。
- 服务端入口参数校验失败返回字段级错误，不进入业务。

### D13 数据库与初始化

Flyway 管理迁移：`V1__init_schema.sql`（全部表与索引）、`V2__seed_subject.sql`（语文种子数据）。金额字段 `int`，状态字段 `varchar(32)` 存枚举 code，时间字段 `datetime`（逻辑使用东八区）。表索引覆盖：`lesson(teacher_id, lesson_date)`、`lesson(student_id, lesson_date)`、`lesson(bill_id)`、`lesson(course_id)`、`bill(teacher_id, month)`、`bill_item(bill_id, subject_id)`、`course(teacher_id, student_id)`、`course(student_id, subject_id, round)`、`operation_log(object_type, object_id)`。

## Risks / Trade-offs

- [课次单表状态分支多，查询容易漏过滤] → 所有读取入口统一走 `LessonQuery` 常量方法（活记录 / 未上 / 已上），测试覆盖各状态组合；列表默认只显示当月与活记录。
- [学生表没有 teacher_id，所有查询依赖 course join] → `course(teacher_id, student_id)` 复合索引；学生建档必带至少一门课程，不会出现无归属的学生；隔离测试覆盖跨教师访问。
- [保存排课同时出账单、写留痕，事务路径长] → 单人单机可接受；只对必要行加更新，事务内不调用外部 IO；冲突校验在应用层完成后再写入。
- [已收账单后加课依赖该生下一张账单，若长期不出账单会滞留未计费] → 退课结算对该类课次兜底处理（线下收取或作废并在结果提示）；复课/恢复后首张账单自动扫往月补计。
- [月度结算依赖 @Scheduled 单实例] → 部署模型就是单实例；消费折价使用条件更新防重复，若未来多实例需替换为分布式锁（当前非目标）。
- [折扣总额防御性截断] → 业务已确认不存在超出应付额的情况，仅在 `total = max(0, ...)` 做防御，不产生余额。
- [时段模板改名/改时间后历史课次快照与当前冲突计算基准不同] → 界面在排课页说明冲突按当前时段计算，历史课次详情展示「时段快照」；验收场景覆盖。
- [草稿仅存本地，不感知另一端的修改] → 服务端保存时二次校验冲突，冲突格返回高亮，前端不清空草稿，避免静默覆盖。

## Migration Plan

绿地项目，无存量系统与数据。部署顺序：MySQL 建库 → 后端启动执行 Flyway → 前端构建产物交由 Nginx 静态托管 → 验证种子学科与接口可用。回滚策略：第一版无业务数据，直接停服务、清库重建即可。文档与原型不改动。
