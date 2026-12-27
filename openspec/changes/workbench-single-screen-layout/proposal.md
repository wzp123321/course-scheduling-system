# Proposal

## Why

工作台当前是三段无高度上限的纵向堆叠：指标区、今日课表与待办、本月全月课次表格依次撑开页面，后端 `/api/workbench/month-lessons` 与 `/api/workbench/missed-lessons` 一次返回整月全部课次，导致几十节课就需长距离滚动才能看到底部，教师每天打开工作台无法在一屏内掌握并处理今日事务。

## What Changes

- 工作台外壳改为固定一屏：指标区固定，中部今日课表/待办双栏与下部月度列表按剩余高度分配，滚动收口到各列表内部，页面级滚动条消失。
- `/api/workbench/month-lessons` 与 `/api/workbench/missed-lessons` 增加 `page` / `size` 查询参数（默认 `page=1`、`size=20`，`size≤100`），沿用 `PageResult(list,total,page,size)` 契约；按既有「日期 ASC、时段开始 ASC、id ASC」排序后切片。
- `month-lessons` 响应附 `weeklyCounts`（本月 6 个自然周的课次数），使「本月节奏」柱图不受当前页切片影响。
- 助手只读工具继续调用 Service 的无分页重载，保持整月汇总与漏点全量口径不变；Controller 走新增分页重载。
- 助手 `daily` 引导按 `lessonId` 计算目标课次所在页并自动翻页后再高亮定位，避免分页后误判「不在当前列表」。
- 漏点入口收敛：保留指标区「上月漏点」按钮与下部 Tab，移除重复的聚焦磁贴与待办横幅。
- `GET /api/workbench/overview` 的 `todayLessons` 与 `todos` 口径不变，待办列表走面板内滚。

**BREAKING**：`month-lessons` 与 `missed-lessons` 未传 `page`/`size` 时由返回全量改为返回第一页 20 条；调用方需读取 `total` 并按需翻页，助手工具因走 Service 重载不受影响。

## Capabilities

### New Capabilities
无。

### Modified Capabilities
- `workbench-overview`: 工作台首页增加一屏固定外壳、分区内滚、月度列表后端分页与周节奏统计、按课次定位所在页的助手引导语义，并收敛重复的漏点入口。

## Impact

- 后端：`com.css.workbench.controller.WorkbenchController`、`com.css.workbench.service.WorkbenchService`（双重载）、`com.css.workbench.vo.WorkbenchLessonListVO` / `WorkbenchMissedVO`、`WorkbenchApiTest`；文档 `docs/design/api-contract.md §14.2/14.3` 与 `docs/design/backend-design.md §3.9`。
- 前端：`src/views/workbench/WorkbenchView.vue`、`components/{TodayLessonsPanel,TodoPanel,MonthLessonsPanel,MissedLessonsPanel}.vue`、`src/api/workbench.ts`、`src/types/workbench.ts`、`src/styles/layout.css`；`docs/design/frontend-design.md §3.4` 与接口表。
- 助手：`TeachingReadToolProvider` / `FinanceReadToolProvider` 调用路径保持不变；`WorkbenchView.vue` 的 `handleGuideIntent` 需适配分页定位。
- 视觉约束：沿用 `ui-theme-baseline`（仅 `--el-*` 与组件 props，禁 `:deep()`/`!important`/裸色值）与 `agent-assistant-ui`。
