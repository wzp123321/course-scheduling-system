# 浏览器运行时验证报告（tasks 6.10 / 7.1 / 7.4 / 8.3）

- 时间：2026-12-21 22:20–22:30（Asia/Shanghai）；本机 Edge，Playwright 1.66.1 headless。
- 环境：`http://127.0.0.1:8081`（Nginx 静态 dist + `/api`、`/uploads` 反代 8080）；后端 8080 在线。未重启/杀死服务，未改生产代码/测试/文档。
- 账号：`13912345678 / password123`（教师 E2E老师，id=1）。
- 造数（仅 API 前置）：时段 上午/下午/晚上、上午B/下午B/晚上B、晚上C；学生 张伟/李娜/王强/赵敏/陈晨/刘洋/孙悦；今日课次由排课保存生成。
- 证据目录：`.sdd/e2e/`（PNG + `results-*.json`）。

## 总览

| 目标 | 结论 | 摘要 |
|---|---|---|
| 8.3 部署/代理 | **通过** | `/admin`、`/workbench` 渲染正常，UI 登录成功，`/api/**` 经 8081 全部 200 |
| 7.1 账务页 | **通过** | 标记已收→刷新已收；撤销→刷新未收；金额不变；操作记录/备注可见 |
| 7.4 工作台 | **通过** | 完成/部分上课/请假均成功，刷新后状态、统计、课后记录与操作记录一致 |
| 6.10 排课页 | **通过（场景限制）** | 拖拽、草稿刷新恢复、保存、冲突高亮/原因、顺延确认与顺延课次均实测；仅一个学科，跨学科占用未覆盖 |

## 8.3 部署/代理

- 未登录访问 `/admin`、`/workbench` 均跳 `/login?redirect=...` 并正常渲染登录页（非 404/白屏）。
- UI 登录：`POST http://127.0.0.1:8081/api/auth/login` → HTTP 200、`code=0`，提示“登录成功，欢迎回来”，落地 `/admin/analytics`。
- 已登录：管理后台标题“统计看板”，工作台标题“今日工作台”，页面内容完整。
- 经 8081 的 `/api` 请求均 200：`/auth/login`、`/meta/enums`、`/teachers/me`、`/dashboard/stats?month=2026-12`、`/subjects?enabledOnly=true`、`/workbench/overview`、`/workbench/month-lessons?month=2026-12&includeDead=false`、`/workbench/missed-lessons`。
- 截图：`deploy-admin-redirect-login.png`、`deploy-workbench-redirect-login.png`、`deploy-admin-dashboard.png`、`deploy-workbench.png`。

## 7.1 账务页（收费单 #1：张伟 / 2026-12 / ¥200）

- 初始：未收，金额 20000 分，收款日期 —。
- UI「标记已收」：弹窗填收款日期 `2026-12-21`、备注 `E2E收款-初始备注`；响应 `code=0`、`status=PAID`、`paidDate=2026-12-21`；刷新后行显示“已收 / 2026-12-21 / ¥200”，金额未变。成功提示“已标记已收…”。
- UI「撤销收款」：备注留空被拦截（提示“请填写备注”）；填 `E2E撤销收款-备注可追踪` 后确认；响应 `code=0`、`status=UNPAID`、`paidDate=null`、`remark` 同请求；刷新后“未收 / 收款日期 —”，金额仍 20000 分。
- 详情弹窗/操作记录：时间线含“标记已收”（未收→已收、收款日期 2026-12-21、备注）与“撤销收款”（已收→未收、原收款日期 2026-12-21、备注）；API `operationLogs` 的 `extra.paidDate` / `extra.originalPaidDate` 与页面一致。
- 截图：`bills-list-before.png`、`bills-mark-paid-dialog.png`、`bills-after-paid-reload.png`、`bills-revoke-dialog.png`、`bills-after-revoke-reload.png`、`bills-detail-operation-logs.png`。
- 结果文件：`results-deploy-bills.json`（全部断言通过，无 console/pageerror）。

## 7.4 工作台

