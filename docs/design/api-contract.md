# 后端 REST API 契约（冻结版 v1.0）

> 配套文档：`design.md`（决策 D1–D13）、`backend-design.md`（后端详细设计）、`schema.sql`（16 张表 DDL）。
> 本契约是前后端唯一接口依据；未列出的接口/字段一律视为不存在。

## 0. 总则

- 基准路径：`/api`；除 `POST /api/auth/register`、`POST /api/auth/login` 外，全部接口要求携带 JWT。
- 请求与响应体均为 `application/json; charset=UTF-8`（文件上传除外：`multipart/form-data`）。
- 当前教师只取自令牌，任何接口都不接受请求体/查询参数中的 `teacherId` 作为数据归属依据。
- 跨教师访问任何对象（学生、课次、收费单、退费单、未挂账退款、时段、附件、操作记录等）一律返回 `40401 对象不存在`，不得泄露对象是否存在（D12、teacher-account 数据隔离）。
- 全部接口统一使用 `POST`（查询参数仍走 query string，请求体为 JSON；文件上传为 multipart）。原 `GET`/`PUT`/`DELETE` 语义不变，仅方法改为 `POST`。
- 全部 `/api` 请求（含查询）必须带 `X-Source-Client` 请求头；缺失或取值非法返回 `40003`。仅静态资源 `/uploads/**` 仍为 `GET` 且不校验该头。

## 1. 通用约定

### 1.1 统一响应体

```json
{ "code": 0, "message": "ok", "data": {} }
```

- `code = 0` 表示成功；`data` 可为对象、数组或 `null`。
- `code != 0` 表示业务/校验失败；`data` 一般为 `null`，仅 `40001` 时 `data = { "fieldErrors": [ { "field": "name", "message": "学生姓名不能为空" } ] }`。
- HTTP 状态码：仅「未认证/令牌无效/过期」使用 **HTTP 401**（body 的 `code = 40101`）；其余错误（含参数、业务规则）统一 **HTTP 200** + 非 0 `code`，由前端按 `code` 判定；未知异常 HTTP 200 + `code = 50000`。
- 未匹配路径由 Spring 默认 404 处理，不保证返回统一包装体。

### 1.2 错误码分段

| 段 | 含义 | code | 说明 |
|---|---|---|---|
| 0 | 成功 | `0` | |
| 400xx | 请求/参数/校验错误 | `40001` | 参数校验失败（`data.fieldErrors` 给出字段级错误） |
| | | `40002` | 月份/日期/时间格式非法（`month` 须 `YYYY-MM`、日期 `YYYY-MM-DD`、时刻 `HH:mm`） |
| | | `40003` | 写请求缺少或非法的 `X-Source-Client` |
| | | `40004` | 请求体格式非法（JSON 解析失败、类型不匹配、multipart 解析失败） |
| | | `40005` | 上传文件类型或大小不合规 |
| 401xx | 未认证/登录失败 | `40101` | 未登录、令牌缺失、无效或过期（HTTP 401） |
| | | `40102` | 手机号或密码错误 |
| | | `40103` | 原密码错误 |
| | | `40104` | 微信授权失败（code 无效、已使用、微信接口异常） |
| | | `40105` | 本环境未配置小程序 AppID / AppSecret，微信登录不可用 |
| | | `40106` | 手机号未注册（仅 `POST /api/auth/wechat/bind` 返回，提示先在电脑端注册） |
| 404xx | 不存在 | `40401` | 对象不存在（统一含跨教师访问） |
| 409xx | 冲突/重复 | `40901` | 手机号已注册 |
| | | `40902` | 同一学生同一学科收费标准重复 |
| | | `40903` | 课后记录已存在（每课次最多一条） |
| | | `40904` | 该微信（openid）已绑定其他教师账号 |
| 422xx | 状态/规则不允许 | `42201` | 状态不可流转（含暂停待排课次不可操作、非待上课不可点完成等） |
| | | `42202` | 课次不在可操作时间范围内（未来日期、早于上月、非待上课/暂停待排） |
| | | `42203` | 排课月份或日期超出可编辑范围（非当月/下月，或当月已过日期） |
| | | `42204` | 收费单已生成，课次不可取消（`bill_id` 非空，请改调课或顺延） |
| | | `42205` | 单据当前状态不允许该操作（非未收不能标记已收、非已收不能撤销、非待退不能标记已退、非待处理不能标记已转账等） |
| | | `42206` | 学生当前状态不允许该操作 |
| | | `42207` | 纠错规则不允许（仅允许 已完成/部分上课 ↔ 请假） |
| | | `42208` | 折价已入账或已转未挂账，不可改判为请假 |
| | | `42209` | 顺延待排已补/已撤销，原课次不可改判回已完成/部分上课 |
| | | `42210` | 学生缺少学科收费标准，无法生成收费单（数据不完整） |
| 500xx | 系统错误 | `50000` | 系统内部错误 |

排课保存中的「单条变更冲突」不是错误码：整单仍返回 `code = 0`，冲突项在 `data.conflicts` 中返回（见 §8.2）。

### 1.3 分页

所有分页列表接口统一 Query：`page`（int，默认 1，≥1）、`size`（int，默认 20，1–100），响应 `data` 统一为：

```json
{ "list": [], "total": 128, "page": 1, "size": 20 }
```

### 1.4 字段格式

| 类型 | 格式 | 示例 |
|---|---|---|
| 日期 `date` | `YYYY-MM-DD` | `2027-01-05` |
| 时间戳 `datetime` | `YYYY-MM-DD HH:mm:ss` | `2027-01-05 20:15:00` |
| 月份 `month` | `YYYY-MM` | `2027-01` |
| 一天内时刻 `time` | `HH:mm`（24 小时制） | `09:00` |
| 金额 | 整数，单位「分」 | `20000` 表示 ¥200.00 |
| 时长 | 整数，单位「分钟」 | `90` 表示 1.5 小时 |

所有时间按东八区（`Asia/Shanghai`）解释与返回；服务端不接受客户端传入的时区。

所有列表的 `keyword` 查询参数去首尾空白后长度 ≤20 字符，超限返回 `40001`（字段 `keyword`）；适用于学生列表、学生筛选、课次列表、历史待补列表、反馈收件箱。

### 1.5 请求头

| 请求头 | 必填范围 | 取值 | 说明 |
|---|---|---|---|
| `Authorization` | 除注册/登录外全部接口 | `Bearer <jwt>` | 缺失/过期/无效 → HTTP 401 + `40101` |
| `X-Source-Client` | 全部 `/api` 请求（含查询） | `web-admin` / `web-workbench` / `miniapp` | 写入操作记录 `source_client`；缺失/非法 → `40003`；`system` 仅服务端内部使用，不接受客户端传入 |

### 1.6 公共对象（跨接口复用）

**AttachmentVO**：`{ "id": long, "url": string }`（`url` 为相对路径，如 `/uploads/2026/12/5e1c...png`）

**OperationLogVO**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | long | |
| `studentId` / `studentName` | long / string \| null | 所属学生 ID / 姓名 |
| `objectType` / `objectTypeLabel` | string | 对象类型 code / 中文 |
| `objectId` | long | 对象 ID |
| `action` / `actionLabel` | string | 动作 code / 中文（见 §1.7.12） |
| `fromStatus` / `fromStatusLabel` | string \| null | 原状态 code / 中文（新增类动作为 `null`） |
| `toStatus` / `toStatusLabel` | string \| null | 新状态 code / 中文 |
| `remark` | string | 备注，可空串 |
| `extra` | object \| null | 扩展信息（已解析后的 JSON 对象，如 `{"originalPaidDate":"2026-12-28"}`、`{"actualMinutes":30,"shortMinutes":90,"deductionAmount":15000}`、`{"originalUnitPrice":20000,"newUnitPrice":22000}`） |
| `attachments` | AttachmentVO[] | 图片附件 |
| `actorId` / `actorName` | long / string | 操作人（教师）ID / 姓名 |
| `sourceClient` / `sourceClientLabel` | string | 来源端 code / 中文 |
| `traceId` | string \| null | 助手动作链路 ID；普通业务请求为 null |
| `createdAt` | datetime | 操作时间 |

**说明**：对象维度（课次 / 收费单 / 退费单）的操作记录**内嵌在各自详情响应** `operationLogs` 字段中（倒序），不提供独立的「按对象查询」接口；学生维度合并查询提供 `POST /api/students/{id}/operation-logs`；跨学生全局组合筛选查询提供 `POST /api/operation-logs`（§5.7a）。

**LessonListItemVO**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | long | 课次 ID |
| `studentId` / `studentName` | long / string | 学生 |
| `subjectId` / `subjectName` | long / string | 学科（由 `course.subject_id` 带出） |
| `courseId` | long | 课程 ID |
| `lessonDate` | date \| null | 上课日期；顺延待排为 `null` |
| `slotId` | long \| null | 生成时时段模板 ID（网格列定位用） |
| `slotName` / `slotStart` / `slotEnd` | string / time / time | 时段快照 |
| `plannedMinutes` | int | 计划时长（分钟） |
| `actualMinutes` | int \| null | 实上时长（分钟） |
| `shortMinutes` | int | 少上时长（分钟） |
| `status` / `statusLabel` | string | 课次状态 code；`statusLabel` 为展示标签：当 `status=PENDING && pausedPending=true` 时为「暂停待排」，否则为状态中文 |
| `pausedPending` | boolean | 暂停待排标记 |
| `originType` / `originTypeLabel` | string | 来源类型 |
| `isMakeup` | boolean | 是否顺延课次（`originType = MAKEUP`，日历/列表「顺延」标） |
| `originLessonId` | long \| null | 来源课次/原顺延待排记录 ID |
| `originLessonDate` | date \| null | 来源记录日期（顺延待排展示原日期用；无则 `null`） |
| `billId` / `billMonth` | long \| null / string \| null | 计费归属收费单及月份；`null` 表示未计费 |
| `deductionState` / `deductionStateLabel` | string \| null | 少上折价状态 |
| `deductionAmount` | int | 少上折价金额（分），无折价为 0 |
| `remark` | string | 留痕说明 |
| `hasNote` | boolean | 是否已有课后记录 |
| `createdAt` / `updatedAt` | datetime | |

**LessonNoteVO**：`{ "lessonId": long, "content": string, "homework": string, "feedback": string, "createdAt": datetime, "updatedAt": datetime }`

**LessonDetailVO** = `LessonListItemVO` 全部字段 + `note: LessonNoteVO | null` + `operationLogs: OperationLogVO[]`（对象维度 `objectType=LESSON` 倒序）。

**LessonActionVO**：`{ "lesson": LessonDetailVO, "deferredLessonId": long | null, "cancelledDeferredLessonId": long | null }`
- 完成/部分上课：`deferredLessonId=null`、`cancelledDeferredLessonId=null`
- 请假 / 纠错改判请假：`deferredLessonId` = 新生成的顺延待排记录 ID
- 纠错改判已完成/部分上课：`cancelledDeferredLessonId` = 被撤销的顺延待排记录 ID

**BillItemVO**：`{ "id": long, "subjectId": long, "subjectName": string, "itemType": "NORMAL"|"PRIOR_MONTH", "itemTypeLabel": string, "sourceMonth": "YYYY-MM", "lessonCount": int, "unitPrice": int(分), "subtotal": int(分) }`

**BillDeductionVO**：`{ "id": long, "lessonId": long, "subjectId": long, "subjectName": string, "sourceMonth": "YYYY-MM", "sourceLessonDate": date|null, "shortMinutes": int, "plannedMinutes": int, "deductionAmount": int(分) }`

**BillListItemVO**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | long | 收费单 ID |
| `month` | `YYYY-MM` | 收费月份 |
| `studentId` / `studentName` | long / string | 学生 |
| `totalAmount` | int | 总额（分）= Σ`items.subtotal` − `deductionTotal` |
| `status` / `statusLabel` | string | `UNPAID` / `PAID` / `CANCELLED` |
| `paidDate` | date \| null | 收款日期（未收/已取消为 `null`） |
| `remark` | string | 最近一次收款/撤销备注 |
| `items` | BillItemVO[] | 明细行（正常 + 往月补计） |
| `deductionTotal` | int | 少上折价扣减合计（分，正数） |
| `deductions` | BillDeductionVO[] | 少上扣减明细 |
| `createdAt` / `updatedAt` | datetime | |

**BillDetailVO** = `BillListItemVO` + `operationLogs: OperationLogVO[]`（`objectType=BILL` 倒序）。

**RefundItemVO**：`{ "id": long, "subjectId": long, "subjectName": string, "lessonCount": int, "unitPrice": int(分), "subtotal": int(分) }`

**RefundListItemVO**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | long | 退费单 ID |
| `studentId` / `studentName` | long / string | 学生 |
| `billId` / `billMonth` | long / `YYYY-MM` | 原收费单及月份 |
| `totalAmount` | int | 退费金额（分） |
| `status` / `statusLabel` | string | `PENDING_REFUND` 待退 / `REFUNDED` 已退 |
| `refundDate` | date \| null | 实际到账日期 |
| `remark` | string | 备注 |
| `items` | RefundItemVO[] | 退课明细（分学科） |
| `createdAt` / `updatedAt` | datetime | |

**RefundDetailVO** = `RefundListItemVO` + `operationLogs: OperationLogVO[]`（`objectType=REFUND` 倒序）。

**RefundPendingVO**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | long | |
| `studentId` / `studentName` | long / string | 学生 |
| `sourceLessonId` | long | 来源课次 ID |
| `sourceMonth` | `YYYY-MM` | 来源月份（折价发生月） |
| `sourceLessonDate` | date \| null | 来源课次日期 |
| `subjectId` / `subjectName` | long / string | 学科 |
| `shortMinutes` / `plannedMinutes` | int | 少上时长 / 计划时长 |
| `amount` | int | 金额（分） |
| `status` / `statusLabel` | string | `PENDING` 待处理 / `PROCESSED` 已处理 |
| `processedAt` | datetime \| null | 处理时间 |
| `remark` | string | 处理备注 |
| `createdAt` | datetime | |

### 1.7 枚举 code 全表（唯一来源：`POST /api/meta/enums`）

后端 `com.css.common.enums` 为唯一定义，`POST /api/meta/enums` 返回 `data = { "<枚举名>": [ { "code": "...", "label": "..." } ] }`。前端不得复制枚举定义（仅可按 `code` 引用）。`operationAction` 项额外带 `objectType`；`lessonStatus` 中带 `"derived": true` 的项为派生展示态、不落库。

