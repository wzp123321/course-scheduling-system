# 重命名后聚焦运行时回归（MOVE 修复）

> **修复后复测（2026-12-21 23:21）：正常 UI MOVE 已通过，drop=1；见文末“修复后复测”。以下 23:11–23:17 的失败记录保留为修复前历史。**

- 时间：2026-12-21 23:11–23:17（Asia/Shanghai）；本机 Edge，Playwright 1.66.1 headless。
- 环境：`http://127.0.0.1:8081`（新 dist `course-scheduling-web/dist`，`/api` 反代 8080）；后端 8080 在线。未重启/杀死服务，未改生产代码/测试/文档。
- 账号：API 重新注册 `13900001234 / password123`（教师 id=1，回归老师，profileCompleted=true）。
- 造数：时段 上午 09:00-10:30 / 下午 14:00-15:30 / 晚上 18:30-20:00；学生 张伟、李娜；通过 `POST /api/schedule/save` 保存 2027-01 课次：
  - #1 张伟 2027-01-05 上午（PENDING，billId=1）
  - #2 李娜 2027-01-05 下午（PENDING，billId=2）
  - 收费单 #1/#2 各 ¥200（20000 分，UNPAID）。
- 证据目录：`.sdd/e2e-after-rename/`。

## 修复前结论（历史）

