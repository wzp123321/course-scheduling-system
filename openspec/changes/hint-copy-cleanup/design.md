# Design

## Context

静态说明文字散布在页面与弹窗模板中（`hint-box`、`task-tip`、`field-tip`、`muted` 等），均为纯展示节点，不承载逻辑。判定标准：用户不看这条是否会做错。

## Goals / Non-Goals

**Goals:**

- 只保留不可逆警告、硬性约束、动态状态/计数、空态与错误态文案、对话框顶部上下文行。
- 改动只涉及模板节点与文本，不动脚本、样式类、接口。

**Non-Goals:**

- 不动 `agent/` 模块的提示文案。
- 不做提示组件化或统一的文案规范提炼。

## Decisions

逐处改法：

### 删除（6 处）

| 文件:行 | 现状 | 动作 |
|---|---|---|
| `views/admin/BillsView.vue:426` | `收款日期不得晚于今天` | 删除该 `field-tip` 节点，同表单项已有 `paidDateError` 校验 |
| `views/admin/RefundsView.vue:582` | `到账日期不得晚于今天` | 删除该 `field-tip` 节点，同表单项已有 `refundDateError` 校验 |
| `views/workbench/WorkbenchView.vue:1009` | `查找这个月的课程，或查看收款明细` | 删除整个 `p.wbv-sub` |
| `views/workbench/WorkbenchView.vue:994-997` | `wbv-trend-notes` 两行指标解释 | 删除整块；902 行 `wbv-sub` 已保留口径说明，避免同口径两处重复 |
| `components/feedback/FeedbackDialog.vue:235` | `先让 AI 帮你补全复现步骤或需求场景，开发者更容易理解并处理。` | 删除 `div.assist-sub` |
| `components/feedback/FeedbackDialog.vue:265` | `共 N 条反馈，状态由开发者处理并同步` | 缩为 `共 N 条反馈` |

### 缩短（7 处）

| 文件:行 | 改为 |
|---|---|
| `views/admin/lessons/DeferredPendingDrawer.vue:109-111` | 补课请到对应学科排课页把卡片拖入日期并保存，此处仅查看 |
| `views/admin/lessons/LegacyPendingDrawer.vue:123-125` | 仅含早于上月的待上课次；补录不修改已生成收费单 |
| `views/admin/PausedStudentsView.vue:82` | 暂停不退款，恢复后转入顺延待补 |
| `views/admin/ScheduleView.vue:614` | 跨月或超范围周次自动跳过 |
| `views/admin/students/StudentSubjectDialog.vue:173-175` | 新增后不生成课次，也不改已生成收费单 |
| `views/admin/students/StudentBatchGradeDialog.vue:52-54` | 只保留 `已选 N 名学生` |
| `views/admin/students/StudentImportDialog.vue:93-95` | 支持 .xlsx / .csv，最多 200 行；住址须含省/市/区；按姓名 + 家长电话匹配更新或新增 |

### 不改

`StudentDeleteDialog`、`DeleteAccountDialog` 的 `el-alert`；`ImageUpload.vue:161` 约束；`ScheduleView` 冲突警示；`ScheduleResultDialog` 保存结果；各对话框顶部上下文行；空态/错误态文案；`agent/` 模块。

## Risks / Trade-offs

[现有前端测试可能断言了被删文案] → 执行时检查对应视图测试用例，若断言旧文案则同步更新为新文案或删除断言。

[删掉指标口径后新用户不理解「已上节数/实收」归属] → 902 行保留了一句口径说明，不丢失必要信息。