**1.7.1 `lessonStatus` 课次状态**

| code | label | 是否活记录 | 说明 |
|---|---|---|---|
| `PENDING` | 待上课 | 是 | 有日期；`pausedPending=true` 时展示为「暂停待排」 |
| `COMPLETED` | 已完成 | 是 | |
| `PARTIAL` | 部分上课 | 是 | 带实上/少上时长与折价 |
| `DEFERRED_PENDING` | 顺延待排 | 是 | 无日期（`lessonDate=null`） |
| `DEFERRED_SCHEDULED` | 顺延已补 | 否 | 原顺延待排留痕 |
| `RESCHEDULED` | 调课 | 否 | 原课次留痕 |
| `LEAVE` | 请假 | 否 | 原课次留痕 |
| `CANCELLED` | 已作废 | 否 | 取消排课 / 退课 / 纠错撤销顺延 / 顺延原课次留痕 |
| `PAUSED_PENDING` | 暂停待排 | 是（派生） | `derived: true`；= `status=PENDING` 且 `pausedPending=true`，仅用于展示标签与列表筛选 |

**1.7.2 `studentStatus`**：`ACTIVE` 在读、`PAUSED` 暂停、`CLOSED` 结课、`WITHDRAWN` 退课

**1.7.3 `courseStatus`**：`ACTIVE` 在读、`CLOSED` 结课

**1.7.4 `billStatus`**：`UNPAID` 未收、`PAID` 已收、`CANCELLED` 已取消

**1.7.5 `billItemType`**：`NORMAL` 正常计费、`PRIOR_MONTH` 往月补计

**1.7.6 `refundStatus`**：`PENDING_REFUND` 待退、`REFUNDED` 已退

**1.7.7 `refundPendingStatus`**：`PENDING` 待处理、`PROCESSED` 已处理

**1.7.8 `originType` 顺延来源 / 课次来源**：`NEW` 新增排课、`RESCHEDULE` 调课生成、`DEFER` 顺延待排、`MAKEUP` 顺延补课

**1.7.9 `deductionState` 少上折价状态**（`null` 表示无折价）：`PENDING` 待入账、`BILLED` 已入账账单、`UNBILLED_REFUND` 已转未挂账退款

**1.7.10 `sourceClient` 来源端**：`web-admin` Web 管理后台、`web-workbench` Web 工作台、`miniapp` 小程序、`system` 系统任务（仅服务端定时任务写入操作记录时使用，禁止作为 `X-Source-Client` 请求头）

**1.7.11 `objectType` 操作记录对象类型**：`LESSON` 课次、`BILL` 收费单、`REFUND` 退费单、`REFUND_PENDING` 未挂账退款、`STUDENT` 学生

**1.7.12 `operationAction` 操作动作**（`{code, label, objectType}`）

| code | label | objectType | from → to |
|---|---|---|---|
| `LESSON_CREATE` | 新增排课 | LESSON | null → PENDING |
| `LESSON_RESCHEDULE` | 调课（原课次留痕） | LESSON | PENDING → RESCHEDULED |
| `LESSON_COMPLETE` | 完成 | LESSON | PENDING → COMPLETED |
| `LESSON_PARTIAL` | 部分上课 | LESSON | PENDING → PARTIAL |
| `LESSON_LEAVE` | 请假 | LESSON | PENDING → LEAVE |
| `LESSON_CORRECT_TO_LEAVE` | 纠错改判请假 | LESSON | COMPLETED/PARTIAL → LEAVE |
| `LESSON_CORRECT_TO_COMPLETED` | 纠错改判已完成 | LESSON | LEAVE → COMPLETED |
| `LESSON_CORRECT_TO_PARTIAL` | 纠错改判部分上课 | LESSON | LEAVE → PARTIAL |
| `LESSON_CORRECT_CANCEL_DEFER` | 纠错撤销顺延待排 | LESSON | DEFERRED_PENDING → CANCELLED |
| `LESSON_DEFER` | 顺延（原课次作废留痕） | LESSON | PENDING → CANCELLED |
| `LESSON_DEFER_PENDING` | 生成顺延待排 | LESSON | null → DEFERRED_PENDING |
| `LESSON_MAKEUP_ARCHIVE` | 顺延补课归档（原待排转顺延已补） | LESSON | DEFERRED_PENDING → DEFERRED_SCHEDULED |
| `LESSON_MAKEUP_APPLY` | 顺延补课（新建顺延课次） | LESSON | null → PENDING |
| `LESSON_PAUSE_PENDING` | 暂停待排 | LESSON | PENDING → PENDING |
| `LESSON_PAUSE_RESUME` | 暂停恢复转顺延待排 | LESSON | PENDING → DEFERRED_PENDING |
| `LESSON_CANCEL` | 取消排课 | LESSON | PENDING → CANCELLED |
| `LESSON_WITHDRAW_CANCEL` | 退课作废 | LESSON | PENDING/COMPLETED/PARTIAL/DEFERRED_PENDING → CANCELLED |
| `BILL_GENERATE` | 生成收费单 | BILL | null → UNPAID |
| `BILL_RECALCULATE` | 并入重算 | BILL | UNPAID → UNPAID |
| `BILL_REVIVE` | 复活重算（已取消恢复未收） | BILL | CANCELLED → UNPAID |
| `BILL_MARK_PAID` | 标记已收 | BILL | UNPAID → PAID |
| `BILL_REVOKE_PAID` | 撤销收款 | BILL | PAID → UNPAID |
| `BILL_CANCEL` | 退课取消 | BILL | UNPAID → CANCELLED |
| `BILL_WITHDRAW_RECALC` | 退课重算 | BILL | UNPAID → UNPAID |
| `REFUND_GENERATE` | 生成退费单 | REFUND | null → PENDING_REFUND |
| `REFUND_MARK_REFUNDED` | 标记已退 | REFUND | PENDING_REFUND → REFUNDED |
| `REFUND_PENDING_GENERATE` | 生成未挂账退款 | REFUND_PENDING | null → PENDING |
| `REFUND_PENDING_PROCESS` | 标记已转账 | REFUND_PENDING | PENDING → PROCESSED |
| `STUDENT_CLOSE` | 结课 | STUDENT | ACTIVE → CLOSED |
| `STUDENT_PAUSE` | 暂停 | STUDENT | ACTIVE → PAUSED |
| `STUDENT_RESUME` | 恢复 | STUDENT | PAUSED → ACTIVE |
| `STUDENT_WITHDRAW` | 退课 | STUDENT | ACTIVE/PAUSED → WITHDRAWN |
| `STUDENT_REOPEN` | 复课 | STUDENT | WITHDRAWN → ACTIVE |
| `STUDENT_PRICE_UPDATE` | 改单价 | STUDENT | null → null |

**1.7.13 `gender`**：`MALE` 男、`FEMALE` 女、`UNKNOWN` 未知（可否不填，不填存空串）

**1.7.14 `scheduleChangeType`**：`ADD` 新增排课、`MOVE` 调课、`REMOVE` 取消排课、`UPDATE` 修改课次、`DEFER_MAKEUP` 顺延补课

**1.7.15 `scheduleConflictReason`**（排课保存返回的冲突原因，含 `label`）

| code | label | 触发 |
|---|---|---|
| `CELL_OCCUPIED` | 该格已有排课 | 同一教师同日同一 `slotId` 已有有日期活课次（跨学科同样占用） |
| `TIME_OVERLAP` | 该学生同日已有时间重叠的课次 | 同学生同日、按当前时段模板起止时间计算区间相交（跨学科） |
| `STUDENT_NOT_AVAILABLE` | 学生非在读或无该学科在读课程 | 学生不存在/非 `ACTIVE`/无该学科 `ACTIVE` 课程 |
| `SUBJECT_MISMATCH` | 学科与当前排课学科不一致 | 课次或顺延记录所属学科 ≠ 请求 `subjectId` |
| `LESSON_NOT_FOUND` | 课次不存在 | 课次/顺延记录不存在或不属于当前教师 |
| `LESSON_NOT_MOVABLE` | 课次当前状态不允许该操作 | 非 `PENDING` 或 `pausedPending=true` |
| `LESSON_DATE_READONLY` | 课次所在日期只读 | 源课次日期在当月已过日期 |
| `SLOT_NOT_FOUND` | 时段模板不存在 | `slotId` 不存在或不属于当前教师 |
| `CROSS_MONTH_NOT_ALLOWED` | 跨月调课不允许，请走顺延 | 调课目标月份 ≠ 原课次归属月 |
| `BILLED_CANNOT_REMOVE` | 已计费课次不可取消，请改调课或顺延 | `REMOVE` 时 `billId != null` |
| `BILLED_CANNOT_CHANGE_STUDENT` | 已计费课次不可更换学生 | `UPDATE` 改 `studentId` 时 `billId != null` |
| `DEFERRED_NOT_PENDING` | 原记录不是顺延待排 | `DEFER_MAKEUP` 的 `originLessonId` 状态 ≠ `DEFERRED_PENDING` |
| `INVALID_CHANGE` | 变更字段缺失或非法 | 缺少该类型必填字段、目标格与原格相同等 |
| `DUPLICATE_CHANGE` | 同一目标重复提交 | 同一请求内重复引用的目标（如同一课次/同一顺延记录） |

**1.7.16 `billGenerateAction`**（排课保存响应 `bills[].action`，仅响应使用）：`CREATED` 新建收费单、`UPDATED` 并入重算、`REVIVED` 复活重算、`SKIPPED_PAID` 已收跳过（新加课次保持未计费，待下张账单往月补计）

**1.7.17 `deferredOutcome`**（排课保存响应 `deferredSummary.items[].outcome`）：`PLACED` 本次补课、`CONFLICT` 落点冲突未补、`NOT_PLACED` 本次未排入

**1.7.18 `lessonStatus`/`studentStatus` 的 from/toStatus 标签**：操作记录中的 `fromStatusLabel`/`toStatusLabel` 统一按对应对象（课次→`lessonStatus`、收费单→`billStatus`、退费单→`refundStatus`、未挂账退款→`refundPendingStatus`、学生→`studentStatus`）的标签映射；`null` 状态标签为 `null`。

### 1.8 端点总览

| # | Method | Path | 用途 | 写请求 |
|---|---|---|---|---|
| 1 | POST | `/api/auth/register` | 注册并登录 | 是 |
| 2 | POST | `/api/auth/login` | 登录 | 是 |
| 3 | POST | `/api/teachers/me` | 当前教师信息 | 否 |
| 4 | POST | `/api/teachers/me/profile` | 保存画像 | 是 |
| 5 | POST | `/api/teachers/me/password` | 修改密码 | 是 |
| 6 | POST | `/api/meta/enums` | 枚举字典 | 否 |
| 7 | POST | `/api/subjects` | 学科只读列表 | 否 |
| 8 | POST | `/api/students` | 学生列表 | 否 |
| 9 | POST | `/api/students/create` | 新增学生（含分学科收费标准） | 是 |
| 10 | POST | `/api/students/{id}` | 学生详情 | 否 |
| 11 | POST | `/api/students/{id}/update` | 编辑档案 | 是 |
| 12 | POST | `/api/students/{id}/prices/{subjectId}` | 改单价 | 是 |
| 13 | POST | `/api/students/{id}/close` | 结课 | 是 |
| 14 | POST | `/api/students/{id}/pause` | 暂停 | 是 |
| 15 | POST | `/api/students/{id}/resume` | 恢复 | 是 |
| 16 | POST | `/api/students/{id}/withdraw` | 退课（整退结算） | 是 |
| 17 | POST | `/api/students/{id}/reopen` | 复课 | 是 |
| 18 | POST | `/api/students/{id}/operation-logs` | 学生维度操作记录（合并倒序） | 否 |
| 19 | POST | `/api/slots` | 时段模板列表 | 否 |
| 20 | POST | `/api/slots/create` | 新增时段 | 是 |
| 21 | POST | `/api/slots/{id}` | 编辑时段 | 是 |
| 22 | POST | `/api/slots/{id}/delete` | 删除时段 | 是 |
| 23 | POST | `/api/slots/sort` | 时段排序 | 是 |
| 24 | POST | `/api/lessons` | 课次列表 | 否 |
| 25 | POST | `/api/lessons/{id}` | 课次详情（含课后记录、操作记录） | 否 |
| 26 | POST | `/api/lessons/{id}/complete` | 完成 | 是 |
| 27 | POST | `/api/lessons/{id}/partial` | 部分上课 | 是 |
| 28 | POST | `/api/lessons/{id}/leave` | 请假 | 是 |
| 29 | POST | `/api/lessons/{id}/correct` | 后台纠错 | 是 |
| 30 | POST | `/api/lessons/{id}/note` | 补录课后记录 | 是 |
| 31 | POST | `/api/lessons/{id}/note/update` | 修改课后记录 | 是 |
| 32 | POST | `/api/schedule` | 排课网格数据 | 否 |
| 33 | POST | `/api/schedule/save` | 批量保存排课 | 是 |
| 34 | POST | `/api/bills` | 收费单列表 | 否 |
| 35 | POST | `/api/bills/{id}` | 收费单详情 | 否 |
| 36 | POST | `/api/bills/{id}/mark-paid` | 标记已收 | 是 |
| 37 | POST | `/api/bills/{id}/revoke-paid` | 撤销收款 | 是 |
| 38 | POST | `/api/refunds` | 退费单列表 | 否 |
| 39 | POST | `/api/refunds/{id}` | 退费单详情 | 否 |
| 40 | POST | `/api/refunds/{id}/mark-refunded` | 标记已退 | 是 |
| 41 | POST | `/api/refund-pendings` | 未挂账退款列表 | 否 |
| 42 | POST | `/api/refund-pendings/{id}/transfer` | 标记已转账 | 是 |
| 43 | POST | `/api/files/upload` | 图片上传 | 是 |
| 44 | POST | `/api/dashboard/stats` | 看板四项指标 | 否 |
| 45 | POST | `/api/workbench/overview` | 工作台概览（指标+今日课表+待办） | 否 |
| 46 | POST | `/api/workbench/month-lessons` | 工作台本月排课 | 否 |
| 47 | POST | `/api/workbench/missed-lessons` | 工作台上月漏点 | 否 |
| 48 | POST | `/api/operation-logs` | 全局操作记录（跨学生组合筛选） | 否 |
| 49 | POST | `/api/auth/refresh` | 令牌续期（旧令牌换新） | 否 |
| 50 | POST | `/api/teachers/me/delete` | 注销当前教师账号 | 是 |
| 51 | POST | `/api/students/import` | 批量导入学生 | 是 |
| 52 | POST | `/api/students/{id}/delete` | 物理删除学生 | 是 |
| 53 | POST | `/api/bills/paid-month` | 按收款月查询已收收费单 | 否 |
| 54 | POST | `/api/workbench/month-summary` | 工作台月度概况 | 否 |
| 55 | POST | `/api/workbench/attendance` | 月度上课情况网格 | 否 |
| 56 | POST | `/api/workbench/students` | 工作台快捷学生检索 | 否 |
| 57 | GET | `/api/teachers/me/onboarding` | 新教师上手清单四项完成态（只读） | 否 |
| 58 | POST | `/api/teachers/me/guide-ack` | 标记引导已读（幂等） | 是 |