| 项目 | 结果 | 说明 |
|---|---|---|
| UI 登录、`/admin`、`/workbench` | **通过** | 登录 200/code=0；后台“统计看板”、工作台“今日工作台”正常渲染；/api/** 均 200 |
| 正常 UI 拖动已保存课次（MOVE） | **失败（阻断）** | 真实鼠标拖拽只有 dragstart/dragover，无 drop；无 MOVE 草稿、无提示，目标格不变 |
| 保存 MOVE + 保存后课次显示（回归重点） | **通过（仅诊断性绕过）** | 在浏览器页内临时把 dropEffect 兼容为 move 后，完整 MOVE 流程成功；保存后/刷新后目标格均有课次，原格隐藏；API 状态/继承正确 |
| 拖回原位抵消 MOVE | **通过（仅诊断性绕过）** | 同上，drop 生效后可见“已恢复原位”、草稿清空、保存按钮禁用 |

**修复前总体：本轮回归未通过（修复后见文末复测）。** 根因是拖拽效果协商：已保存课次的 `effectAllowed='move'` 与目标格强制 `dropEffect='copy'` 不兼容，浏览器在 dragend 前取消 drop，用户无法通过正常拖拽发起调课。课次“保存后消失”的修复本身在 drop 发生后验证有效。

## 通过项

- `/login`：用新账号填写手机号/密码，点击登录，`POST http://127.0.0.1:8081/api/auth/login` → HTTP 200、`code=0`，落地 `/admin/analytics`；提示“登录成功，欢迎回来”。
- `/admin`：标题“统计看板”，页面正常；`/meta/enums`、`/teachers/me`、`/dashboard/stats?month=2026-12` 均 200。
- `/workbench`：标题“今日工作台”，页面正常；`/subjects?enabledOnly=true`、`/workbench/overview`、`/workbench/month-lessons?month=2026-12&includeDead=false`、`/workbench/missed-lessons` 均 200。
- `/admin/schedule`：默认 `2027年1月`、学科“语文”，基线课次可见：张伟在 2027-01-05 上午、李娜在 2027-01-05 下午，目标格 2027-01-08 下午为空。
- 截图：`after-rename-admin.png`、`after-rename-workbench.png`、`schedule-after-rename-before-move.png`。

## 失败项（阻断）：正常 UI 无法把已保存课次拖到目标格

- 复现步骤：
  1. 登录后进入 `/admin/schedule`，保持默认 `2027年1月`、“语文”。
  2. 选中 `.tgrid tbody tr` 中日期为 5 的行、第 1 个 `td.cell` 内的 `.chip`（张伟，已保存 lesson #1）。
  3. 用真实鼠标按下并慢速移动到 2027-01-08 下午格（日期 8 行、第 2 个 `td.cell`），停留后松开。
- 观察（`results-normal-drag.json`）：
  - 事件计数：`dragstart=1`、`dragenter=7`、`dragover=29`、`dragend=1`、**`drop=0`**。
  - 目标格 `dragover` 均 `defaultPrevented=true`，但 `effectAllowed=move`、`dropEffect=copy`。
  - 拖拽后：源格仍为“张伟”；目标格仍为空；`localStorage['draft:1:2027-01:1'] = null`；无 `.el-message` 提示。
  - console error / pageerror / failed request 均为 0。
- 期望：目标格出现“张伟”moved 草稿 chip，源格隐藏，localStorage 生成 `{type:'MOVE', lessonId:1, toDate:'2027-01-08', toSlotId:2}`，提示“已调课…（待保存）”。
- 实际：上述均未发生，UI 无法进入保存 MOVE 的路径。
- 根因定位（只读源码）：
  - `course-scheduling-web/src/views/admin/schedule/useScheduleBoard.ts:456`：已保存课次/草稿课次 `setTransfer(e, 'lesson:...', 'move')` → `effectAllowed='move'`。
  - 同文件 `:478`：`onCellDragOver` 无条件 `e.dataTransfer.dropEffect = 'copy'`。
  - 对比：学生池 `:427`、顺延卡 `:436` 使用 `effectAllowed='copy'`，与 dropEffect 匹配，可正常 drop；已保存课次的 move/copy 组合被浏览器取消。
- 截图：`repro-normal-drag-after.png`（拖拽失败后，源格仍有张伟、目标格为空）。
- 说明：该问题与后端 MOVE 无关，也未由本轮重命名引入；属于本轮之前就存在的拖拽效果协商缺陷（本次首次在真实鼠标拖拽下暴露）。

## 诊断性验证：drop 生效后的 MOVE 修复与保存链路

测试专用 shim（仅在 Playwright 页面内监听 `dragover`，当 `effectAllowed==='move'` 时把 `dropEffect` 改为 `move`；未改任何生产文件/dist）后重跑，其余步骤仍为真实 UI 拖拽/保存：

- 拖拽 lesson #1 到 2027-01-08 下午：drop 生效；目标格出现虚线 moved chip“张伟”，源格隐藏；草稿 `{type:'MOVE', lessonId:1, toDate:'2027-01-08', toSlotId:2}`；提示“已调课：张伟 → 1月8日 下午（待保存）”。
- 保存前拖回原位：提示“已恢复原位”；草稿清空；保存按钮禁用；流程被正确抵消。
- 再次拖到 2027-01-08 下午并保存：`POST /api/schedule/save` 返回 `code=0`、`saved=[{clientId, type:'MOVE', lessonId:1, newLessonId:3}]`、`conflicts=[]`；结果弹窗“成功保存 1 项 · 冲突未保存 0 项”。
- 保存后棋盘的回归断言：目标格（2027-01-08 下午）显示服务端“张伟”；原格（2027-01-05 上午）为空；草稿清空。刷新页面后目标格仍有“张伟”，原格仍为空——**证明“调课后课次在棋盘消失”的缺陷在 drop 正常发生时已修复**。
- API 校验：
  - 原课次 #1：`status=RESCHEDULED`、`remark=调至 2027-01-08 下午 14:00-15:30`、`billId=1`，操作记录含 `LESSON_RESCHEDULE`。
  - 新课次 #3：`status=PENDING`、`originType=RESCHEDULE`、`originLessonId=1`、`lessonDate=2027-01-08`、`slotId=2`、`isMakeup=false`、`billId=1`，操作记录含 `LESSON_CREATE`。
  - `/api/schedule`：2027-01-05 上午格 `lesson=null`；2027-01-08 下午格 `lesson.id=3`（张伟）。
  - 收费单 #1：金额 20000 分不变，继承正确。
- 截图：`diagnostic-move-draft.png`、`diagnostic-move-cancelled.png`、`diagnostic-save-result.png`、`diagnostic-move-saved.png`、`diagnostic-move-reloaded.png`。
- 结果文件：`results-diagnostic-move.json`。此项**不能**计为正常 UI 通过，仅用于证明阻断点唯一性和 MOVE 修复本身有效。

## 现有数据终态与补充

- 数据被诊断性保存移动后，当前库中张伟 2027-01-05 上午原课次 #1 为 RESCHEDULED，新课次 #3 在 2027-01-08 下午（PENDING）；李娜 #2 仍为 2027-01-05 下午 PENDING；收费单仍为 UNPAID ¥200 x2。
- 原始结果：`results-normal-drag.json`（正常 UI 失败证据）、`results-after-rename-move.json`（首轮脚本在 drag 失败后异常中断的记录）、`results-diagnostic-move.json`、`results-summary.json`。
- 建议（未执行）：将 `onCellDragOver` 的 `dropEffect` 与拖拽来源匹配（课次 `'move'`，学生池/顺延 `'copy'`），或将课次 `effectAllowed` 设为 `'copyMove'` 并统一 `dropEffect`；修复后必须重跑本报告的“正常 UI”脚本，确认 `drop=1`。

## 修复前最终判定（历史）

- 登录与路由渲染：**通过**。
- 正常 UI 调课（核心验收点）：**失败，阻断**，详见失败项。
- MOVE 保存后渲染/API 契约/拖回原地：修复代码逻辑在诊断性 drop 下**通过**，但正常用户路径仍不可达，需先修复拖拽效果协商后再复测。

## 修复后复测（2026-12-21 23:18–23:21，正常 UI，无 shim）

- 修复：`onCellDragOver` 改为按拖拽来源设置 `dropEffect`（课次 `move` / 学生池与顺延 `copy` / 不可编辑 `none`；见 `useScheduleBoard.ts:475-481`）；`pnpm build` 后 dist 已更新，Nginx 8081 服务新 dist。后端 8080 未重启。开发库保留上一轮数据，本轮复测使用 PENDING 课次 #4（张伟 2027-01-12 上午）继续调课（复测首轮先以 #3 验证成功并生成 #4；修正事件计数采集后以 #4 完整重跑，以下为最终结果）。
- 登录与路由：UI 登录 200/code=0；`/admin` 标题“统计看板”（`retest-admin.png`）、`/workbench` 标题“今日工作台”（`retest-workbench.png`）；`/admin/schedule` 默认 2027年1月、学科语文。
- **MOVE 主流程：通过。** 真实鼠标从 2027-01-12 上午的“张伟”拖到 2027-01-13 下午：
  - 事件计数：`dragstart=1`、`dragover=34`（`defaultPrevented=true`，`effectAllowed=move`、`dropEffect=move`）、**`drop=1`**；无 console/pageerror。
  - 目标格出现虚线 moved chip“张伟”，原格隐藏；草稿 `{type:'MOVE', lessonId:4, toDate:'2027-01-13', toSlotId:2}`；提示“已调课：张伟 → 1月13日 下午（待保存）”（`retest-move-draft.png`）。
  - 保存：`POST /api/schedule/save` → `code=0`、`saved=[{type:'MOVE', lessonId:4, newLessonId:5}]`、`conflicts=[]`；结果弹窗“成功保存 1 项 · 冲突未保存 0 项”（`retest-move-save-result.png`）。
  - 保存后棋盘：目标格 2027-01-13 下午显示服务端“张伟”，原格 2027-01-12 上午为空（`retest-move-saved.png`）；刷新页面后目标格仍有“张伟”、原格仍为空（`retest-move-reloaded.png`）。
  - API：原课次 #4 `status=RESCHEDULED`、`remark=调至 2027-01-13 下午 14:00-15:30`、`billId=1`；新课次 #5 `status=PENDING`、`originType=RESCHEDULE`、`originLessonId=4`、`lessonDate=2027-01-13`、`slotId=2`、`billId=1`；收费单 #1 总额 20000 分不变；网格原格 `lesson=null`、新格 `lesson.id=5`；操作记录含 `LESSON_RESCHEDULE` / `LESSON_CREATE`。
- **学生池拖入：通过。** 拖“李娜”到 2027-01-14 下午：`dragstart=1`、`dragover=21`、**`drop=1`**、`dragend=1`，`effectAllowed=copy`、`dropEffect=copy`；目标出现 ADD 草稿 chip，草稿 `{type:'ADD', studentId:2, date:'2027-01-14', slotId:2}`；提示“已排入：李娜 · 1月14日 下午（待保存）”（`retest-student-pool-drop.png`）；随后悬停 chip 点 × 取消，草稿清空。
- **顺延卡片拖入：通过。** 经 API 建今日课次 #6（李娜 2026-12-21 晚上）并请假生成顺延 #7；刷新后顺延区显示“李娜 原 2026-12 1 节待补”。拖顺延卡到 2027-01-15 晚上：`dragstart=1`、`dragover=22`、**`drop=1`**、`dragend=1`，`effectAllowed=copy`、`dropEffect=copy`；目标出现“李娜 + 顺延”chip，草稿 `{type:'DEFER_MAKEUP', originLessonId:7, date:'2027-01-15', slotId:3}`（`retest-deferred-draft.png`）。
  - 保存前顺延确认弹窗：“本次补 1 节，还剩 0 节未排入”（`retest-deferred-confirm.png`）；确认后 `saved=[{type:'DEFER_MAKEUP', lessonId:8, originLessonId:7}]`、`conflicts=[]`；结果弹窗“本次补 1 节，还剩 0 节未补”（`retest-deferred-result.png`）。
  - 保存后目标格保留“李娜 顺延”，顺延区 0 节（`retest-deferred-saved.png`）；API 新课次 #8 `PENDING`/`isMakeup=true`/`originLessonId=7`，原顺延 #7 `DEFERRED_SCHEDULED`。
- console error / pageerror / failed request 均为 0；`results-retest-normal-move.json` 全部断言通过。
- **修复后最终判定：通过。** 修复前记录的拖拽 drop=0 问题已消除，正常 UI 课次调课、保存后显示、刷新后显示、API 契约与 bill 继承均符合预期；学生池与顺延卡拖入未受影响。
