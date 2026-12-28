# Design

## Context

`operation_log` 表与 `OperationLogger` 已构成唯一写入入口：`@Transactional(propagation = Propagation.MANDATORY)` 保证同事务落库、只追加、附件 ≤3、复合动作拆条且附件只绑主对象记录。查询侧已有 `OperationLogMapper.selectRows/countRows`（按 `teacher_id` 隔离，支持 `student_id`、`object_type`、`object_id` 过滤与倒序分页）和 `OperationLogService.assemble`（批量带出附件、组装 `OperationLogVO`），但对外只暴露 `GET /api/students/{id}/operation-logs` 与内嵌在详情里的 `operationLogs`。`V3__agent_assistant.sql` 已为表增加 `trace_id` 列与索引，查询行与 VO 尚未带出。改单价在 `StudentService.updatePrice` 中已处于 `@Transactional(rollbackFor = Exception.class)` 内，但当前不写操作记录。

## Goals / Non-Goals

**Goals:**
- 用最小后端改动复用既有操作记录查询链路，提供跨学生全局分页查询。
- 全局页字段与交互沿用现有时间线口径，不引入第二套状态/动作/摘要文案。
- 为改单价补一条可追溯记录，解释后续出账单价变化。

**Non-Goals:**
- 不改 `operation_log` 表结构，不新增 Flyway 迁移文件，不新增数据库表。
- 不改 33 个既有动作、同事务只追加、附件 ≤3 与复合动作拆条规则。
- 不给学生资料编辑、课后记录编辑、时段配置补动作；不做应用运行日志与前端异常上报。
- 不提供操作记录的编辑、删除或导出。

## Decisions

### 1. 扩展既有查询行与 Count，而非另写一套查询

在 `OperationLogMapper.selectRows` / `countRows` 上增加 `action`、`sourceClient`、`actorId`、`fromDate`、`toDate`、`keyword` 过滤位，并补 `LEFT JOIN student s ON s.id = l.student_id` 带出 `student_name`、`l.trace_id`。`OperationLogService` 新增 `pageGlobal(...)`，复用 `assemble(...)` 与 `OperationLogVO`；`OperationLogController` 新增 `GET /api/operation-logs`。

- 理由：教师隔离、倒序、分页与附件批量组装全部已有实现，扩展参数即可，避免两套 SQL 在排序、隔离或 VO 组装上漂移。
- 替代：新建全局 Query VO + 独立 XML/Mapper；重复过滤与组装逻辑，后续改字段要改两处。
- `keyword` 对 `remark` 做 `LIKE CONCAT('%', #{keyword}, '%')`，由后端转义 `%`/`_`；单人单机数据量有限，不引入全文索引。

### 2. VO 补 `studentName` 与 `trace_id`

`OperationLogRow` 与 `OperationLogVO` 增加 `studentName`、`traceId`。全局页一条记录必须能直接看出所属学生；`trace_id` 是 V3 已落库字段，带出后可支撑助手动作链路追溯，无需额外查询。

- 替代：前端用学生列表按 `studentId` 映射姓名；需要多发一次全量学生请求且筛选后易出现映射缺失。
- `student_name` 为 LEFT JOIN 结果，空值由前端兜底展示「—」。

### 3. 改单价复用唯一写入口，不扩请求体

`StudentService.updatePrice` 在单价更新成功后调用 `OperationLogger.write`：`objectType = STUDENT`、`objectId = studentId`、`action = STUDENT_PRICE_UPDATE`、`fromStatus/toStatus = null`、`remark = ""`、`attachmentIds = List.of()`、`sourceClient` 取 `SourceClientContext.current()`；`extra` 写 `{"originalUnitPrice": <旧分>, "newUnitPrice": <新分>}`。`StudentPriceUpdateRequest` 仍是 `{ unitPrice }`。

- 理由：写入口同事务，更新失败自动不留痕；不改既有 API 入参，无破坏性变更。
- 替代：给改单价请求体加 `remark` / `attachmentIds`；会扩大契约，且改单价场景无需上传图片。
- 前端 `formatOperationExtra` 增加 `originalUnitPrice` / `newUnitPrice` 分支，用 `formatYuan` 输出「单价：¥200.00 → ¥220.00」，全局页与学生详情时间线共用同一文案。

### 4. 全局页遵循既有列表与视觉约束

管理后台侧栏与 `routes.ts` 增加「操作记录」：`/admin/operation-logs`，放在「退费单」之后、「学科管理」之前。页面用 `.panel-fill` + `.table-scroll` + `el-table height="100%"` + 固定底部分页（带 `background`），尺寸全站 default；筛选栏含时间范围、学生（`StudentSelect`）、对象类型、动作、来源端、操作人、备注关键字，选项来自 `GET /api/meta/enums`，动作下拉按所选对象类型联动。

- 列表查询带请求序号防竞态，任一重发条件变化时递增序号丢弃在途响应；查询失败清空列表与总数并展示错误态；筛选/搜索变化重置 `page = 1`；删除类操作不存在，无需页码回退。
- 学生姓名与对象列使用 `el-link` 跳转既有 `StudentDetailDrawer` / `LessonDetailDrawer` / `BillDetailDialog` / `RefundDetailDialog`；图片缩略图与 `extra` 摘要复用 `OperationTimeline` 的视觉口径。
- `ui-theme-baseline` 约束：颜色、字号、圆角取 `--el-*` 或组件默认，无裸 hex、`:deep()`、`!important`、渐变与装饰性视觉。

## Risks / Trade-offs

- [全局筛选组合无专用复合索引] → 已有 `idx_oplog_teacher_time` 覆盖默认教师+时间倒序；单人单机数据量可控，若后续增长再按实际慢查询补索引。
- [旧版后端回滚后读到 `STUDENT_PRICE_UPDATE` 记录] → `OperationAction.labelOf` 对未知 code 返回原 code，不抛异常；旧版前端筛选字典不含该动作但列表可显示原 code，回滚安全。
- [新增 `extra` 键未同步前端格式化] → 全局页与对象时间线共用 `formatOperationExtra`，本次一并扩展价格键；未知键按既有策略忽略，不影响详情渲染。
- [备注关键字 LIKE 可能随记录增长变慢] → 限定在 `teacher_id` 隔离范围内，且提供时间范围筛选缩小扫描区间。

## Migration Plan

无数据库结构变更、无数据回填。后端先合入新端点与改单价留痕，前端合入全局页与摘要扩展；两者一起发布即可。回滚只需回退代码，已写入的 `STUDENT_PRICE_UPDATE` 记录保留且不影响旧版读取。