---

## 2. 账号与教师

### 2.1 `POST /api/auth/register` 注册并登录

- 请求头：`X-Source-Client` 必填；不需要 `Authorization`。
- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `phone` | string | 是 | 11 位手机号，`^1\d{10}$`，全局唯一 |
| `password` | string | 是 | 8–20 位 |
| `name` | string | 否 | 姓名/称呼，≤20 字符 |
| `city` | string | 否 | 所在城市，≤20 字符 |

- 处理规则：创建教师（密码 BCrypt 加盐哈希）；`profileCompleted = (name 非空 && city 非空)`；同步签发 JWT 并记录 `lastLoginAt`。
- 响应 `data`（LoginResultVO）：`{ "token": "<jwt>", "teacher": TeacherVO }`
- TeacherVO：`{ "id": long, "phone": string, "name": string, "city": string, "openid": string|null, "profileCompleted": boolean, "lastLoginAt": datetime|null, "createdAt": datetime, "adminChecklistDismissedAt": datetime|null, "workbenchGuideSeenAt": datetime|null, "miniappGuideSeenAt": datetime|null }`（`openid` 未绑定微信时为 `null`；三个引导标记字段未写入时为 `null`）
- 传输注意：`profileCompleted=false` 时（注册未填画像）前端进入画像引导，调用 §2.4 保存画像。
- 错误：`40001`（手机号/密码/姓名/城市不合法）、`40003`、`40901`（手机号已注册）。

### 2.2 `POST /api/auth/login` 登录

- 请求头：`X-Source-Client` 必填；不需要 `Authorization`。
- 请求体：`{ "phone": string 必填, "password": string 必填 ≤20 字符 }`
- 处理规则：校验手机号与密码；更新 `lastLoginAt`；签发 JWT（载荷 `sub = teacherId`、`phone`、`tv`、`sst`）。同一手机号或来源地址 60 秒内连续失败 5 次后进入 60 秒退避，退避期内一律按 `40102` 返回（与密码错误同码同文案）。
- 响应 `data`：LoginResultVO（同上）。
- 错误：`40001`、`40003`、`40102`（统一提示「手机号或密码错误」，不区分账号不存在、密码错误与失败退避）。

### 2.2a `POST /api/auth/refresh` 令牌续期

- 请求头：`X-Source-Client` 必填；`Authorization` 可携带已过期令牌（不强求）。
- 请求体：`{ "token": string 必填 ≤2048 字符（已签发的旧 JWT，可已过期） }`
- 处理规则：验签并忽略过期时间解析旧令牌；校验 `tokenVersion` 与账号存在且未注销；通过后按当前账号签发新 JWT（载荷同登录，含最新 `tokenVersion`，并沿用原 `sst` 会话起始时间）。会话绝对期限取 `app.jwt.max-session-days`（默认 30 天），从会话起始时间起算，超过期限一律拒绝刷新。
- 响应 `data`：LoginResultVO（同上，含新 `token` 与最新 `TeacherVO`）。
- 错误：`40001`、`40003`、`40101`（签名非法 / 账号不存在 / 已注销 / 令牌版本不一致 / 会话超过绝对期限）。
- 说明：前端请求层在收到 `40101` 时单飞调用本接口换发令牌并重放原请求；刷新失败才清会话并跳转登录。

### 2.2b `POST /api/auth/wechat/bind` 小程序微信绑定并登录

- 请求头：`X-Source-Client: miniapp` 必填；不需要 `Authorization`（公开端点）。
- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `code` | string | 是 | `wx.login` 临时登录凭证，≤128 字符，一次性 |
| `phone` | string | 是 | 11 位手机号，`^1\d{10}$`，须已在电脑端注册 |
| `password` | string | 是 | 电脑端登录密码，≤20 字符 |

- 处理规则：
  1. `code` 换 `openid`：未配置 AppID / AppSecret 返回 `40105`；`code` 无效、已使用或微信接口异常返回 `40104`。
  2. 按 `phone` 查未注销教师：**不存在返回 `40106`**（提示该手机号尚未注册，请先在电脑端注册）；存在但密码错误返回 `40102`。两者均计入失败次数，与 Web 登录共用退避规则（同一手机号或来源地址 60 秒内失败 5 次后进入 60 秒退避，退避期内一律 `40102`）。
  3. `openid` 已被其他教师占用返回 `40904`（含并发唯一键冲突兜底）。
  4. 教师已绑定同一 `openid` 时幂等成功，不重复写库；否则写入 `openid`。
  5. 绑定成功即视为一次登录：更新 `lastLoginAt`、补默认时段并签发 JWT（载荷同 §2.2）。
- 响应 `data`（LoginResultVO）：`{ "token": "<jwt>", "teacher": TeacherVO }`（`teacher.openid` 为本次绑定的 openid）。
- 错误：`40001`、`40003`、`40102`、`40104`、`40105`、`40106`、`40904`。
- 说明：`40106` 只在本接口返回，Web 端 `/api/auth/login` 仍统一 `40102`，不暴露账号是否注册。

### 2.2c `POST /api/auth/wechat/unbind` 解绑微信

- 请求头：`Authorization` 必填（当前教师令牌）；`X-Source-Client: miniapp` 必填。
- 请求体：无（可传 `{}`）。
- 处理规则：清空当前教师 `openid`；幂等，未绑定时也返回成功；不影响已签发令牌，原手机号 + 密码可再次绑定同一或其他微信。
- 响应 `data`：`null`。
- 错误：`40003`、`40101`。

### 2.3 `POST /api/teachers/me` 当前教师信息

- 响应 `data`：TeacherVO。

### 2.4 `POST /api/teachers/me/profile` 保存画像

- 请求体：`{ "name": string 必填 1–20, "city": string 必填 1–20 }`
- 处理规则：保存后 `profileCompleted = true`；首次登录画像引导复用此接口。
- 响应 `data`：TeacherVO。
- 错误：`40001`。

### 2.5 `POST /api/teachers/me/password` 修改密码

- 请求体：`{ "oldPassword": string 必填, "newPassword": string 必填 8–20 且 ≠ oldPassword }`
- 处理规则：校验旧密码；同事务更新密码哈希并自增 `token_version`，成功即吊销该账号全部旧令牌（旧令牌访问受保护接口返回 `401` + `40101`），并以改密时刻为新会话起点签发新令牌。
- 响应 `data`（LoginResultVO）：`{ "token": "<jwt>", "teacher": TeacherVO }`；调用方须用返回的新 token 替换本地旧 token。
- 错误：`40001`、`40103`（原密码错误）。

### 2.6 `POST /api/teachers/me/delete` 注销当前教师账号

- 请求体：`{ "password": string 必填 ≤20 字符 }`
- 处理规则：校验当前密码；软删除账号（写入 `deleted_at`）并自增 `token_version`，使所有已签发令牌立即失效；保留业务数据用于审计，手机号保持占用不可再次注册。
- 响应 `data`：`null`。
- 错误：`40001`、`40003`、`40103`（密码错误）。

### 2.7 `GET /api/teachers/me/onboarding` 新教师上手清单完成态（只读）

- 请求头：`Authorization` 必填（当前教师令牌）；GET 读请求不需要 `X-Source-Client`。
- 请求体 / 查询参数：无。
- 处理规则：按当前教师（只取自 JWT）做存在性计数，不写任何表，不存进度：
  - `hasStudent`：存在任意 `css_course` 行（`css_student` 无 `teacher_id`，教师的学生经 `css_course.teacher_id` 关联）；
  - `hasLesson`：存在任意课次（不限月份、不限状态）；
  - `hasCompletedLesson`：存在状态为「已完成 / 部分上课」的课次（`COMPLETED` / `PARTIAL`，同 `LessonQuery.TAUGHT` 口径）；
  - `hasPaidBill`：存在已收收费单（`bill.status = PAID`）。
- 响应 `data`：`{ "hasStudent": boolean, "hasLesson": boolean, "hasCompletedLesson": boolean, "hasPaidBill": boolean }`。
- 错误：`40101`。

### 2.8 `POST /api/teachers/me/guide-ack` 标记引导已读

- 请求头：`Authorization` 必填（当前教师令牌）；`X-Source-Client` 必填。
- 请求体：`{ "scene": "ADMIN_CHECKLIST" | "WORKBENCH" | "MINIAPP" 必填 }`
- 处理规则：按 `scene` 只写当前教师对应列（`ADMIN_CHECKLIST` → `admin_checklist_dismissed_at`、`WORKBENCH` → `workbench_guide_seen_at`、`MINIAPP` → `miniapp_guide_seen_at`）；幂等：仅当该列为空时写入当前时间，已有值不覆盖。教师身份只取自令牌，忽略请求体中的任何 `teacherId`。
- 响应 `data`：TeacherVO（更新后的教师信息，含三个引导标记字段）。
- 错误：`40001`（`scene` 缺失或非法，`data.fieldErrors` 给出 `scene`）、`40003`、`40101`、`40401`。

---

## 3. 元数据

### 3.1 `POST /api/meta/enums` 枚举字典

- 响应 `data`：枚举名 → 枚举项数组的对象，键为：
  `lessonStatus`、`studentStatus`、`courseStatus`、`billStatus`、`billItemType`、`refundStatus`、`refundPendingStatus`、`originType`、`deductionState`、`sourceClient`、`objectType`、`operationAction`、`gender`、`scheduleChangeType`、`scheduleConflictReason`、`billGenerateAction`、`deferredOutcome`。
- 枚举项形状：`{ "code": string, "label": string }`；`operationAction` 项额外 `"objectType": string`；`lessonStatus` 中 `PAUSED_PENDING` 项额外 `"derived": true`。全部取值见 §1.7。

---

## 4. 学科

### 4.1 `POST /api/subjects` 学科只读列表

- Query：`enabledOnly`（boolean，可选，默认 `false`；`true` 仅返回启用学科，供排课页/工作台学科选择器使用）。
- 排序：`sortOrder` 升序、`id` 升序。`data` 为数组（非分页）。
- 响应 `data[]`（SubjectVO）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | long | |
| `name` | string | 学科名称 |
| `enabled` | boolean | 是否启用 |
| `sortOrder` | int | 排序值 |
| `studentCount` | int | 当前教师名下修读该学科且学生状态为在读/暂停的人数 |
| `priceMin` / `priceMax` | int \| null | 当前教师名下该学科在读/暂停学生单价的区间（分）；无数据为 `null` |

- 不提供任何学科写接口。

---

## 5. 学生

> 所有 `/api/students/{id}` 路径：学生不存在或不属于当前教师 → `40401`。

### 5.1 `POST /api/students` 学生列表

- Query：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `keyword` | string | 否 | 按姓名模糊搜索，去空白后 ≤20 字符（`POST /api/students/filter` 同规则） |
| `grade` | string | 否 | 年级精确匹配 |
| `status` | string | 否 | `studentStatus` code |
| `page` / `size` | int | 否 | 分页，默认 1 / 20 |

- 范围：仅当前教师名下（经 `course.teacher_id` 反查）的学生，每个学生只出现一次；排序 `id DESC`。
- 响应 `data`：`PageResult<StudentListItemVO>`。
- StudentListItemVO：`{ "id": long, "name": string, "gender": string, "genderLabel": string, "grade": string, "status": string, "statusLabel": string, "parentName": string, "parentPhone": string, "school": string, "address": string, "remark": string, "prices": [StudentPriceVO], "createdAt": datetime, "updatedAt": datetime }`
- StudentPriceVO：`{ "subjectId": long, "subjectName": string, "unitPrice": int(分) }`

### 5.2 `POST /api/students/create` 新增学生（含分学科收费标准）

- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `name` | string | 是 | 1–20 字符 |
| `gender` | string | 否 | `gender` code 或省略 |
| `grade` | string | 是 | 1–10 字符 |
| `address` | string | 否 | ≤60 字符 |
| `parentName` | string | 否 | ≤20 字符 |
| `parentPhone` | string | 否 | 非空时须 `^1\d{10}$` |
| `school` | string | 否 | ≤30 字符 |
| `remark` | string | 否 | ≤100 字符 |
| `prices` | array | 是 | 至少 1 条，见下 |

- `prices[]`：`{ "subjectId": long 必填, "unitPrice": int 必填, 1 ≤ unitPrice ≤ 9999900（分） }`
- 处理规则（单事务）：创建学生（`status = ACTIVE`）；每个学科写入一条 `student_price`；为每个学科创建课程 `{teacherId, studentId, subjectId, status=ACTIVE, round=1}`；学生初始状态必为在读；不写操作记录（建档非状态变更）。
- 响应 `data`：StudentDetailVO（§5.4）。
- 错误：`40001`（字段校验/`prices` 为空）、`40401`（`subjectId` 不存在）、`40902`（同一学生同一学科收费标准重复，含请求内重复 `subjectId`）、`42201`（学科已停用，不允许新建收费/课程）。

### 5.3 `POST /api/students/{id}/update` 编辑档案

- 请求体：同 §5.2 的档案字段（`name`、`grade` 必填；`prices` 不在此接口维护）。不含状态字段。
- 处理规则：可编辑任意状态的学生档案；不改变状态、单价、课程。
- 响应 `data`：StudentDetailVO。
- 错误：`40001`、`40401`。

### 5.3a `POST /api/students/import` 批量导入学生

- 请求体：`{ "rows": [ 同 §5.2 新增学生请求体, ... ] }`（最多 1000 行）
- 处理规则：逐行独立事务（沿用建档校验与建课规则），行间互不影响；返回行级结果。
- 响应 `data`：`{ "total": int, "success": int, "failed": int, "errors": [ { "row": int, "name": string, "message": string } ] }`（`row` 自 1 起计）。
- 错误：`40001`（`rows` 缺失/为空）、`40003`。

