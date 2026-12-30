# hint-copy-cleanup 详设（实现细节）

> 依据：`openspec/changes/hint-copy-cleanup/design.md`（决策与理由只看它，本文件只写改哪个文件哪一行、改成什么）。
> 前端根目录：`course-scheduling-web/src/`

## 1 删除（6 处）

| # | 文件 | 定位锚点（grep 当前文本） | 动作 |
|---|---|---|---|
| 1 | `views/admin/BillsView.vue`（约 426 行） | `收款日期不得晚于今天` | 删除所在的整个 `<div class="field-tip ...">…</div>` 节点 |
| 2 | `views/admin/RefundsView.vue`（约 582 行） | `到账日期不得晚于今天` | 同上 |
| 3 | `views/workbench/WorkbenchView.vue`（约 1009 行） | `查找这个月的课程，或查看收款明细` | 删除所在 `<p class="wbv-sub">…</p>` 及其包裹的父节点（若父节点只含该 `<p>`） |
| 4 | `views/workbench/WorkbenchView.vue`（约 994-997 行） | `class="wbv-trend-notes"` | 删除整个 `wbv-trend-notes` 节点（两行指标说明）；**保留** 902 行附近的 `wbv-sub` 口径说明 |
| 5 | `components/feedback/FeedbackDialog.vue`（约 235 行） | `先让 AI 帮你补全复现步骤或需求场景` | 删除所在 `<div class="assist-sub">…</div>` |
| 6 | `components/feedback/FeedbackDialog.vue`（约 265 行） | `状态由开发者处理并同步` | 文本改为只保留 `共 {{ mine.length }} 条反馈`（表达式按原变量名） |

## 2 缩短（7 处）

| # | 文件 | 定位锚点 | 新文案 |
|---|---|---|---|
| 7 | `views/admin/lessons/DeferredPendingDrawer.vue`（约 109-111） | `汇总全部尚未补课的顺延记录` | `补课请到对应学科排课页把卡片拖入日期并保存，此处仅查看` |
| 8 | `views/admin/lessons/LegacyPendingDrawer.vue`（约 123-125） | `仅列出早于上月、状态为待上课` | `仅含早于上月的待上课次；补录不修改已生成收费单` |
| 9 | `views/admin/PausedStudentsView.vue`（约 82） | `恢复后暂停待排课次转入顺延待补` | `暂停不退款，恢复后转入顺延待补` |
| 10 | `views/admin/ScheduleView.vue`（约 614） | `class="repeat-hint"` 内文本 | `跨月或超范围周次自动跳过` |
| 11 | `views/admin/students/StudentSubjectDialog.vue`（约 173-175） | `新增后立即生成该学科收费标准` | `新增后不生成课次，也不改已生成收费单` |
| 12 | `views/admin/students/StudentBatchGradeDialog.vue`（约 52-54） | `仅支持在读或暂停学生，未选择目标年级的将保持不变` | 只保留 `已选 N 名学生`（保留原动态计数表达式，删掉其后的规则说明句） |
| 13 | `views/admin/students/StudentImportDialog.vue`（约 93-95） | `无法解析出省市区的行不允许导入` | `支持 .xlsx / .csv，最多 200 行；住址须含省/市/区；按姓名 + 家长电话匹配更新或新增` |

## 3 不改

- `agent/` 目录下所有提示。
- `components/lesson/*` 的 `tipText`（动态上下文提示）。
- `ImageUpload.vue` 张数/体积约束、`StudentDeleteDialog` / `DeleteAccountDialog` 的 `el-alert`、空态/错误态、`field-tip` 等 CSS 类定义。

## 4 测试影响

- 先 grep 受影响测试（`PausedStudentsView.spec.ts`、`feedbackComponents.spec.ts`、`LegacyPendingDrawer.spec.ts`、`LegacyBackfillDialogs.spec.ts` 及其他）是否断言了旧文案；断言旧文案则改为新文案，仅断言"存在提示"而文案已被删除的则删掉该断言。
- 运行命令（前端根目录）：`npx vitest run <相关 spec 路径…>`。
