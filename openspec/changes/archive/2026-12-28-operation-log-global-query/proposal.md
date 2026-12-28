# Proposal

## Why

系统已通过 `operation_log` 与 `OperationLogger` 完整落库 33 类业务操作记录，但查询入口只有「学生详情抽屉」和「课次/收费单/退费单详情内嵌时间线」，教师无法按时间、动作、对象类型跨学生追溯全库操作。同时 `PUT /api/students/{id}/prices/{subjectId}` 会改变后续出账单价却不写操作记录，事后无法解释账单金额变化。

## What Changes

- 新增全局操作记录分页查询端点 `GET /api/operation-logs`：按当前教师 `teacher_id` 强制隔离，支持时间范围、学生、对象类型、动作、来源端、操作人、备注关键字筛选，`created_at DESC, id DESC` 倒序分页（`size` ≤ 100）。
- 管理后台新增「操作记录」列表页，复用现有 `OperationLogVO` 与 `formatOperationExtra` 展示口径；每行可跳转对应学生/课次/收费单/退费单详情；展示学生姓名与操作人、来源端、备注、图片及状态变化。
- `OperationLogVO` 补 `studentName`（LEFT JOIN student）与 `trace_id`（已有列但查询未带出），供全局页识别归属与助手链路追溯；不改 `operation_log` 表结构。
- 新增 `OperationAction.STUDENT_PRICE_UPDATE`，在 `PUT /api/students/{id}/prices/{subjectId}` 成功时由 `OperationLogger.write` 同事务写入，`extra` 记录原单价与新单价；`GET /api/meta/enums` 的 `operationAction` 字典自动带出该动作。
- 明确不扩其他写操作留痕（建档按契约不记；学生资料编辑、课后记录编辑、时段配置、失败/冲突请求均不入操作日志），不改 33 个既有动作、同事务写入、只追加、附件 ≤3 与复合动作拆条口径。

## Capabilities

### New Capabilities

- `operation-log`: 操作记录的写入边界（动作清单、同事务只追加、复合动作拆条、改单价留痕）与全局分页查询能力（筛选、分页、教师隔离、VO 展示字段与详情跳转）。

### Modified Capabilities

无。

## Impact

- 后端：`common/log`（Mapper、Service、Controller、VO、Row）、`common/enums/OperationAction`、`student/service/StudentService` 改单价方法；新增 Flyway 迁移仅用于既有枚举字典兼容性检查（表结构无变更，无需迁移）。
- 前端：`course-scheduling-web/src/api` 新增全局操作记录请求、`router/routes.ts` 与 admin 侧栏菜单新增「操作记录」页面、`utils/oplog.ts` 视需要扩展价格变更摘要。
- 文档：`docs/design/api-contract.md` 补全局查询端点与 `STUDENT_PRICE_UPDATE` 规则；`docs/design/backend-design.md` 同步操作记录查询口径。
- 测试：后端 Mapper/Service/Controller 与改单价留痕单测；前端全局页与 `formatOperationExtra` 单测。