### 5.3b `POST /api/students/{id}/delete` 物理删除学生

- 处理规则：单事务物理删除该学生及其全部关联业务数据（课程、课次/课后记录、收费单/明细、退费单/明细、未挂账退款、操作记录、附件关联、草稿等）；仅限归属当前教师。
- 响应 `data`：`null`。
- 错误：`40401`。

### 5.4 `POST /api/students/{id}` 学生详情

- 响应 `data`（StudentDetailVO）：

```json
{
  "id": 1, "name": "张伟", "gender": "MALE", "genderLabel": "男", "grade": "高一",
  "status": "ACTIVE", "statusLabel": "在读",
  "parentName": "张先生", "parentPhone": "13800138000", "school": "市一中",
  "address": "阳光小区 3 栋", "remark": "",
  "prices": [ { "subjectId": 1, "subjectName": "语文", "unitPrice": 20000 } ],
  "courses": [ { "id": 10, "subjectId": 1, "subjectName": "语文", "status": "ACTIVE", "statusLabel": "在读", "round": 1, "createdAt": "2027-01-01 10:00:00" } ],
  "summary": {
    "taughtCount": 6, "completedCount": 5, "partialCount": 1,
    "pendingCount": 2, "pausedPendingCount": 0, "deferredPendingCount": 1,
    "liveLessonCount": 9
  },
  "createdAt": "2027-01-01 10:00:00", "updatedAt": "2027-01-01 10:00:00"
}
```

- `summary` 口径（实时统计，不落表）：`taughtCount` = 活课次中 `COMPLETED + PARTIAL` 数量；`completedCount`/`partialCount` 分状态数量；`pendingCount` = `PENDING` 数量（含 `pausedPending`）；`pausedPendingCount` = `PENDING` 且 `pausedPending=true` 数量；`deferredPendingCount` = `DEFERRED_PENDING` 数量；`liveLessonCount` = 活记录总数。
- 学生的课次历史/收费单/退费单分别通过 §7.1（`studentId`）、§9.1（`studentId`）、§10.1（`studentId`）查询；操作记录通过 §5.10 查询。

### 5.5 `POST /api/students/{id}/prices/{subjectId}` 改单价

- 请求体：`{ "unitPrice": int 必填, 1 ≤ unitPrice ≤ 9999900（分） }`
- 处理规则：仅更新该学生该学科的 `student_price`；不修改任何已生成收费单上的单价快照；不影响已计费课次；`subjectId` 路径参数为学生已有收费标准的学科（且该学生必须有对应课程存在）；同事务写一条 `STUDENT_PRICE_UPDATE` 操作记录，`extra = {"originalUnitPrice": 原单价, "newUnitPrice": 新单价}`（单位分），无备注与附件。
- 响应 `data`：StudentPriceVO。
- 错误：`40001`、`40401`（学生不存在/学科收费记录不存在）。

### 5.6 学生状态操作

| 端点 | 动作 | 合法前置状态 | 后置状态 | 联动 |
|---|---|---|---|---|
| `POST /api/students/{id}/close` | 结课 | `ACTIVE` | `CLOSED` | 该生 `ACTIVE` 课程 → `CLOSED`；不触碰任何课次、不生成退费单、不生成收付 |
| `POST /api/students/{id}/pause` | 暂停 | `ACTIVE` | `PAUSED` | 该生所有 `PENDING` 课次置 `pausedPending=true`（状态不变），逐条写 `LESSON_PAUSE_PENDING`；课程不变；不退款 |
| `POST /api/students/{id}/resume` | 恢复 | `PAUSED` | `ACTIVE` | 该生所有 `pausedPending=true` 的课次：清标记、`status` → `DEFERRED_PENDING`、`lessonDate` 置 `null`、保留 `billId`、`belongMonth` 保持原月、逐条写 `LESSON_PAUSE_RESUME` |
| `POST /api/students/{id}/withdraw` | 退课 | `ACTIVE` 或 `PAUSED` | `WITHDRAWN` | 执行 D9 整退结算（见 `backend-design.md` §5.3）；返回 `settlement` |
| `POST /api/students/{id}/reopen` | 复课 | `WITHDRAWN` | `ACTIVE` | 按请求 `prices` 更新该生各学科单价，并为每个学科新建课程 `round = 该生该学科 max(round)+1`、`status=ACTIVE`；旧收费单/退费单/课次不追溯不改写；不生成课次 |

- 请求体（close / pause / resume / withdraw 相同）：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `remark` | string | 否 | 备注，≤500 字符 |
| `attachmentIds` | long[] | 否 | 图片附件 ID（≤3 个，必须先经 §13 上传且属于当前教师） |

- `reopen` 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `prices` | array | 是 | 至少 1 条 `{ "subjectId": long 必填, "unitPrice": int 必填, 1 ≤ unitPrice ≤ 9999900 }`（按当天单价重新收费） |
| `remark` | string | 否 | ≤500 字符 |
| `attachmentIds` | long[] | 否 | ≤3 个 |

- 响应 `data`（StudentStateResultVO）：

```json
{
  "studentId": 1, "fromStatus": "ACTIVE", "fromStatusLabel": "在读",
  "toStatus": "WITHDRAWN", "toStatusLabel": "退课",
  "courseIds": [10], "affectedLessonCount": 7,
  "settlement": null
}
```

`settlement` 仅退课非空（WithdrawSettlementVO）：

```json
{
  "refunds": [ { "refundId": 3, "billId": 12, "billMonth": "2026-12", "totalAmount": 40000 } ],
  "cancelledBillIds": [ 15 ],
  "recalculatedBills": [
    { "billId": 16, "month": "2027-01", "oldTotalAmount": 80000, "newTotalAmount": 30000, "items": [BillItemVO] }
  ],
  "voidedLessonCount": 7,
  "offlineCollectLessons": [
    { "lessonId": 88, "lessonDate": "2027-01-03", "subjectId": 1, "subjectName": "语文", "unitPrice": 20000 }
  ],
  "refundPendingIds": [ 5, 6 ]
}
```

说明：`offlineCollectLessons` 为 `billId` 为空的已上课次（`COMPLETED`/`PARTIAL`），提示教师按当前单价线下向家长收取，不进系统账务；`items` 为重算后明细行。

- 操作记录：每次状态变更写一条 `STUDENT` 对象记录（动作见 §1.7.12，带请求备注与附件）；退课额外写每张受影响账单（`BILL_CANCEL`/`BILL_WITHDRAW_RECALC`）、每张新退费单（`REFUND_GENERATE`）、每条新未挂账退款（`REFUND_PENDING_GENERATE`）、每条被作废课次（`LESSON_WITHDRAW_CANCEL`）；暂停写每条 `LESSON_PAUSE_PENDING`；恢复写每条 `LESSON_PAUSE_RESUME`。附件只绑定主对象（学生）那条记录，其余记录 `remark` 描述变更与关联对象 ID。
- 错误：`40001`、`40401`、`42206`（当前学生状态不允许该动作；如已结课学生复课、在读学生恢复等）、`42210`（退课结算/复课缺少收费标准等数据异常）。

### 5.7 `POST /api/students/{id}/operation-logs` 学生维度操作记录

- Query：`objectType`（可选，`objectType` code 过滤）、`page` / `size`。
- 范围：该学生相关的全部操作记录（课次、收费单、退费单、未挂账退款、学生本身），按 `created_at DESC, id DESC` 倒序。
- 响应 `data`：`PageResult<OperationLogVO>`。

### 5.7a `POST /api/operation-logs` 全局操作记录

- Query（均为可空）：`studentId`、`objectType`、`action`、`sourceClient`、`actorId`、`fromDate` / `toDate`（`YYYY-MM-DD`，自然日闭区间）、`keyword`（备注 LIKE 匹配，通配符转义）、`page`（默认 1）、`size`（默认 20，1–100）。
- 范围：当前登录教师名下学生的全部操作记录，不接受客户端传入 `teacherId`；按 `created_at DESC, id DESC` 倒序分页。
- 响应 `data`：`PageResult<OperationLogVO>`；无匹配时返回空列表与总数 0。
- 错误：`40001`（非法枚举 code、日期区间倒置或分页参数非法）。

---

## 6. 时段模板

SlotVO：`{ "id": long, "name": string, "startTime": "HH:mm", "endTime": "HH:mm", "plannedMinutes": int, "sortOrder": int }`（`plannedMinutes = endTime - startTime`，由服务端计算）。

### 6.1 `POST /api/slots` 列表

- 范围：当前教师；排序 `sortOrder ASC, id ASC`。`data` 为 `SlotVO[]`（非分页）。

### 6.2 `POST /api/slots/create` 新增

- 请求体：`{ "name": string 必填 1–10 字符, "startTime": "HH:mm" 必填, "endTime": "HH:mm" 必填 }`
- 校验：`startTime < endTime`（否则 `40001`）；`plannedMinutes` 由服务端推导；新时段 `sortOrder = 当前最大值 + 1`。
- 响应 `data`：SlotVO。

### 6.3 `POST /api/slots/{id}` 编辑

- 请求体：同 6.2（全量覆盖 `name/startTime/endTime`）。
- 规则：只改模板；既有课次的 `slotName/slotStart/slotEnd/plannedMinutes` 快照不变；后续冲突校验按新起止时间计算。
- 响应 `data`：SlotVO。
- 错误：`40001`、`40401`。

### 6.4 `POST /api/slots/{id}/delete` 删除

- 规则：仅删除当前教师的时段模板；已生成课次保留快照（`slotId` 保留原值但不再被网格引用），不修改任何课次；不做启用/停用。
- 响应 `data`：`null`。
- 错误：`40401`。

### 6.5 `POST /api/slots/sort` 排序

- 请求体：`{ "slotIds": long[] 必填 }` —— 必须恰好是当前教师全部时段 ID 的一个排列（缺失/多余/重复/非本人 → `40001`）。
- 规则：按数组顺序写入 `sortOrder = 1..n`。
- 响应 `data`：排序后的 `SlotVO[]`。

---

## 7. 课次

> 所有 `/api/lessons/{id}` 路径：课次不存在或不属于当前教师 → `40401`。

### 7.1 `POST /api/lessons` 课次列表

- Query：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `month` | `YYYY-MM` | 否 | `lessonDate` 在该月（等价于 `belongMonth`；顺延待排 `lessonDate=null` 不命中） |
| `startDate` / `endDate` | date | 否 | `lessonDate` 闭区间，可单独使用；与 `month` 同传时取交集 |
| `studentId` | long | 否 | 学生 ID（非本教师学生 → 空列表） |
| `keyword` | string | 否 | 学生姓名模糊，去空白后 ≤20 字符（`POST /api/lessons/legacy-pending` 同规则） |
| `subjectId` | long | 否 | 学科筛选（经 `course`） |
| `status` | string | 否 | `lessonStatus` code；支持派生码 `PAUSED_PENDING`（= `PENDING` 且 `pausedPending=true`） |
| `includeDead` | boolean | 否 | 默认 `false`：仅活记录（`PENDING`、`COMPLETED`、`PARTIAL`、`DEFERRED_PENDING`）；`true` 返回含留痕/作废记录的全部状态（指定 `status` 时以 `status` 为准） |
| `page` / `size` | int | 否 | 默认 1 / 20 |

- 排序：`lessonDate` 有日期的在前并按 `lessonDate DESC, slotStart DESC, id DESC`；无日期的顺延待排在最后（按 `id DESC`）。
- 响应 `data`：`PageResult<LessonListItemVO>`。列表项不含 `note` 与 `operationLogs`（课后记录通过 `hasNote` 标识，详情查看）。
- 错误：`40001`/`40002`（日期/月份格式或 `status` 非法）。

### 7.2 `POST /api/lessons/{id}` 课次详情

- 响应 `data`：LessonDetailVO（含时段快照、实上/少上时长与折价、`note`、`operationLogs`）。

### 7.2.1 `POST /api/lessons/notes/batch` 批量取课后记录

- 请求体：`{ "lessonIds": long[] }`，非空、最多 100 个，元素不得为 null（违反 `40001`）。
- 处理：仅保留当前教师名下存在的课次；只返回**已有课后记录**的课次（无记录不占位），跨教师 / 不存在的 ID 静默忽略（不报错、不泄漏）。
- 排序：按 `lessonId ASC`。
- 响应 `data`：`LessonNoteVO[]`（§1.6 结构）。
- 错误：`40001`（`lessonIds` 为空 / 超 100 / 含 null）。
- 用途：工作台月度「实际上课」展开学生时一次取回多节课的记录，替代逐节调用课次详情；Web 端仍可按需调用本接口。

### 7.3 课次操作（完成 / 部分上课 / 请假）公共规则

- 可操作时间范围（服务端按东八区今天判定）：
  1. `lessonDate` 所在月 == 当前月 且 `lessonDate ≤ 今天` → 允许；
  2. `lessonDate` 所在月 == 上月（且 `lessonDate` 是上月）且课次为上月漏点入口放行 → 允许；
  3. 其他（未来日期、更早月份）→ `42202`。
- 必须 `status == PENDING` 且 `pausedPending == false`，否则：已非待上课 → `42201`；`pausedPending == true` → `42201`（暂停待排课次不可操作，请先恢复学生）。
- 三个接口均写课次操作记录（`remark`、`attachmentIds` 绑定该记录）；`lessonDate` 为上月时仅工作台「上月漏点」入口会调用，服务端不区分来源端，只按日期规则放行。
- `note` 字段（可选对象）：`{ "content"?: string ≤500, "homework"?: string ≤200, "feedback"?: string ≤300 }`；三项均省略或均为空串时不创建课后记录；否则创建（不得与已有记录冲突，正常待上课次无记录）。

### 7.3.1 `POST /api/lessons/{id}/complete` 完成

- 请求体：`{ "remark"?: string ≤500, "attachmentIds"?: long[] ≤3, "note"?: {content?, homework?, feedback?} }`
- 处理：`PENDING → COMPLETED`；`actualMinutes = plannedMinutes`；`shortMinutes = 0`；`deductionState` 保持 `null`；可选创建 `lesson_note`；操作记录 `LESSON_COMPLETE`。
- 响应 `data`：LessonActionVO（`deferredLessonId=null`）。
- 错误：`40401`、`42201`、`42202`、`40001`。