- 初始（首批动作前）：今日课程数 5 节，本月待点完成数 3 节，待办 0 笔。
- 完成（赵敏，lesson #5）：填课后记录（内容/作业/反馈）与备注；响应 `COMPLETED`、note 三项回填、`deferredLessonId=null`；统计待点 3→2；刷新后状态“已完成”；课次管理详情显示课后记录及“完成”操作记录（来源 Web 工作台）。
- 部分上课（陈晨，lesson #6）：计划 90 分，实上 1 小时；提示“少上 0.5 小时（0.5 小时）· 折价 ≈ ¥66.67（30 ÷ 90 × ¥200）”；响应 `PARTIAL`、`actualMinutes=60`、`shortMinutes=30`、`deductionState=PENDING`、`deductionAmount=6667`；统计待点 2→1；详情显示“1 小时 / 0.5 小时”“¥66.67（待入账）”。
- 请假（刘洋，lesson #7）：填备注；响应 `LEAVE`、`deferredLessonId=8`；统计待点 1→0、今日课程数 5→4；刷新后该行从今日课表移除；课次管理勾选“含留痕记录”后可见“请假”及“待上课→请假”操作记录；API 顺延记录 #8 为 `DEFERRED_PENDING`、`lessonDate=null`、`originType=DEFER`、`originLessonId=7`、`billId=6`。
- 刷新后最终（该批）：今日 4 节（赵敏/张伟 已完成、李娜/陈晨 部分上课），待点 0，待办 0；页面与 API 一致。
- 截图：`workbench-before.png`、`workbench-complete.png`、`workbench-partial.png`、`workbench-leave.png`、`workbench-after-reload.png`、`lessons-detail-complete-log.png`、`lessons-detail-partial-log.png`、`lessons-detail-leave-log.png`；清晰弹窗截图 `workbench-complete-dialog-clean.png`、`workbench-partial-dialog-clean.png`、`workbench-leave-dialog-clean.png`。
- 结果文件：`results-workbench.json`、`results-leave-detail.json`、`results-workbench-dialogs.json`。
- 说明：为补拍清晰弹窗，另建 lesson #14（孙悦，22:15-23:30，今晚 C），仅打开弹窗后取消，未改状态；因此**当前实时**工作台为今日 5 节、待点 1 节，不影响上述动作时断言。
- 弹窗副标题“少上 0.5 小时（0.5 小时）”存在时长单位重复的小文案问题（不影响折价值）。

## 6.10 排课页

