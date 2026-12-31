# Tasks

## 1. 删除静态说明（6 处）

- [x] 1.1 删除 `BillsView.vue`、`RefundsView.vue` 的日期 `field-tip` 节点（与校验提示重复）。
- [x] 1.2 删除 `WorkbenchView.vue` 的占位副标题与 `wbv-trend-notes` 指标口径重复段。
- [x] 1.3 删除 `FeedbackDialog.vue` 的 `assist-sub`，并将我的反馈计数文案缩为 `共 N 条反馈`。

## 2. 缩短长说明（7 处）

- [x] 2.1 按 design.md 的对照表缩短 `DeferredPendingDrawer`、`LegacyPendingDrawer`、`PausedStudentsView`、`ScheduleView`、`StudentSubjectDialog`、`StudentBatchGradeDialog`、`StudentImportDialog` 的 7 处提示文案。

## 3. 验证

- [x] 3.1 检查涉及视图的前端测试是否断言旧文案，如有则同步更新。
- [x] 3.2 运行与本次改动直接相关的前端视图测试一次并报告结果。
