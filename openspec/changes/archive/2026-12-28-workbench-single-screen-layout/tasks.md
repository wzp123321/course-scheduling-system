# Tasks

## 1. 后端分页与月度周统计

- [x] 1.1 `WorkbenchService` 新增 `monthLessonsPage(teacherId, month, subjectId, includeDead, page, size)` 与 `missedLessonsPage(teacherId, month, page, size)`：复用现有查询与 `LESSON_ORDER` 排序后切片，`page` 默认 1、`size` 默认 20 且按既有口径校验 `page≥1`、`1≤size≤100`；保留原无分页方法供助手工具调用。验证：新增 `WorkbenchApiTest.monthAndMissedLessonsPaginateAndWeeklyCountsCoverMonthEnd` 覆盖默认第一页、越界参数 40001、跨页无重复无遗漏
- [x] 1.2 `monthLessonsPage` 在切片前计算 `weeklyCounts`（5 个周桶：`(day-1)/7`，覆盖 1–31 日，修复原第 6 桶恒 0）；VO 保留既有 `lessons`/`total` 字段名并新增 `page`/`size`/`weeklyCounts`，保留原构造器供助手工具与旧测试使用。验证：`WorkbenchApiTest` 断言翻页时 `weeklyCounts` 与 `total` 不变、5 桶覆盖 29–31 日，助手工具整月汇总口径不变
- [x] 1.3 `WorkbenchController` 为 `/month-lessons` 与 `/missed-lessons` 增加 `page`/`size` 参数并调用分页方法；同步 `docs/design/api-contract.md §14.2/14.3` 与 `docs/design/backend-design.md §3.9`。验证：文档参数与响应字段和代码一致

## 2. 前端一屏布局与列表分页

- [x] 2.1 更新 `src/types/workbench.ts` 与 `src/api/workbench.ts`：`WorkbenchMonthQuery` / `WorkbenchMissedQuery` 增加 `page`/`size`，响应类型保留 `lessons`/`total` 并增加 `page`/`size` 与 `weeklyCounts`；同步 `docs/design/frontend-design.md §3.4` 与接口表。验证：`pnpm typecheck` 通过
- [x] 2.2 `WorkbenchView.vue` 加 `monthPage`/`missedPage`/`pageSize` 状态与 `el-pagination`（带 `background`），加载函数传分页参数；学科切换、页大小切换、补点刷新后按规则回第 1 页或回退至最后一页。验证：`workbenchLogic.spec.ts` 覆盖分页定位，前端单测 415 项通过
- [x] 2.3 `WorkbenchView.vue` 外壳改固定一屏（`.wb-page overflow:hidden`、指标区固定、中部 `flex:0 1 auto; max-height:38%; min-height:160px`、下部 `flex:1 1 0; min-height:300px`）；原独立 `subject-bar` 的学科切换并入 `lower-head`，`wb-metric-card` 内边距压到 12px；`TodayLessonsPanel` 的 `.timeline-body`、`TodoPanel` 的 `.todo-body`、下部 `.table-scroll` 内滚，`el-table height="100%"`，分页器固定底部；`rhythmBars` 改用 `weeklyCounts`。验证：构建通过；修正首版 `55%/220px` + `240px` 导致表体不足 90px 仅见 1 行的问题，待浏览器实测 900px / 768px 视口下表体可见行数
- [x] 2.4 `MonthLessonsPanel.vue` / `MissedLessonsPanel.vue` 消费分页响应 `data.lessons`，移除原有整页表格拉伸。验证：`pnpm typecheck` / `pnpm build` 通过，待浏览器实测行数

## 3. 既有问题一并收口

- [x] 3.1 修复「处理今日课程」「上月漏点」快捷入口在内滚布局下的滚动目标，去掉指标区重试按钮的 `size="small"`，`refreshAll()` 改为先 `await loadOverview()` 再并行加载月度与漏点，修正指标「待办」误绑 `monthPendingCount` 的问题。验证：`pnpm typecheck` 通过，待浏览器实测
- [x] 3.2 为月度列表与漏点列表增加加载失败态与重试入口，不再静默吞错展示为空列表；清理 `layout.css:499-577` 工作台死样式（保留 `.empty-line`）与删除入口后的无用 import。验证：`pnpm typecheck` / `pnpm test` / `pnpm build` 通过

## 4. 漏点入口收敛与助手引导定位

- [x] 4.1 移除 `WorkbenchView.vue` 的 `focus-card` 磁贴区与 `TodoPanel.vue` 的 `missed-banner`；指标区「上月漏点（数量）」按钮与下部「上月漏点（数量）」Tab 保留并统一取 `overview.stats.missedCount`。验证：`pnpm typecheck` 通过，待浏览器实测
- [x] 4.2 `handleGuideIntent` 适配分页：查今日 → 查上月漏点并定位所在页 → 查本月并定位所在页（切 Tab、设学科为全部、设置目标页、`nextTick` 后高亮滚动）；保持 `guideRunning` 防重入与三处均不命中时的失效提示。验证：`workbenchLogic.spec.ts` 覆盖「目标课次在第 2 页 / 最后一页 / 不在列表」，待浏览器实测

## 5. 集成与交付验证

- [x] 5.1 执行 `mvn clean test -Dtest=WorkbenchApiTest`（7/7 通过）与 `mvn package`；修复 `WorkbenchLessonListVO.weeklyCountsOf` 把 `LocalDate` 当 `String` 读导致运行期 `Unresolved compilation problem` 的问题
- [ ] 5.2 浏览器实测工作台加载态 / 失败重试 / 一屏内滚与翻页 / 900px 与 768px 视口 / 「处理今日课程」滚动（已部署线上） / 「上月漏点」Tab / 三种点课弹窗 / 转账确认弹窗 / 助手引导跨页定位与抽屉无回归
