# 修复后聚焦浏览器回归（3 项轻微问题）

- 时间：2026-12-21 23:31–23:33（Asia/Shanghai）；本机 Edge，Playwright 1.66.1 headless。
- 环境：`http://127.0.0.1:8081`（最新 dist，`index.html` mtime 2026-12-21 23:29:04）+ 后端 8080；未重启/杀死服务，未改生产代码/测试/文档。
- 账号：`13900001234 / password123`（教师 id=1，回归老师）；开发库保留上一轮回归数据。
- 造数：API `POST /api/schedule/save` 新增今日 PENDING 课次 #9（张伟，2026-12-21 下午 14:00-15:30，计划 90 分钟，billId=4），供工作台预览验证。
- 证据目录：`.sdd/e2e-fixes/`。

## 结论

| 项目 | 结果 | 摘要 |
|---|---|---|
| 1. 排课页月份/草稿恢复 | **通过** | 无历史选择默认下月；手动选 2026-12 生成草稿后刷新，直接恢复当月并提示“已恢复未保存草稿”，草稿 chip 仍在；二次刷新保持 |
| 2. 工作台部分上课预览 | **通过** | 预览为“少上 0.5 小时 · 折价 ≈ ¥66.67（30 ÷ 90 × ¥200）”，无重复单位；取消后课次仍为 PENDING，未落变更 |
| 3. StudentSelect 冗余请求 | **通过** | 在收费单页选择已有学生“张伟”后，选择期间无 `GET /api/students/{id}`；只触发学生列表与账单筛选请求 |

最终 console error / pageerror / failed request 均为 0（全流程）。

## 1. 排课页月份/草稿恢复

- 全新浏览器上下文（无 localStorage 历史）：`/admin/schedule` 初始显示 `2027年1月`、学科“语文”，符合“默认无记录仍为下月”。注意：首屏加载后页面会立即写入默认选择 `schedule.selection:1 = {"month":"2027-01","subjectId":1}`（实现行为，不影响默认呈现）。截图：`schedule-default-next-month.png`。
- 点击“上个月”手动选到 `2026年12月`，学科仍为“语文”；`localStorage['schedule.selection:1'] = {"month":"2026-12","subjectId":1}`。截图：`schedule-current-month-selected.png`。
- 拖“李娜”到当月可编辑格 `2026-12-30 上午`：目标格出现虚线草稿 chip“李娜”，提示“已排入：李娜 · 12月30日 上午（待保存）”；`localStorage['draft:1:2026-12:1']` 含 `{type:'ADD', studentId:2, date:'2026-12-30', slotId:1}`，工具栏显示“有未保存的改动 · 1 项”；选择键仍为 `2026-12`。截图：`schedule-draft-before-reload.png`。
- 直接刷新（不手工切月）：页面仍为 `2026年12月`，立刻出现“已恢复未保存草稿（1 项变更）”，`draft:1:2026-12:1` 保留，day 30 的“李娜”草稿 chip 仍在。截图：`schedule-after-reload-restored.png`、`schedule-after-reload-restored-chip.png`（后者同时显示提示、2026年12月与草稿 chip）。
- 第二次刷新：仍直接恢复 `2026年12月`，再次提示“已恢复未保存草稿（1 项变更）”，chip 仍在。截图：`schedule-after-second-reload.png`。
- 学科切换：当前仅“语文”一个启用学科，**无法构造切学科场景**；两次刷新均保持学科“语文”与月份 `2026-12`。已通过重复刷新验证选择保留。
- 验证完成后点击“放弃草稿”清理未保存草稿；`draft:1:2026-12:1` 已移除，`schedule.selection:1` 仍为 `2026-12`。未保存至后端。
- 结果数据：`results-fixes.json`、`results-draft-chip-screenshot.json`。

## 2. 工作台部分上课预览

- `/workbench` 今日课表显示“张伟 · 语文 2026-12-21 14:00-15:30 计划 1.5 小时 待上课”。截图：`workbench-today-before-partial.png`。
- 打开“部分上课”弹窗，实上时长默认 `1.00` 小时（计划 90 分钟）。预览文案为：`少上 0.5 小时 · 折价 ≈ ¥66.67（30 ÷ 90 × ¥200）；折价在次月收费单扣减，若次月停课或退课无账单可挂则转未挂账退款。`
  - 不再出现“少上 0.5 小时（0.5 小时）”式重复单位；
  - 折价计算仍正确：30 ÷ 90 × ¥200 = ¥66.67。
  - 截图：`workbench-partial-preview-fixed.png`。
- 点击“取消”关闭弹窗；API 校验课次 #9 仍为 `PENDING`，无 `LESSON_PARTIAL` 操作记录，未提交变更。

## 3. StudentSelect 冗余请求

- 进入 `/admin/bills`；StudentSelect 首屏先加载学生列表 `GET /api/students?page=1&size=20`（200）。
- 从下拉列表选择已有学生“张伟”（命中首屏列表，不经过详情）；选择期间网络记录只有学生列表请求与 `GET /api/bills?month=2026-12&studentId=1&page=1&size=20`，**无 `GET /api/students/1`**；选择框正确显示“张伟”。截图：`student-select-no-extra-detail.png`。
- 全流程确实出现过一次 `GET /api/students/1`，发生在此前“工作台部分上课”打开弹窗加载当前单价时（`PartialLessonDialog` 的价格预估，属预期），与 StudentSelect 选择无关联。

## 限制 / 备注

- 仅有一个启用学科“语文”，无法实际验证“切学科后选择仍保留”；已通过重复刷新验证月份/学科选择持久化。
- 排课页首次加载会自动写入默认选择记录，因此“无记录”仅存在于首屏加载前；UI 默认仍正确显示下月。
- 原始结果：`results-fixes.json`（全部业务断言通过，`errors=[]`）、`results-draft-chip-screenshot.json`（补拍后刷新 chip 截图，全部通过）、`setup.json`。

## 证据清单

- 截图：`schedule-default-next-month.png`、`schedule-current-month-selected.png`、`schedule-draft-before-reload.png`、`schedule-after-reload-restored.png`、`schedule-after-reload-restored-chip.png`、`schedule-after-second-reload.png`、`workbench-today-before-partial.png`、`workbench-partial-preview-fixed.png`、`student-select-no-extra-detail.png`。
- 脚本/结果：`setup.mjs`、`verify-fixes.mjs`、`verify-draft-chip-screenshot.mjs`、`setup.json`、`results-fixes.json`、`results-draft-chip-screenshot.json`。
