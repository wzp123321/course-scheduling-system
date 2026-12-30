# Proposal

## Why

页面常驻的静态说明文字过多，很多在讲规则和操作方式而不是当前状态，信息密度被稀释，教师需要反复读说明才能找到实质内容。清理后只保留不可逆警告、硬性约束和动态状态。

## What Changes

- 删除 6 处重复或无信息量的静态说明：与校验提示重复的日期说明（收款日期、到账日期）、工作台指标口径重复段、工作台占位副标题、反馈弹窗 AI 辅助说明、反馈列表状态解释。
- 缩短 7 处长说明为一句或短句：顺延待补抽屉说明、历史遗留抽屉说明、暂停学生页说明、按周重复提示、新增学科弹窗说明、批量升年级弹窗说明、导入学生说明。
- 明确保留：不可逆操作警告、图片上传硬约束、动态状态与计数、空态与错误态文案、对话框顶部上下文行、教师助手模块文案。
- 不改变任何交互逻辑、接口与校验规则。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

无。纯页面文案清理，不改变系统行为，`.openspec.yaml` 已设置 `skip_specs: true`。

## Impact

仅前端模板文案：11 个 `.vue` 文件（`BillsView`、`RefundsView`、`WorkbenchView`、`FeedbackDialog`、`DeferredPendingDrawer`、`LegacyPendingDrawer`、`PausedStudentsView`、`ScheduleView`、`StudentSubjectDialog`、`StudentBatchGradeDialog`、`StudentImportDialog`）。不涉及接口、数据结构与样式类，`field-tip` 等样式仍被其他位置使用，不删除。
