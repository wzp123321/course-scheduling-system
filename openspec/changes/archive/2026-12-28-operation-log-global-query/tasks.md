# Tasks

## 1. 后端全局操作记录查询

- [x] 1.1 在 `OperationLogMapper` 新增 `selectRowsFiltered` / `countRowsFiltered`（`action`、`sourceClient`、`actorId`、`fromDate`、`toDate`、`keyword` 过滤），`selectRowsFiltered` 增加 `LEFT JOIN student` 带出 `student_name` 与 `l.trace_id`，旧方法委托统一实现；`OperationLogRow` 补 `studentName`、`traceId` 字段；验证：`mvn test -Dtest=OperationLogQueryTest` 通过，覆盖多条件组合、教师隔离与时间倒序
- [x] 1.2 `OperationLogVO` 补 `studentName`、`traceId`；`OperationLogService` 新增 `pageGlobal(...)`（校验 `page >= 1`、`size` 1–100、复用 `assemble`）并保留 `pageByStudent` / `listByObject` 行为；验证：单测覆盖 VO 组装、附件批量绑定与非法分页参数 40001
- [x] 1.3 新增 `GlobalOperationLogController` 暴露 `GET /api/operation-logs`（`@CurrentTeacher` 取教师 ID，不接受客户端传入 `teacherId`）；同步 `docs/design/api-contract.md` 新增端点与筛选参数、`docs/design/backend-design.md` 操作记录查询口径；验证：Controller 单测覆盖教师隔离、组合筛选与空结果，契约文档与实现字段逐项一致

## 2. 改单价写入操作记录

- [x] 2.1 `OperationAction` 新增 `STUDENT_PRICE_UPDATE("改单价", STUDENT)`；`StudentService.updatePrice` 在单价更新成功后调用 `OperationLogger.write`，`objectType=STUDENT`、`objectId=studentId`、状态均 null、`extra={"originalUnitPrice":旧分,"newUnitPrice":新分}`，并更新方法注释；验证：`mvn test -Dtest=StudentApiTest` 覆盖成功留痕、extra 原/新单价与失败不留痕，同步更新 `MetaEnumsTest`、`SecurityAndMetaApiTest` 动作字典断言
- [x] 2.2 前端 `utils/oplog.ts` 的 `formatOperationExtra` 增加 `originalUnitPrice` / `newUnitPrice` 分支，以 `formatYuan` 输出「单价：¥x → ¥y」；验证：`utils/__tests__/oplog.spec.ts` 覆盖价格变更摘要与既有键不回归
- [x] 2.3 同步 `docs/design/api-contract.md` §5.5 改单价规则与 `STUDENT_PRICE_UPDATE` 动作说明；验证：文档写明同事务写操作记录、extra 字段与不改历史单价快照

## 3. 前端全局操作记录页

- [x] 3.1 `src/api/oplog.ts` 新增 `listGlobalOperationLogs(query)`，在 `src/types/common.ts` 补 `studentId`、`studentName`、`traceId` 与查询参数类型；验证：`api/__tests__/endpoints.spec.ts` 覆盖请求路径与参数传递
- [x] 3.2 `src/router/routes.ts` 与 `AdminLayout.vue` 侧栏增加「操作记录」`/admin/operation-logs`（「数据」组，位于「退费单」之后、「学科管理」之前）；验证：菜单项与路由标题一致，本次改动相关 `vue-tsc` 无类型错误（`layouts.spec.ts` 受既有 `markdown-it` 依赖缺失阻断，未能执行）
- [x] 3.3 新增 `src/views/admin/OperationLogsView.vue`：筛选栏（时间范围、学生、对象类型、动作、来源端、操作人、备注关键字，选项来自 `GET /api/meta/enums`，动作按对象类型联动）、`.panel-fill` + `.table-scroll` + `el-table height="100%"` + 固定底部分页（background，size ≤100）、列展示学生姓名/对象/动作/状态变化/备注与 extra 摘要/图片预览/操作人·来源端/时间，点击学生或对象跳既有详情抽屉；验证：`OperationLogsView.spec.ts` 5 项覆盖初始加载、失败清空、请求序号防竞态、分页重置、详情跳转，样式无裸 hex、`:deep()`、`!important`
- [x] 3.4 同步 `docs/design/frontend-design.md` §4.10 操作记录页的列表筛选与跳转口径；验证：文档描述与 `operation-log` 规格一致，无版本变更或修订记录小节

## 4. 集成验证

- [ ] 4.1 运行 `mvn test` 与 `pnpm test`、`pnpm typecheck`、`pnpm build`；验证：全部命令通过，无新增失败用例
- [ ] 4.2 启动前后端逐项核对全局筛选、分页、空态、图片预览、详情跳转与改单价留痕；验证：改单价后全局页与学生详情时间线均出现单价变更记录，浏览器无 console error、无横向溢出

## Workflow follow-up

- 审核通过后归档本 change，并将 `specs/operation-log/spec.md` 合入主 specs。