### 7.3.2 `POST /api/lessons/{id}/partial` 部分上课

- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `actualMinutes` | int | 是 | 1 ≤ `actualMinutes` < `plannedMinutes`（分钟） |
| `remark` | string | 否 | ≤500 |
| `attachmentIds` | long[] | 否 | ≤3 |
| `note` | object | 否 | 同上 |

- 处理（单事务）：`PENDING → PARTIAL`；`actualMinutes = 请求值`；`shortMinutes = plannedMinutes − actualMinutes`；计算折价：`deductionAmount = round(shortMinutes / plannedMinutes × P)`（四舍五入到分，`P` 为单价快照，取值规则见下）；`deductionState = PENDING`；可选创建 `lesson_note`；操作记录 `LESSON_PARTIAL`（`extra = {actualMinutes, shortMinutes, deductionAmount}`）。
- 折价单价 `P`：
  - 若 `lesson.billId != null`：取该收费单中该学科 `NORMAL` 明细行的 `unit_price` 快照（不存在则取该单该学科任一行）；若仍无 → `42210`。
  - 若 `lesson.billId == null`（未计费课次，如已收账单后新加的课次）：取该生该学科当前 `student_price.unit_price`（不存在 → `42210`）。
- 响应 `data`：LessonActionVO。
- 错误：`40001`（`actualMinutes` 越界）、`40401`、`42201`、`42202`、`42210`。

### 7.3.3 `POST /api/lessons/{id}/leave` 请假

- 请求体：`{ "remark"?: string ≤500, "attachmentIds"?: long[] ≤3 }`
- 处理（单事务，D2）：
  1. 原课次 `PENDING → LEAVE`（`actualMinutes` 保持 `null`，`shortMinutes=0`），写操作记录 `LESSON_LEAVE`（`remark`/附件绑定此条）；
  2. 新建一条 `DEFERRED_PENDING` 课次：同 `teacherId/studentId/courseId`、`lessonDate = null`、时段快照/`plannedMinutes` 复制原课次、`billId = 原.billId`、`originType = DEFER`、`originLessonId = 原.id`、`pausedPending = false`、`deductionState = null`、`belongMonth = 原.belongMonth`，写操作记录 `LESSON_DEFER_PENDING`（`remark = "由课次 {原.id} 请假生成"`）。
- 响应 `data`：LessonActionVO（`lesson` 为原课次详情，`deferredLessonId` 为新记录 ID）。
- 错误：`40001`、`40401`、`42201`、`42202`。

### 7.4 `POST /api/lessons/{id}/correct` 后台纠错

- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `targetStatus` | string | 是 | `LEAVE` / `COMPLETED` / `PARTIAL` |
| `actualMinutes` | int | 条件必填 | `targetStatus=PARTIAL` 时必填，1 ≤ 值 < `plannedMinutes` |
| `remark` | string | 否 | ≤500 |
| `attachmentIds` | long[] | 否 | ≤3 |
| `note` | object | 否 | `{content?, homework?, feedback?}`；原课次已有记录时更新（非空字段覆盖），无记录时非全空则创建 |

- 合法流转（仅以下 6 条，其余一律 `42207`；无任何日期范围限制）：

| 当前状态 | targetStatus | 结果 |
|---|---|---|
| `COMPLETED` | `LEAVE` | 原课次 → `LEAVE`；新建 `DEFERRED_PENDING`（同请假规则，继承 `billId`、`originType=DEFER`、`originLessonId=原.id`、`belongMonth=原.belongMonth`）；操作记录 `LESSON_CORRECT_TO_LEAVE` + `LESSON_DEFER_PENDING` |
| `PARTIAL` | `LEAVE` | 先判断折价：`deductionState` 必须为 `null` 或 `PENDING`，否则 `42208`（已入账/已转未挂账不可改判）；若为 `PENDING` 则清空折价（`deductionState=null, deductionAmount=0, shortMinutes=0, actualMinutes=null`）；再按上行处理（`LESSON_CORRECT_TO_LEAVE` + `LESSON_DEFER_PENDING`） |
| `LEAVE` | `COMPLETED` | 查找该系统生成的顺延待排子记录（`originType=DEFER` 且 `originLessonId=原.id`）：若不存在或状态 ≠ `DEFERRED_PENDING`（已补/已撤销）→ `42209`；子记录 `DEFERRED_PENDING → CANCELLED`（`remark="纠错撤销顺延待排"`，记录 `LESSON_CORRECT_CANCEL_DEFER`）；原课次 `LEAVE → COMPLETED`，`actualMinutes=plannedMinutes`，`shortMinutes=0`，记录 `LESSON_CORRECT_TO_COMPLETED` |
| `LEAVE` | `PARTIAL` | 同上校验并撤销顺延待排；原课次 `LEAVE → PARTIAL`，`actualMinutes=请求值`，`shortMinutes`、`deductionAmount`、`deductionState=PENDING` 按 §7.3.2 折价公式与单价规则计算；记录 `LESSON_CORRECT_TO_PARTIAL` |
| `COMPLETED` | `COMPLETED`/`PARTIAL`、`PARTIAL` → `COMPLETED`/`PARTIAL`、`PENDING`/`DEFERRED_*`/`RESCHEDULED`/`CANCELLED` 任意 target | `42207` |
| `LEAVE` | `LEAVE` 或其他 | `42207` |

- 响应 `data`：LessonActionVO（改判请假时 `deferredLessonId` 非空；改判回已完成/部分上课时 `cancelledDeferredLessonId` 非空）。
- 错误：`40001`、`40401`、`42207`、`42208`、`42209`、`42210`。

### 7.5 课后记录

#### 7.5.1 `POST /api/lessons/{id}/note` 补录

- 请求体：`{ "content"?: string ≤500, "homework"?: string ≤200, "feedback"?: string ≤300 }`（至少一项非空，否则 `40001`）
- 规则：课次 `status` 必须为 `COMPLETED` 或 `PARTIAL`（否则 `42201`）；已有记录 → `40903`。
- 响应 `data`：LessonNoteVO。
- 错误：`40001`、`40401`、`40903`、`42201`。

#### 7.5.2 `POST /api/lessons/{id}/note/update` 修改/补录已有记录

- 请求体同 7.5.1（全量覆盖三项，未传按空串）。
- 规则：记录不存在 → `40401`；课次状态须为 `COMPLETED`/`PARTIAL`（否则 `42201`）。
- 响应 `data`：LessonNoteVO。

---

## 8. 排课

### 8.1 `POST /api/schedule` 排课网格数据

- Query：`subjectId`（long，必填）、`month`（`YYYY-MM`，必填）。
- 响应 `data`（ScheduleGridVO）：

```json
{
  "month": "2027-02",
  "today": "2027-01-20",
  "editable": true,
  "editableFromDate": "2027-02-01",
  "editableToDate": "2027-02-28",
  "subject": { "id": 1, "name": "语文" },
  "slots": [SlotVO],
  "days": [
    {
      "date": "2027-02-01", "day": 1, "weekday": 1, "weekdayLabel": "周一", "editable": true,
      "cells": [ { "slotId": 1, "lesson": GridLessonVO | null } ]
    }
  ],
  "students": [ { "id": 3, "name": "张伟", "grade": "高一", "unitPrice": 20000 } ],
  "deferred": [ DeferredCardVO ],
  "deferredTotal": 5
}
```

| 字段 | 说明 |
|---|---|
| `editable` | 整月是否可编辑：`month` 为当月或下月 → `true`；更早或更晚 → `false`（只读） |
| `editableFromDate` / `editableToDate` | 可编辑日期闭区间：当月 = `[今天, 月末]`；下月 = `[下月 1 日, 下月末]`；不可编辑月均为 `null` |
| `days` | 整月每天；`weekday` 1–7（周一=1…周日=7）；`editable = editable && date ∈ [editableFromDate, editableToDate]` |
| `days[].cells` | 与该日 `slots` 一一对应的格子（按 `slots` 顺序），`cells[i].slotId == slots[i].id` |
| `cells[].lesson` | 该日该 `slotId` 上的**有日期活课次**（`PENDING`/`COMPLETED`/`PARTIAL`，**不分学科**，跨学科占用同一格也返回）；无则 `null` |

- GridLessonVO：`{ "id": long, "studentId": long, "studentName": string, "subjectId": long, "subjectName": string, "status": string, "statusLabel": string, "pausedPending": boolean, "originType": string, "isMakeup": boolean, "billId": long|null, "slotStart": "HH:mm", "slotEnd": "HH:mm" }`
- `students`（学生池）：当前教师名下，`student.status = ACTIVE` 且存在该学科 `course.status = ACTIVE` 的学生；`unitPrice` 为该生该学科当前单价（分）；排序 `id ASC`。
- `deferred`（顺延待补区）：当前教师**全部** `DEFERRED_PENDING` 课次（不分学科，按 `id ASC`）。DeferredCardVO：`{ "originLessonId": long, "studentId": long, "studentName": string, "subjectId": long, "subjectName": string, "sourceMonth": "YYYY-MM", "plannedMinutes": int, "slotName": string, "createdAt": datetime }`（`sourceMonth` = 该待排记录的 `belongMonth`，即原月份）。`deferredTotal = deferred.length`。
- 错误：`40001`/`40002`、`40401`（学科不存在）、`42201`（学科已停用，不可作为排课学科）。

### 8.2 `POST /api/schedule/save` 批量保存排课

- 请求体：