- 初始默认下月 `2027年1月`，学科下拉选择“语文”；月份可切到 `2026年12月`（6 个时段列、6 名学生、顺延待补区）。
- 拖拽/草稿：学生池拖“张伟”到 `2027-01-05 上午` → 格子出现虚线草稿 chip；`localStorage['draft:1:2027-01:1']` 含 `{type:ADD, studentId:1, date:2027-01-05, slotId:1}`；工具栏显示“有未保存的改动 · 1 项”。刷新后页面仍为 2027年1月，提示“已恢复未保存草稿（1 项变更）”，草稿 chip 恢复。
- 保存：点击保存先弹“保存排课 · 顺延待补确认”（本次补 0 节，还剩 2 节未排入），确认后 `POST /api/schedule/save` → `saved` 1 项 ADD（lesson #9）、`conflicts=[]`、收费单 #7 张伟 2027-01 `CREATED ¥200`；结果弹窗“成功保存 1 项 · 冲突未保存 0 项”；草稿清空，API 课次 #9 `PENDING`。
- 格冲突：UI 先把“王强”拖到空格（`2026-12-28 下午`，续跑用 `2026-12-29 下午`），随后 API 在同一格生成“李娜”课次（#10/#11），再保存 → 服务端返回 `conflicts[0].reason=CELL_OCCUPIED`、`reasonLabel=该格已有排课`、`occupant=李娜/下午 14:00-15:30`；结果弹窗“成功保存 0 项 · 冲突未保存 1 项”；刷新后同格显示“李娜 + 王强”，王强 chip 变红，出现“有 1 项变更保存时冲突未生效”横幅；悬浮提示“该格已有排课 / 占用：李娜 · 下午 14:00-15:30”。点 chip 的 × 可清除冲突草稿。
- 顺延补课：顺延区拖“王强”（原 #4）到 `2027-01-07 上午` → 草稿 `DEFER_MAKEUP`；保存前确认弹窗“本次补 1 节，还剩 1 节未排入”；保存响应 `DEFER_MAKEUP`（lesson #12）、`conflicts=[]`、`deferredSummary={totalCount:2,placedCount:1,leftCount:1}`；结果弹窗“本次补 1 节，还剩 1 节未补”；刷新后格子显示“王强 顺延”，顺延区剩 1 节；API 课次 #12 `isMakeup=true`、`originLessonId=4`、`billId=3`，原待排 #4 `DEFERRED_SCHEDULED`。再拖“刘洋”（#8）到 `2027-01-09 下午`，确认弹窗“本次补 1 节，还剩 0 节未排入”，保存成功（lesson #13、`placedCount=1,leftCount=0`），原待排 #8 `DEFERRED_SCHEDULED`；顺延区 0 节。
- 截图：`schedule-draft.png`、`schedule-draft-restored.png`、`schedule-save-result-add.png`、`schedule-conflict-result.png`、`schedule-conflict-highlight.png`、`schedule-conflict-tooltip.png`、`schedule-deferred-draft.png`、`schedule-deferred-confirm.png`、`schedule-deferred-confirm-dialog.png`、`schedule-deferred-result.png`、`schedule-after-deferred-save.png`、`schedule-initial-current-month.png`。
- 结果文件：`results-schedule.json`（首轮，后段被测试脚本 locator 严格模式异常中断，非产品异常）、`results-schedule-resume.json`（冲突高亮/提示与王强顺延全通过）、`results-deferred-dialog.json`（刘洋顺延与确认弹窗全通过）。

## 发现的问题 / 限制

1. **（轻微，体验）刷新后月份回到默认下月，当月草稿不立即呈现。** 复现：选 `2026-12`，拖“赵敏”到 `2026-12-30 晚上` 生成草稿 → 刷新页面变为 `2027-01`，无恢复提示；切回 `2026-12` 后才提示“已恢复未保存草稿（1 项变更）”。草稿未丢（按 `draft:{teacherId}:{month}:{subjectId}` 存储），但用户可能误以为丢失。证据：`schedule-current-month-draft-before-reload.png`、`schedule-after-reload-default-month.png`、`schedule-current-month-draft-restored.png`、`results-month-draft.json`。
2. **（环境限制）跨学科占用未覆盖。** 库中仅“语文”一个启用学科；且前端在拖入已占用格时即拦截（`该格已有排课`），不会产生服务端冲突。为验证冲突高亮/原因，采用“UI 拖入空格 → API 在保存前占用同格 → UI 保存”的并发场景，成功覆盖 `CELL_OCCUPIED` 的返回、结果弹窗、标红、横幅与悬浮原因；该策略属测试造数，不是缺陷。
3. **（预期行为说明）请假后该课次不再出现在“今日课表”，今日课程数减少。** 契约定义今日课表/今日课程数为有日期活课次（PENDING/COMPLETED/PARTIAL），LEAVE 为留痕状态；课次管理勾选“含留痕记录”可查看。已实测一致，未计为缺陷。
4. **（文案）部分上课预览“少上 0.5 小时（0.5 小时）”重复单位。** 数值计算正确，仅展示冗余。

## 异常与原始结果

- 最终成功运行的 console error / pageerror / failed request 均为 0；首轮排课续跑异常为测试脚本 `locator('.page')` 严格模式匹配到 2 个节点，已修正并在续跑脚本中完成，不是产品错误。
- 原始证据：`results-summary.json`（汇总）、`results-deploy-bills.json`、`results-workbench.json`、`results-workbench-dialogs.json`、`results-leave-detail.json`、`results-schedule.json`、`results-schedule-resume.json`、`results-deferred-dialog.json`、`results-month-draft.json`。