```json
{
  "subjectId": 1,
  "month": "2027-02",
  "changes": [
    { "clientId": "c1", "type": "ADD", "studentId": 3, "date": "2027-02-06", "slotId": 2 },
    { "clientId": "c2", "type": "MOVE", "lessonId": 101, "toDate": "2027-02-07", "toSlotId": 2 },
    { "clientId": "c3", "type": "REMOVE", "lessonId": 102 },
    { "clientId": "c4", "type": "DEFER_MAKEUP", "originLessonId": 88, "date": "2027-02-08", "slotId": 4 }
  ]
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `subjectId` | long | 是 | 当前排课学科（必须存在且启用） |
| `month` | `YYYY-MM` | 是 | 排课月份（必须为当月或下月，否则整单 `42203`） |
| `changes` | array | 是 | 可为空数组；按数组顺序逐条处理（前序已接受的变更立即参与后续冲突校验） |

`changes[]` 公共字段：`clientId`（string，必填，1–64，请求内唯一，响应回填）、`type`（必填，`scheduleChangeType`）。按 `type` 的字段：

| type | 必填字段 | 可选字段 | 语义 |
|---|---|---|---|
| `ADD` | `studentId`, `date`, `slotId` | — | 在目标格新增该学生课次（学科 = 请求 `subjectId`） |
| `MOVE` | `lessonId`, `toDate`, `toSlotId` | — | 本月内调课：原课次置 `RESCHEDULED` 留痕（`remark="调至 {toDate} {slotName} {start}-{end}"`），同格新建 `PENDING`（`originType=RESCHEDULE`，继承 `billId`） |
| `REMOVE` | `lessonId` | — | 取消排课：仅 `billId=null` 的待上课次可取消 → `CANCELLED`；已计费 → 冲突 `BILLED_CANNOT_REMOVE` |
| `UPDATE` | `lessonId` | `studentId`, `date`, `slotId` | 修改已存在课次（至少一项与现值不同，否则 `INVALID_CHANGE`）：仅改 `date`/`slotId` → 按 `MOVE` 语义；改 `studentId` 仅允许 `billId=null`（否则 `BILLED_CANNOT_CHANGE_STUDENT`），实现为原课次 `CANCELLED` + 新学生按目标格新建 `PENDING`（可同时改日期/时段） |
| `DEFER_MAKEUP` | `originLessonId`, `date`, `slotId` | — | 顺延补课：`originLessonId` 为 `DEFERRED_PENDING` 课次 ID；通过校验后原记录 `DEFERRED_PENDING → DEFERRED_SCHEDULED` 留痕，按落点新建 `PENDING`（`originType=MAKEUP`、`originLessonId=原待排.id`、继承原 `billId`、学科 = 请求 `subjectId` 的当前在读课程）；冲突/不合法时原记录保持 `DEFERRED_PENDING` |

- 请求级校验（失败整单拒绝、不落库，抛业务错误）：
  - `40001`/`40002`：字段缺失/非法、`clientId` 重复、`date`/`toDate` 不落在请求 `month` 内、`changes` 为 null；
  - `40003`：缺 `X-Source-Client`；
  - `40401`：学科不存在；
  - `42201`：学科已停用；
  - `42203`：`month` 不是当月/下月，或任一变更的目标日期落在当月已过日期（`date < today`）。
- 可编辑范围（D6 步骤 1）：`month ∈ {当月, 下月}`；当月仅 `date ≥ today` 可编辑；源课次（`MOVE`/`REMOVE`/`UPDATE` 的 `lessonId`）所在日期必须在可编辑范围内，否则该条冲突 `LESSON_DATE_READONLY`。
- 冲突校验（D6 步骤 2，单条变更级别，失败项进入 `conflicts`、其余继续）：
  - **同格占用**：同一教师、同一 `date + slotId` 已有有日期活课次（`PENDING`/`COMPLETED`/`PARTIAL`，**不分学科**）→ `CELL_OCCUPIED`，`occupant` 给出占用课次信息；`MOVE`/`UPDATE` 校验收自身原格需排除原课次。
  - **同学生同日时间重叠**：同一学生同一天，目标时段与已有课次时段**按当前时段模板起止时间**计算区间相交（`[start, end)` 半开区间，重叠条件 `a.start < b.end && b.start < a.end`；已有课次按其 `slotId` 当前模板时间，模板已删除则回退其快照 `slotStart/slotEnd`；跨学科同样校验）→ `TIME_OVERLAP`；与本请求前序已接受变更同样校验。
  - 其他：`STUDENT_NOT_AVAILABLE`、`SUBJECT_MISMATCH`（课次/顺延记录所属学科 ≠ 请求 `subjectId`）、`LESSON_NOT_FOUND`、`LESSON_NOT_MOVABLE`（非 `PENDING` 或 `pausedPending=true`）、`LESSON_DATE_READONLY`、`SLOT_NOT_FOUND`、`CROSS_MONTH_NOT_ALLOWED`（`MOVE` 目标月份 ≠ 原课次 `belongMonth`）、`BILLED_CANNOT_REMOVE`、`BILLED_CANNOT_CHANGE_STUDENT`、`DEFERRED_NOT_PENDING`（`DEFER_MAKEUP` 的原记录状态 ≠ `DEFERRED_PENDING` 或学生非在读/无该学科在读课程 → `STUDENT_NOT_AVAILABLE`）、`INVALID_CHANGE`、`DUPLICATE_CHANGE`（同一请求内重复引用同一 `lessonId` 或同一 `originLessonId`）。
- 事务与顺序（D6 完整步骤见 `backend-design.md` §5.5）：单事务内按序落库无冲突变更（全部经 `LessonStateService` 写操作记录）→ 调用 `BillingService.generateForMonth(teacherId, month)` → 汇总顺延待补情况 → 返回。业务异常（请求级）整体回滚；单条冲突不回滚已接受变更。
- 响应 `data`（ScheduleSaveResultVO）：

```json
{
  "saved": [
    { "clientId": "c1", "type": "ADD", "lessonId": 201, "newLessonId": null, "originLessonId": null },
    { "clientId": "c2", "type": "MOVE", "lessonId": 101, "newLessonId": 202, "originLessonId": null },
    { "clientId": "c4", "type": "DEFER_MAKEUP", "lessonId": 203, "newLessonId": null, "originLessonId": 88 }
  ],
  "conflicts": [
    {
      "clientId": "c3", "type": "REMOVE", "lessonId": 102, "originLessonId": null,
      "date": null, "slotId": null, "studentId": null,
      "reason": "BILLED_CANNOT_REMOVE", "reasonLabel": "已计费课次不可取消，请改调课或顺延",
      "occupant": null
    },
    {
      "clientId": "c5", "type": "ADD", "lessonId": null, "originLessonId": null,
      "date": "2027-02-06", "slotId": 2, "studentId": 4,
      "reason": "CELL_OCCUPIED", "reasonLabel": "该格已有排课",
      "occupant": { "studentId": 3, "studentName": "张伟", "lessonId": 201, "lessonDate": "2027-02-06", "slotId": 2, "slotName": "下午", "slotStart": "14:00", "slotEnd": "15:30" }
    }
  ],
  "bills": [
    { "billId": 30, "studentId": 3, "studentName": "张伟", "month": "2027-02", "action": "CREATED", "actionLabel": "新建收费单", "totalAmount": 80000, "status": "UNPAID" },
    { "billId": 22, "studentId": 4, "studentName": "李娜", "month": "2027-02", "action": "SKIPPED_PAID", "actionLabel": "已收跳过", "totalAmount": 60000, "status": "PAID" }
  ],
  "deferredSummary": {
    "totalCount": 2, "placedCount": 1, "leftCount": 1,
    "items": [
      { "originLessonId": 88, "studentId": 3, "studentName": "张伟", "subjectId": 1, "subjectName": "语文", "sourceMonth": "2026-12",
        "outcome": "PLACED", "reason": null, "reasonLabel": null, "newLessonId": 203, "date": "2027-02-08", "slotId": 4 },
      { "originLessonId": 89, "studentId": 4, "studentName": "李娜", "subjectId": 1, "subjectName": "语文", "sourceMonth": "2026-12",
        "outcome": "NOT_PLACED", "reason": null, "reasonLabel": null, "newLessonId": null, "date": null, "slotId": null }
    ]
  }
}
```

- `saved[]`：`lessonId` 含义——`ADD`=新课次 ID；`MOVE`=原课次 ID（`newLessonId`=新建课次 ID）；`REMOVE`=被取消课次 ID；`UPDATE`=原课次 ID（换学生时 `newLessonId`=新建课次 ID）；`DEFER_MAKEUP`=新建的顺延补课课次 ID（`originLessonId`=原待排 ID）。
- `conflicts[]`：`occupant` 仅在 `CELL_OCCUPIED`/`TIME_OVERLAP` 时非空（`TIME_OVERLAP` 时为重叠的已有课次信息）；其余字段按变更类型尽量回填（`date`/`slotId`/`studentId`/`lessonId`/`originLessonId`），用于前端高亮。
- `bills[]`：本次 `generateForMonth` 受影响学生的收费单结果（含 `SKIPPED_PAID`：该生该月账单已收，新加课次保持未计费，等待并入下一张收费单「往月补计」）。
- `deferredSummary`：`totalCount` = 保存前的顺延待排总数；`placedCount` = 本次成功补课数（`outcome=PLACED`）；`leftCount` = 保存后仍为 `DEFERRED_PENDING` 的数量（= `totalCount − placedCount`，含冲突与未排入）；`items` 覆盖保存前全部顺延待排记录。保存弹窗文案：「本次补 {placedCount} 节，还剩 {leftCount} 节未补」。
- 错误：`40001`、`40002`、`40003`、`40401`、`42201`、`42203`。

---
## 9. 收费单

> 所有 `/api/bills/{id}` 路径：收费单不存在或不属于当前教师 → `40401`。

### 9.1 `POST /api/bills` 收费单列表

- Query：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `month` | `YYYY-MM` | 否 | 收费月份 |
| `studentId` | long | 否 | 学生 ID |
| `status` | string | 否 | `billStatus` code（`UNPAID`/`PAID`/`CANCELLED`） |
| `keyword` | string | 否 | 学生姓名模糊 |
| `page` / `size` | int | 否 | 默认 1 / 20 |

- 范围：当前教师；排序 `month DESC, id DESC`。
- 响应 `data`：`PageResult<BillListItemVO>`（列表项内已含 `items`、`deductions`，便于展开行直接展示）。
- 错误：`40001`/`40002`、`40002`（`month`/`status` 格式非法）。

### 9.2 `POST /api/bills/{id}` 收费单详情

- 响应 `data`：BillDetailVO（含 `items`、`deductions`、`operationLogs`）。

### 9.3 `POST /api/bills/{id}/mark-paid` 标记已收

- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `paidDate` | date | 是 | 收款日期，`YYYY-MM-DD`，不得晚于今天（东八区） |
| `remark` | string | 否 | ≤500，写入收费单 `remark` 与操作记录 |
| `attachmentIds` | long[] | 否 | ≤3 |

- 规则：仅 `status == UNPAID` 可标记（否则 `42205`）；`status → PAID`；`paid_date = paidDate`；`remark = 请求 remark`（未传则为空串）；写操作记录 `BILL_MARK_PAID`（`fromStatus=UNPAID`、`toStatus=PAID`、`extra={"paidDate":"YYYY-MM-DD"}`，附件绑定该记录）。
- 响应 `data`：BillDetailVO。
- 错误：`40001`、`40401`、`42205`。

### 9.4 `POST /api/bills/{id}/revoke-paid` 撤销收款

- 请求体：`{ "remark"?: string ≤500, "attachmentIds"?: long[] ≤3 }`
- 规则：仅 `status == PAID` 可撤销（否则 `42205`）；`status → UNPAID`；`paid_date = null`；`remark = 请求 remark`（未传则为空串）；写操作记录 `BILL_REVOKE_PAID`（`fromStatus=PAID`、`toStatus=UNPAID`、`extra={"originalPaidDate":"原收款日期"}`，附件绑定该记录）。收费单明细、金额、课次归属不变。
- 响应 `data`：BillDetailVO。
- 错误：`40001`、`40401`、`42205`。

---

## 10. 退费单

> 所有 `/api/refunds/{id}` 路径：退费单不存在或不属于当前教师 → `40401`。

### 10.1 `POST /api/refunds` 退费单列表

- Query：`status`（`refundStatus` code，可选）、`studentId`（可选）、`page` / `size`（默认 1 / 20）。
- 范围：当前教师；排序 `id DESC`。
- 响应 `data`：`PageResult<RefundListItemVO>`。

### 10.2 `POST /api/refunds/{id}` 退费单详情

- 响应 `data`：RefundDetailVO（含 `items`、`operationLogs`）。原收费单金额不在本接口修改。

### 10.3 `POST /api/refunds/{id}/mark-refunded` 标记已退

- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `refundDate` | date | 是 | 实际到账日期，`YYYY-MM-DD`，不得晚于今天 |
| `remark` | string | 否 | ≤500；非空时追加到退费单 `remark`（以「；」连接） |
| `attachmentIds` | long[] | 否 | ≤3 |

- 规则：仅 `status == PENDING_REFUND` 可标记（否则 `42205`）；`status → REFUNDED`；`refund_date = refundDate`；写操作记录 `REFUND_MARK_REFUNDED`（`fromStatus=PENDING_REFUND`、`toStatus=REFUNDED`、`extra={"refundDate":"YYYY-MM-DD"}`，附件绑定该记录）。原收费单金额不改。
- 响应 `data`：RefundDetailVO。
- 错误：`40001`、`40401`、`42205`。

---

## 11. 未挂账退款

> 所有 `/api/refund-pendings/{id}` 路径：记录不存在或不属于当前教师 → `40401`。

### 11.1 `POST /api/refund-pendings` 未挂账退款列表（待办）

- Query：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `status` | string | 否 | `refundPendingStatus` code：`PENDING` 仅待处理 / `PROCESSED` 仅已处理；不传返回全部 |
| `studentId` | long | 否 | 学生 ID |
| `page` / `size` | int | 否 | 默认 1 / 20 |

- 范围：当前教师；待处理记录跨月仍返回（无月份过滤）；排序 `id DESC`。
- 响应 `data`：`PageResult<RefundPendingVO>`。

### 11.2 `POST /api/refund-pendings/{id}/transfer` 标记已转账

- 请求体：`{ "remark"?: string ≤500, "attachmentIds"?: long[] ≤3 }`
- 规则：仅 `status == PENDING` 可处理（否则 `42205`）；`status → PROCESSED`；`processed_at = 服务端当前时间（东八区）`；`remark = 请求 remark`；写操作记录 `REFUND_PENDING_PROCESS`（`fromStatus=PENDING`、`toStatus=PROCESSED`、`extra={"processedAt":"YYYY-MM-DD HH:mm:ss"}`，附件绑定该记录）。处理后从待办消失（`status=PENDING` 列表不再返回）。
- 响应 `data`：RefundPendingVO。
- 错误：`40001`、`40401`、`42205`。

---

## 12. 文件上传

### 12.1 `POST /api/files/upload` 上传图片

- 请求头：`Authorization`、`X-Source-Client` 必填；`Content-Type: multipart/form-data`。
- 表单字段：`file`（文件，必填，单文件）。
- 校验：非空；大小 ≤ 5 MB（超出 → `40005`）；扩展名 ∈ {`jpg`, `jpeg`, `png`, `webp`, `gif`} 且 Content-Type 以 `image/` 开头（否则 `40005`）；并按文件头魔数校验真实类型（jpg/jpeg 为 `FF D8 FF`、png 为 `89 50 4E 47`、gif 为 `GIF87a` 或 `GIF89a`、webp 为 `RIFF....WEBP`），不符或文件过短 → `40005`；文件名仅用于展示，不参与存储路径。
- 处理：落盘到 `${app.upload.dir}/{yyyy}/{MM}/{uuid}.{ext}`；插入 `attachment`（`teacher_id=当前教师`、`log_id=null`、`url=/uploads/{yyyy}/{MM}/{uuid}.{ext}`）。附件在后续写操作记录时通过请求体的 `attachmentIds` 绑定到 `operation_log.id`（仅本人、未绑定、≤3 个有效，否则 `40001`、`40401`）。
- 响应 `data`（UploadResultVO）：`{ "id": long, "url": "/uploads/2026/12/5e1c...png", "originalName": "chat.png", "sizeBytes": 20480 }`
- 错误：`40001`（缺少 `file` 或 `attachmentIds` 超限/非法）、`40003`、`40005`、`40101`。

---

## 13. 统计看板

### 13.1 `POST /api/dashboard/stats?month=YYYY-MM` 看板四项指标

- Query：`month`（string，必填，`YYYY-MM`）。
- 响应 `data`（DashboardStatsVO）：

```json
{ "month": "2027-01", "scheduledLessonCount": 36, "completedLessonCount": 12, "actualIncome": 1860000, "activeStudentCount": 7 }
```

| 字段 | 类型 | 口径（均限当前教师） |
|---|---|---|
| `month` | `YYYY-MM` | 回显入参 |
| `scheduledLessonCount` | int | 本月排课节数：`belongMonth = month` 且 `status ∈ {PENDING, COMPLETED, PARTIAL, DEFERRED_PENDING}` 的课次数量（调课/请假原记录、顺延已补原记录、已作废不计；`DEFERRED_PENDING` 无日期，按其 `belongMonth`（来源月份）计入） |
| `completedLessonCount` | int | 本月已完成节数：`belongMonth = month` 且 `status ∈ {COMPLETED, PARTIAL}` 的课次数量（部分上课计 1 节） |
| `actualIncome` | int（分） | 本月实际收入：`status = PAID` 且 `paid_date ∈ [month-01, month-末日]` 的收费单 `total_amount` 之和；撤销后不计；不统计应收/欠费 |
| `activeStudentCount` | int | 在读学生数：当前教师名下 `student.status = ACTIVE` 的学生去重数（与 `month` 无关） |

- 空月份：四项指标均返回 `0`，`code = 0`。
- 错误：`40001`（缺少 `month`）、`40002`（`month` 格式非法）。

---

## 14. 工作台

> 工作台查询接口均带 `month`/`date` 入参且不改变数据；操作类动作复用课次操作接口（§7.3、§7.4、§11.2），来源端由请求头 `X-Source-Client: web-workbench` 写入操作记录。三个查询接口拆分如下（`overview` 合并顶部指标 + 今日课表 + 待办；本月排课与上月漏点各自独立，避免一次返回整月大列表）。

**WorkbenchLessonVO**

| 字段 | 类型 | 说明 |
|---|---|---|
| `lessonId` | long | 课次 ID |
| `studentId` / `studentName` | long / string | 学生 |
| `subjectId` / `subjectName` | long / string | 学科 |
| `lessonDate` | date | 上课日期 |
| `slotName` / `slotStart` / `slotEnd` | string / time / time | 时段快照 |
| `plannedMinutes` / `actualMinutes` / `shortMinutes` | int / int\|null / int | 计划、实上、少上时长（分钟） |
| `status` / `statusLabel` | string | 课次状态 code 与展示标签（`pausedPending=true` 时为「暂停待排」） |
| `pausedPending` | boolean | 暂停待排标记 |
| `isMakeup` | boolean | 是否顺延课次（`originType=MAKEUP`） |
| `billId` | long \| null | 计费归属 |
| `operable` | boolean | 服务端判定当前是否可点完成/部分上课/请假：`status=PENDING && !pausedPending` 且（所在月 = 服务端当月且日期 ≤ 服务端今天，或所在月 = 服务端上月）。前端据此控制按钮（未来日期 `operable=false` 只读） |
| `unitPrice` | int \| null | 折价单价快照 `P`（分），供部分上课折价实时预览：`billId != null` 取该收费单该学科明细行单价（优先 `NORMAL`），`billId == null` 取该生该学科当前 `student_price.unit_price`；取不到为 `null`（预览退回「由服务端计算」）。与 §7.3.2 折价单价规则一致 |

### 14.1 `POST /api/workbench/overview` 工作台概览

- Query：`date`（`YYYY-MM-DD`，可选，默认服务端今天）、`month`（`YYYY-MM`，可选，默认 `date` 所在月）。
- 响应 `data`（WorkbenchOverviewVO）：

```json
{
  "date": "2027-01-05",
  "month": "2027-01",
  "stats": { "todayLessonCount": 3, "monthPendingCount": 2, "todoCount": 1, "missedCount": 2 },
  "todayLessons": [ WorkbenchLessonVO ],
  "todos": [ RefundPendingVO ]
}
```

| `stats` 字段 | 口径（当前教师） |
|---|---|
| `todayLessonCount` | 今日课程数 = `lessonDate = date` 的有日期活课次（`PENDING`/`COMPLETED`/`PARTIAL`，全部学科，含暂停待排课次）数量，= `todayLessons.length` |
| `monthPendingCount` | 本月待点完成数 = `lessonDate` 在 `month` 内且 `lessonDate ≤ date` 且 `status=PENDING` 且 `pausedPending=false` 的课次数量（服务端真实“可操作”判定仍以服务端今天为准，见 §7.3） |
| `todoCount` | 待办数 = `refund_pending.status = PENDING` 的数量（跨月不消失） |
| `missedCount` | 上月漏点数 = `month` 上一自然月内 `lessonDate` 落在该月、`status=PENDING`、`pausedPending=false` 的课次数量 |

- `todayLessons`：`lessonDate = date` 的有日期活课次（全部学科，含暂停待排），排序 `slotStart ASC, id ASC`。
- `todos`：全部 `PENDING` 未挂账退款，排序 `id DESC`（与 §11.1 `status=PENDING` 一致；不分页，工作台最多全量展示）。
- 错误：`40001`/`40002`。

### 14.2 `POST /api/workbench/month-lessons` 工作台本月排课

- Query：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `month` | `YYYY-MM` | 否 | 默认服务端当月 |
| `subjectId` | long | 否 | 不传 = 全部学科；传则仅该学科 |
| `includeDead` | boolean | 否 | 默认 `false`：仅有日期活记录（`PENDING`/`COMPLETED`/`PARTIAL`）；`true` 额外包含有日期的留痕记录（`RESCHEDULED`、`LEAVE`、`DEFERRED_SCHEDULED`、`CANCELLED`） |
| `page` | int | 否 | 从 1 起，默认 `1`；`<1` 返回 `40001` |
| `size` | int | 否 | 1–100，默认 `20`；越界返回 `40001` |

- 范围：`lessonDate` 在 `month` 内（`DEFERRED_PENDING` 无日期，不出现在本列表）；排序 `lessonDate ASC, slotStart ASC, id ASC`，排序后切片，`total` 为筛选后整月总条数。
- 响应 `data`：`{ "month": "2027-01", "subjectId": null, "total": 14, "lessons": [WorkbenchLessonVO], "page": 1, "size": 20, "weeklyCounts": [3, 4, 2, 3, 2] }`
- `weeklyCounts`：按 `(day-1)/7` 将整月课次分入 5 个周桶（1–7、8–14、15–21、22–28、29–31 日），基于切片前整月结果统计，不受翻页影响。
- 说明：本视图为查看 + 本月内日期 ≤ 今天的待上课课次可点操作（`operable=true` 的项复用 §7.3.1–§7.3.3 接口）；未来日期只读。

### 14.3 `POST /api/workbench/missed-lessons` 工作台上月漏点

- Query：`month`（`YYYY-MM`，可选；默认服务端当前月上一自然月）、`page`（从 1 起，默认 `1`）、`size`（1–100，默认 `20`）；分页参数非法返回 `40001`。
- 规则：`month` 必须早于服务端当前月，否则返回空列表（`total=0`）；返回 `month` 内 `lessonDate` 落在该月、`status=PENDING`、`pausedPending=false` 的课次，排序 `lessonDate ASC, slotStart ASC, id ASC`，排序后切片，`total` 为筛选后总条数。
- 响应 `data`：`{ "month": "2026-12", "total": 2, "lessons": [WorkbenchLessonVO], "page": 1, "size": 20 }`
- 说明：漏点课次通过 §7.3.1–§7.3.3 补点完成/部分上课/请假（服务端按日期规则放行上月 `PENDING`），补点后不再出现在本列表；这些课次不出现在今日课表与本月排课（除非查询其上月）。

---

## 15. 非公开的业务方法与内部任务（不暴露为 HTTP API）

以下能力只以 Service 方法存在，集成/单元测试直接注入调用，不提供对外接口：

| 方法 | 所在类 | 说明 |
|---|---|---|
| `generateForMonth(Long teacherId, YearMonth month)` | `com.css.billing.service.BillingService` | D7：排课保存编排内部调用；被 `@Scheduled` 任务/退课结算间接使用；不暴露为 API |
| `@Scheduled(cron = "0 0 1 1 * ?", zone = "Asia/Shanghai") runMonthly()` | `com.css.billing.service.SettlementJob` | D8：每月 1 日 01:00 扫描上月仍 `PENDING` 的折价，无当月账单可挂的逐条转 `refund_pending` |
| `settleDeductions(YearMonth deductionMonth)` | `com.css.billing.service.SettlementJob` | D8 的可指定月份入口（测试直接调用）；`runMonthly()` 等价于 `settleDeductions(当前月.上一月)` |

---

## 16. 前端对接要点（与契约一致性）

1. 请求拦截器统一注入 `Authorization: Bearer <token>`（登录/注册除外）与 `X-Source-Client`（管理后台 `web-admin`、工作台 `web-workbench`）；收到 HTTP 401 或 `code=40101` 清 token 并跳登录页。
2. `code != 0` 时用 `message` 弹出错误；`code=40001` 时可取 `data.fieldErrors` 定位字段。
3. 金额展示：接口均为整数「分」，前端负责 分 → 元 展示与 元 → 分 提交（`Math.round(元 × 100)`）；时长均为整数分钟，部分上课弹窗以小时输入时按 `Math.round(小时 × 60)` 提交。
4. 排课保存：`conflicts[].clientId` 对应提交的 `changes[].clientId`，用于高亮冲突格；`bills[].action = SKIPPED_PAID` 表示该生该月账单已收、新加课次保持未计费（提示「将并入下一张收费单往月补计」）；`deferredSummary` 用于保存前/后的顺延清单展示（「本次补 N 节，还剩 M 节未补」）。
5. 枚举下拉/标签全部来自 `POST /api/meta/enums`（`code` 提交、`label` 展示；`PAUSED_PENDING` 仅作列表筛选用）；`statusLabel` 字段已由后端给出展示标签，可直接渲染。
6. 图片：先 `POST /api/files/upload` 取 `id`，提交操作时在 `attachmentIds` 中带上；展示时直接使用 `attachments[].url`（相对路径，经前端代理/静态映射访问 `/uploads/**`）。

---

## 17. 教师助手 `/api/agent/**`（teacher-agent-assistant，前端对接口径）

> 完整字段以 OpenSpec `teacher-agent-assistant/design-detail.md` 第 6、10 章为准；前端类型见 `course-scheduling-web/src/types/agent.ts`，请求封装见 `src/api/agent.ts`。普通请求与既有接口一样带 `Authorization: Bearer <token>` 与 `X-Source-Client`（`web-admin` / `web-workbench`），统一响应体 `{ code, message, data }`；助手前端请求全部 `silentError`，错误由 store 按 `ApiError.code` 落卡/落提示，401 仍由请求层统一处理。

### 17.1 普通端点

| 方法与路径 | 参数 / 请求体 | 响应 `data` |
|---|---|---|
| `POST /api/agent/status` | query `area=admin\|workbench` | `AgentStatusVO{ enabled, modelConfigured, disabledReason, area, areaLabel, tools[], limits{ actionTtlSeconds, maxMessageChars, retentionDays } }` |
| `POST /api/agent/conversations` | query `area`, `page`, `size`（前端默认 1 / 20） | `PageResult<AgentConversationSummaryVO>`，当前教师当前区域 |
| `POST /api/agent/conversations/{id}` | query `messagePage`（默认 1）、`messageSize`（默认 30）、`actionPage`（默认 1）、`actionSize`（默认 20） | `AgentConversationDetailVO{ conversation, messages: PageResult<AgentMessageVO>, runs: AgentRunVO[], actions: PageResult<AgentActionVO> }` |
| `POST /api/agent/runs` | `AgentRunCreateRequest{ conversationId, area, message, context, clientRequestId }`，仅这 5 个字段 | `AgentRunCreatedVO{ runId, conversationId, status, duplicate }` |
| `POST /api/agent/runs/{runId}/cancel` | 无请求体 | `AgentRunVO`（请求取消后的运行快照） |
| `POST /api/agent/runs/{runId}` | — | `AgentRunDetailVO{ run, assistantMessage, actions[] }` |
| `POST /api/agent/actions/{actionId}` | — | `AgentActionVO` |
| `POST /api/agent/actions/{actionId}/confirm` | **只允许** `{ "expectedRevision": "<revision>" }`，不携带业务参数、金额或日期 | `AgentActionVO`（执行后的最终动作；失败也可能以业务码抛出，`data` 可能带最新动作） |
| `POST /api/agent/actions/{actionId}/cancel` | 无请求体 | `AgentActionVO` |

补充约定：

- `conversationId=null` 表示新建会话；`clientRequestId` 由前端 `crypto.randomUUID()` 生成（≤64 字符），只用于本次发送的幂等。**网络/超时等结果未知时，重试必须原样复用同一请求快照（含同一 `clientRequestId` 与当时的 `context`）**；明确失败后清掉待发，下一次发送生成新 ID；`42412` 冲突后丢弃待发、不自动重发。
- `context` 只允许 9 个白名单键：`routeName`、`month`、`date`、`subjectId`、`studentId`、`lessonId`、`billId`、`refundId`、`refundPendingId`；无可用上下文时传 `null`。前端在发送前从页面登记的快照中过滤用户已移除的键、区域不匹配的 `routeName` 与空值；不发送筛选关键词、token、手机号、消息正文等任何额外字段。`routeName` 取值为现有路由名：`admin-dashboard`、`admin-students`、`admin-schedule`、`admin-lessons`、`admin-slots`、`admin-bills`、`admin-refunds`、`admin-subjects`、`workbench-home`。
- 动作状态：`PROPOSED → SUCCEEDED | PARTIAL | FAILED | STALE | CANCELLED | EXPIRED | SUPERSEDED`（`GUIDED` 模式的动作终态为 `GUIDE_ONLY`）。`revision` 是确认时的并发版本凭证，只能由服务端更新；卡片每次展示/更新以服务端返回的 action 为准。`PROPOSED` 动作过期后前端立即禁用确认/取消（按 `expiresAt` 东八区时间）并提示“动作已过期，未写入”。
- 列表/详情读取为只读；`action.total`、`messages.total` 用于分页，“加载更早消息/更多动作”按既有页大小继续翻页，不重拉已加载区间。
- 详情接口的 `runs[]` 用于刷新后恢复当前运行的可见状态；最新 `RUNNING` 的 run 重新订阅 SSE，`WAITING_CONFIRMATION` 的动作仍可确认（以服务端返回的状态/有效期为准）。

### 17.2 事件流 `POST /api/agent/runs/{runId}/events`

- 请求：`Accept: text/event-stream`、`Cache-Control: no-cache`；与普通请求相同的 `Authorization` 与 `X-Source-Client`（不把 token 放 URL）。**不使用 EventSource**，用 `fetch` + `ReadableStream` 手动解析，以支持请求头与 `Last-Event-ID`。
- 重连：同一 run 携带 `Last-Event-ID: <已消费的最大 seq>`；没有已消费事件时不带该头。
- 帧格式：`id: <seq>`、`event: <type>`、`data: <JSON 信封>`，以空行结束。信封字段 `{ runId, seq, type, createdAt, payload }` 必须自洽（`id === seq`、`event === type`、`runId` 与订阅的 run 一致）；多行 `data:` 以换行拼接；以 `:` 开头的心跳/注释行（服务端心跳形如 `: hb`）忽略但用于重置客户端 45 秒看门狗。分块传输可能把一帧或一个多字节 UTF-8 字符拆开，客户端必须按字节缓冲。
- 事件类型与 payload：

| `type` | `payload` 关键字段 | 前端处理 |
|---|---|---|
| `run.started` | `conversationId, area, status, startedAt` | 标记运行中，重置工具进度 |
| `tool.started` | `toolCallId, toolName, toolGroup, toolType, step` | 记录进行中的工具 |
| `tool.completed` | `toolCallId, toolName, status(SUCCEEDED\|FAILED), durationMs, errorCode, objectIds` | 更新工具完成/失败 |
| `message.completed` | `messageId, role, content, meta, createdAt` | 按 `messageId` 幂等插入助手消息 |
| `action.proposed` | `actionId, kind, kindLabel, mode=EXECUTABLE, status=PROPOSED, revision, impactDigest, targetType, targetId, expiresAt, preview` | 以 `actionId` 重新 GET 动作详情为准，显示确认卡 |
| `guided.proposed` | `actionId, kind, kindLabel, mode=GUIDED, status=GUIDE_ONLY, targetType, targetId, preview` | 只显示引导卡，无确认入口 |
| `run.waiting_confirmation` | `status=WAITING_CONFIRMATION, finishedAt, actionId` | 停止 run 传输，GET run/action 并按需轮询 `PROPOSED` 动作 |
| `run.completed` | `status=COMPLETED, finishedAt, finalMessageId, actionId?, usage` | 停止传输，加载最终消息/动作并刷新会话 |
| `run.failed` | `status=FAILED, finishedAt, errorCode, message` | 标记 run 失败并给出固定文案（`42409/42410/42411` 等） |
| `run.cancelled` | `status=CANCELLED, finishedAt` | 标记 run 已取消 |

- 序号与重连：只按连续 `seq` 应用事件（首帧 seq=1，其后逐 1 递增）。发现缺口时不得跳号应用——先缓存缺口之后的事件，abort 当前流，并立即以 `Last-Event-ID=<已连续消费的最大 seq>` 重连，收到缺失段后按序补放缓存。每 45 秒未收到任何字节（含心跳）视为看门狗超时，同样以 `Last-Event-ID` 重连。
- 传输降级：HTTP 401/`40101` 按统一登录失效处理并停止本地流；HTTP 404 或非 `text/event-stream`、代理错误页、空响应等（**不是**业务 `40401`）不把 run 当失败：停止 SSE，改用 `POST /api/agent/runs/{runId}` 轮询（约 2s 起，逐步退避到最多 5s），直到 run 进入终态或 `WAITING_CONFIRMATION`；`42402` 等订阅错误同样只降级为轮询，不产生新的 run。网络中断/超时或坏帧/信封不合法属于协议异常：不应用半截数据，按重连策略回到 `GET run` 核对后恢复/降级，绝不重放或新建 run。
- 对 `PROPOSED` 动作的核对轮询用 `POST /api/agent/actions/{actionId}`（约 2s 起，退避到最多 4s）；动作进入任意终态即停止该动作轮询。run 状态与动作状态分别维护：动作成功不会把 `WAITING_CONFIRMATION` 的 run 擅自改成 `COMPLETED`。

### 17.3 确认、取消与错误处理（`ApiError.code` / 枚举名）

| 场景 | 前端行为 |
|---|---|
| 确认 | 仅在教师点击“确认执行”后发送 `POST confirm`，只带 `expectedRevision`；界面在请求期间进入 `submitting`，重复点击/取消互斥 |
| 确认响应未知（网络/超时/`-1`/未知 5xx/畸形响应） | 进入 `uncertain`，**不重试 POST**；`GET action` 核对。仅当核对结果仍为 `PROPOSED` 且 revision 未变时进入 `retryable`，由教师显式点击“重试同一动作”再次提交（仍用当前 actionId + 当前 revision）；若已终态则以服务端终态为准 |
| `42408 AGENT_EXECUTION_RETRYABLE` | 动作仍 `PROPOSED`：提示“本次未写入，可重试同一动作”，显示显式“重试同一动作”按钮（同 actionId/当前 revision）；若之后 GET 变终态，以终态为准；绝不自动重试或新建动作 |
| `42405 AGENT_ACTION_STALE` | 先 upsert `data` 中最新 action。`STALE` 是终态（未写入，按钮消失）；若 `data` 仍 `PROPOSED`（revision 不匹配）则 GET action 核对：revision 更新则替换卡片并要求重新核对，不自动重试 |
| `42406 AGENT_ACTION_EXPIRED` | upsert `EXPIRED` 卡（无按钮），提示“动作已过期，未写入”；不重试 |
| `42407 AGENT_ACTION_INVALID` | 先 upsert `data` 或 GET 最新 action，按实际终态展示；仍异常 `PROPOSED` 也不循环重试。引导卡无确认入口 |
| `42402`（创建/SSE 订阅） | 发送提示“当前有助手任务正在运行”；SSE 场景仅该流转 GET run 轮询，不把 run 判失败 |
| `42401` / `42404` | `42401` 置该区域不可用；`42404` 提示模型服务暂不可用且不自动重试 run；既有 `PROPOSED` 动作仍按自身有效期独立处理 |
| `42403 AGENT_QUOTA_EXCEEDED` | 发送提示“今日助手使用额度已用尽”，清待发且不自动重试 run；既有 `PROPOSED` 动作仍按自身有效期独立处理 |
| `42413` | 区域与会话不一致：清当前会话/订阅与待发，刷新当前区域会话列表并提示；不跨区展示旧会话、不复用其 action |
| `422xx` / `40902`（如 `42205`、`42207`） | 既有业务拒绝：确认/取消对应的动作展示 `FAILED` 与服务端 `errorMessage`，并附“未写入，请按最新页面状态重新发起预览”；不显示 STALE 文案；不自动重试；`42205` 页面并发变化优先刷新会话/动作与原列表 |
| `40401` | “记录不存在或已不可用”：清当前会话/动作引用并停止本地流，不重试。SSE HTTP 404 属于传输层，先 GET run 核对，仅 GET 返回业务 `40401` 才按本条处理 |
| 取消 | 只在显式点击“取消”后调用 `POST cancel`；响应未知时 GET action 核对，不误报已取消。关闭抽屉、切区、离开页面只停止本地订阅/timer，不调用服务端取消/确认 |

### 17.4 引导链接（`AgentGuideLinkVO` → 既有页面）

前端只接受白名单站内路由与固定 `intent`，校验 `targetArea`、`route`、`query` 键集合、正整数 ID、`YYYY-MM`、真实日历日期；未知 intent、外链、绝对地址、额外参数一律拒绝并提示“引导链接无效，请在原页面办理”。通过校验后只做路由跳转与定位，**从不代填业务表单、不调用原页面写接口**；原页面的提交仍由教师本人操作并走原校验/错误提示。

| 意图 `intent` | `route` | `query`（除固定 `intent` 外必带 / 可选） | 原页面动作 |
|---|---|---|---|
| `STUDENT_CREATE` | `/admin/students` | 无 | 打开新增学生弹窗 |
| `STUDENT_EDIT` | `/admin/students` | `studentId`（必） | 打开编辑学生弹窗 |
| `STUDENT_PRICE_UPDATE` | `/admin/students` | `studentId`（必） | 打开“修改单价”弹窗 |
| `STUDENT_PAUSE` / `STUDENT_RESUME` / `STUDENT_CLOSE` / `STUDENT_WITHDRAW` / `STUDENT_REOPEN` | `/admin/students` | `studentId`（必） | 打开对应状态操作弹窗（仅当该生当前状态允许该操作，否则提示失效） |
| `SCHEDULE_EDIT` | `/admin/schedule` | 可选 `subjectId`、`month` | 定位到对应学科/月份的排课页；不自动保存 |
| `SLOT_MANAGE` | `/admin/slots` | 无 | 仅定位到时段模板管理并消费 `intent=slots`；不自动打开新增/编辑弹窗 |
| `LESSON_CORRECT` | `/admin/lessons` | `lessonId`（必） | 仅当唯一合法的纠错目标可确定时打开原纠错弹窗；有多个可选目标时只打开课次详情；无可纠错目标时提示失效且不打开弹窗 |
| `LESSON_NOTE` | `/admin/lessons` | `lessonId`（必） | 仅对 `COMPLETED` / `PARTIAL` 课次打开课后记录补录/修改 |
| `BILLING` | `/admin/bills` | 可选 `billId`、`studentId`、`month` | 定位账单列表/详情 |
| `BILL_MARK_PAID` | `/admin/bills` | `billId`（必） | 仅对仍 `UNPAID` 的账单打开“标记已收”弹窗 |
| `BILL_REVOKE_PAID` | `/admin/bills` | `billId`（必） | 仅对 `PAID` 账单打开“撤销收款”弹窗 |
| `REFUND_LIST` | `/admin/refunds` | 可选 `refundId`、`refundPendingId`、`studentId` | 定位退费单 / 未挂账退款列表或详情；`refundPendingId` 通过既有分页（size≤100）逐页定位并校验状态，找不到不打开弹窗 |
| `REFUND_MARK_REFUNDED` | `/admin/refunds` | `refundId`（必） | 仅对 `PENDING_REFUND` 退费单打开“标记已退”弹窗 |
| `REFUND_PENDING_MARK_TRANSFERRED` | `/admin/refunds` | `refundPendingId`（必） | 仅对 `PENDING` 未挂账退款打开“已转账”弹窗 |
| `LESSON_DAILY` | `/workbench` | `lessonId`（必）、`date`（可选，`YYYY-MM-DD`） | 工作台定位到该课次行（今日/本月/上月漏点按列表查询）并滚动；不自动打开完成/部分上课/请假弹窗，由教师自行选择 |

跳转消费完引导参数后，原页面用 `router.replace` 去掉 `intent`/业务 ID 等引导 query（保留无关 query），避免刷新重复触发或误打开弹窗。

## 11. 增量契约：公共字典、原因快照与月度上课情况

> 变更目录：`openspec/changes/data-dictionary-and-attendance-grid`。以下是本轮已实现契约，与既有章节冲突处（尤其学生 `grade`、请假/暂停请求缺原因）以本节为准。旧库回填仅保留为开发迁移，不作为本轮验收依赖；测试库可清空重造数据。

### 11.1 `POST /api/meta/dicts` 公共数据字典

- 需登录；只读，无新增、修改、删除或停用端点。与 `POST /api/meta/enums` 并存：课次状态、学生状态、来源端、操作类型等代码枚举不进入字典。
- 响应 `data`：`Record<dictType, DictItemVO[]>`，本轮类型仅 `grade`、`attendance_reason`。项字段 `{ code, label, sortOrder, enabled }`；含停用项，按 `sortOrder` 升序。教师/全局共享，不按教师隔离。
- 种子：`PRIMARY_1..6`（一年级…六年级）、`JUNIOR_1..3`（初一…初三）、`SENIOR_1..3`（高一…高三）；`attendance_reason` 为 `ILLNESS` 生病、`FAMILY` 家里有事、`WEATHER` 天气、`OTHER` 其他。
- 启用项才可被新请求选用；停用/历史项仍返回 label，用于历史回显。

### 11.2 学生年级字段（BREAKING）

- 学生新增/编辑请求、列表筛选改用 `gradeCode`；列表/详情/排课学生池/导出使用 `gradeCode` 与 `gradeLabel`。`gradeCode` 必须为字典 `grade` 中启用项，缺失、非法或停用返回 `40001`（字段错误 `gradeCode`）。
- `gradeLabel` 由字典解析：停用后的历史学生 label 仍可显示。旧 `grade` 文本不再作为输入或比较依据。本轮不要求历史数据回填。

### 11.3 请假、改判请假与学生暂停原因

- `POST /api/lessons/{id}/leave`：在原 `remark`、`attachmentIds` 外新增必填 `reasonType`、`reasonDetail`；`reasonDetail` trim 后 1–500 字，`reasonType` 必须为启用的 `attendance_reason` code。`remark` 保持独立通用备注。缺失/空白/超长/非法/停用原因返回 `40001`，课次状态与待排不变。
- `POST /api/lessons/{id}/correct`：仅 `targetStatus=LEAVE` 必填同样的两字段，写入 `LESSON_CORRECT_TO_LEAVE`；改判为已完成/部分上课等其它目标不要求原因。
- `POST /api/students/{id}/pause`：新增与请假相同的必填原因字段，写入 `STUDENT_PAUSE` 主记录；该次暂停产生的每条 `LESSON_PAUSE_PENDING` 与 `LESSON_PAUSE_RESUME` 记录复制原因快照/附件来源，`reasonSourceLogId` 指向主记录。其它学生状态动作不要求原因。
- `OperationLogVO` 追加 `reasonType`、`reasonTypeLabel`、`reasonDetail`、`reasonSourceLogId`；`remark`、`attachments` 保持原义。字典停用后 `reasonTypeLabel` 仍解析历史 label，未知历史值可为空或回退 code。
- `LessonListItemVO`/`LessonDetailVO` 追加可空 `deferredFromDate`：进入顺延待排前保留原上课日期；暂停恢复清空 `lessonDate` 前复制，请假/顺延生成待排继承原日期，补课转换保留，无法追溯的历史记录保持 `null`（前端显示原日期未知）。既有 `lessonDate=null` 表示无日期待排的规则不变。

### 11.4 `POST /api/workbench/attendance` 月度上课情况（只读）

- 当前教师鉴权；Query：`month=YYYY-MM`（缺省为服务端当前自然月）、`studentId`（可选）。指定非本人学生返回 `40401`；两者组合同样按教师隔离。无该月数据仍返回合法空网格所需结构，不伪造 0 条课次。
- `data`：
  - `month`、`today`（服务端日期 YYYY-MM-DD）。
  - `slots[]`：`{ key, slotName, slotStart, slotEnd }`，来自该月有日期课次的时段快照，按 `slotName|slotStart|slotEnd` 去重并按开始/结束/名称排序，不读取当前模板覆盖。
  - `lessons[]`：`AttendanceLessonVO { lesson: LessonListItemVO, reason, relatedDeferredLessonId, originalDate, makeup, actorName, operatedAt, action, actionLabel }`。包含有日期的活课次与死记录（调课/作废），供前端活课次优先、旧留痕可见；无日期顺延不进入本数组。
  - `reason`：`{ state, type, typeLabel, detail, attachments[] }`；`state` 为 `STRUCTURED`（请假/改判请假最新有效记录，暂停课次取暂停快照）、`LEGACY`（历史用户手填备注，未分类）、`MISSING`（应填但无有效原因）、`NONE`（普通到课/待上不适用）。系统自动生成说明（如自动顺延备注）不当原因；结构化附件来自对应来源记录。
  - `summary`：`completedCount`、`partialCount`、`leaveCount`、`pausedPendingCount`、`waitingCount`、`attendedCount`、`notAttendedCount`、`actualMinutes`、`shortMinutes`、`makeupAttendedCount`。仅统计所选月有日期活课次：COMPLETED+PARTIAL 为已上，LEAVE+暂停待排为未上，普通 PENDING 单列待上；调课/作废与无日期顺延不计数。实上/少上按分钟合计，已上中 `originType=MAKEUP` 计入顺延已上。
  - `deferrals`：`{ items, currentPendingCount, currentScheduledCount, historyPendingCount, historyPendingMonths[] }`。`items` 是 `belong_month=所选月` 的 `DEFERRED_PENDING`/`DEFERRED_SCHEDULED` 顺延记录（复用 AttendanceLessonVO；`makeup` 给出对应补课 `lessonId/lessonDate/slotName/slotStart/slotEnd/status`），`originalDate` 沿 `deferredFromDate`/origin 链解析，可空；`current*` 为本月清单计数，`historyPendingCount` 为范围更早月份仍未补数量，`historyPendingMonths[] = { month, count }`（倒序）提供点击查看原月份入口。
- 所有聚合只读，无写接口。原因/附件/日志批量读取；网格与顺延清单按当前教师及可选学生过滤。
