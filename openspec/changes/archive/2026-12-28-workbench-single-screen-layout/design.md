# Design

## Context

工作台现有 `WorkbenchView.vue` 是 `.wb-page`（`overflow-y:auto`）下的三段 `flex-shrink:0` 堆叠：指标区、双栏「今日课表 + 待办」、下部「本月排课 / 上月漏点」表格。后端 `WorkbenchService.monthLessons` / `missedLessons` 在 `LESSON_ORDER`（日期 ASC、时段开始 ASC、id ASC）排序后返回全部课次，前端 `el-table` 无高度上限、无分页。同时 `overview.todos` 返回全部 PENDING 未挂账退款且跨月不消失。

助手只读工具 `TeachingReadToolProvider.monthlyLessonSummary`、`TeachingReadToolProvider.missedLessons`、`FinanceReadToolProvider.workbenchOverview` 直接调用上述 Service 方法并依赖全量结果；`WorkbenchView.handleGuideIntent` 在 `todayLessons` / `monthData.lessons` / `missedData.lessons` 中查找 `.agent-guided-lesson[data-lesson-id]` 并执行 `scrollIntoView`。

视觉约束沿用 `ui-theme-baseline`（仅 `--el-*`、`!important`/`:deep()`/裸 hex 禁用）与 `agent-assistant-ui`（右下角唯一悬浮入口 + 抽屉）。后台列表页已确立 `.panel-fill` + `.table-scroll` + `el-table height="100%"` + 底部固定分页器（带 `background`）的既有模式。

## Goals / Non-Goals

**Goals:**
- 工作台页面外壳固定一屏，无页面级纵向滚动；滚动收口到今日课表、待办、月度列表三个内部容器。
- 月度列表数据按需分页获取，避免一次传输并渲染整月全部课次。
- 分页后「本月节奏」与助手 `daily` 引导保持原有正确性。
- 去除重复的漏点入口，压缩首屏纵向占用。

**Non-Goals:**
- 不改动 `GET /api/workbench/overview` 的 `todayLessons` / `todos` 返回口径与指标计算规则。
- 不改动课次 `operable` 的服务端判定与三种点课弹窗、转账确认弹窗逻辑。
- 不改动助手工具的区域权限、动作预览与确认语义，也不新增数据库表或 DDL。
- 不调整助手悬浮入口与抽屉承载方式。

## Decisions

### D1 外壳固定一屏 + 分区内滚

`wb-page` 改为 `flex:1; min-height:0; overflow:hidden`，三个区块高度分配：

| 区块 | 高度策略 | 内部滚动 |
|---|---|---|
| `wb-metrics` | `flex-shrink:0`；卡片内边距 `--el-card-padding:12px` 压缩高度 | 无 |
| `wb-main-grid` | `flex:0 1 auto; max-height:38%; min-height:160px` | `TodayLessonsPanel` 的 `.timeline-body`、`TodoPanel` 的 `.todo-body` 各 `flex:1; min-height:0; overflow-y:auto` |
| `wb-lower` | `flex:1 1 0; min-height:300px` | `lower-head`（Tab + 学科切换 + 节奏，一行内联） / `panel-foot` 固定，`el-table` 置于 `.table-scroll` 并设 `height="100%"` |

中部按内容收缩（今日仅 3 节时不留空），超过 38% 时内滚。首版曾用 `max-height:55%; min-height:220px` + `wb-lower min-height:240px`，在 900px 视口下中部吃满 55%、下部仅剩 240px，扣除头部与分页后表体不足 90px，实际只能看见 1 行；故压低中部上限、抬高下部保底，并把原独立 `subject-bar` 行的学科切换并入 `lower-head`，为表体再省约 52px。滚动容器须显式 `min-height:0` 才能在 flex 链中生效。

**替代方案**：整页压缩（无法容纳无界列表）、主区三 Tab（打开即看不到今日课表，违背 `workbench-overview`）→ 均否决。

### D2 后端分页 + Service 双重载

沿用项目既有 `page`（1 起）/ `size`（默认 20，1–100，校验与 `LessonService.page` 一致：`BizException.param`）与 `PageResult<T>(list,total,page,size)`：

- `GET /api/workbench/month-lessons` 与 `GET /api/workbench/missed-lessons` 增 `page`、`size` 参数，Controller 调用新增分页方法：`monthLessonsPage(...)` / `missedLessonsPage(...)`。
- 分页方法复用现有全量查询与 `LESSON_ORDER` 排序，仅在排序后做 `subList` 切片，遵循 `PageResult` 的 `total/page/size` 语义；同一查询的 `total` 为切片前条数。
- 现有 `monthLessons(teacherId, month, subjectId, includeDead)` 与 `missedLessons(teacherId, month)` 原样保留，供助手只读工具继续获取全量。
- 两个 VO（`WorkbenchLessonListVO` / `WorkbenchMissedVO`）**保留既有 `lessons` 字段名**（承载当前页数据）与 `total`，新增 `page`、`size`；`WorkbenchLessonListVO` 另增 `weeklyCounts`。保留原 4 参 / 3 参构造器供助手工具与既有测试使用。最小改动，避免重写全部契约消费方。前端 `src/types/workbench.ts` 与 `src/api/workbench.ts` 同步。

**替代方案**：前端切片（仍传全量数据，与用户选定后端分页不符）、新增 `/paged` 端点（双份契约、长期维护成本）→ 均否决。

**BREAKING**：接口未传 `page`/`size` 时默认返回第 1 页 20 条，调用方必须读 `total` 翻页；助手因走 Service 重载不受影响。

### D3 本月节奏按整月统计

`monthLessonsPage` 在切片前基于整月已排序课次按 `(day-1)/7` 分入 **5 个周桶**（1–7、8–14、15–21、22–28、29–31 日；修复现有 6 桶实现中第 6 桶永远为 0 的 bug），随响应返回 `weeklyCounts: int[5]`；前端 `rhythmBars` 直接使用该数组，不再从 `monthData.lessons` 计算。学科筛选时 `weeklyCounts` 随筛选后的整月结果更新，翻页时不变。

**替代方案**：前端只显示 `total` 并删柱图（损失信息）、单独节奏接口（多一次请求）→ 均否决。

### D4 助手 `daily` 引导按课次定位所在页

`handleGuideIntent` 的定位顺序改为：

1. 查 `todayLessons`；命中则直接高亮滚动。
2. 查 `missedData.lessons`；命中则切 `activeTab='missed'`、计算该课次在漏点全量中的页号并设置当前页，待列表渲染后高亮滚动。
3. 查本月整月范围：用 `lessonId` 在后端分页查询中定位（按 `lessonDate` + `slotStart` + `lessonId` 推算页号，或按 `lessonId` 请求目标页）；切 `activeTab='month'`、设置当前页与学科筛选为「全部学科」，待 `nextTick` 后高亮滚动。
4. 三处均不命中则维持现有 `ElMessage.info('该课次不在当前日期或列表中...')`。

引导期间保持 `guideRunning` 防重入，翻页请求完成后再执行 `querySelector` 与 `scrollIntoView`，避免竞态。所有引导仍只定位现有行，不改变按钮与权限。

### D5 漏点入口收敛

删除 `focus-card` 磁贴区与 `TodoPanel` 的 `missed-banner`；指标区保留「上月漏点（数量）」按钮，`wb-lower` 保留「上月漏点（数量）」Tab；`TodoPanel` 只展示未挂账退款条目与「已转账」操作。`goMissed()` 继续切换 `activeTab` 并定位 `tabsPanelRef`。两处数量均以 `overview.stats.missedCount` 为准（Tab 上的数量与漏点列表 `total` 一致）。

### D6 一并收口的既有问题

| 问题 | 证据 | 处理 |
|---|---|---|
| 本月节奏第 6 桶永远为 0 | `WorkbenchView.vue:115-124`（`ceil(31/7)=5`） | 见 D3，改为 5 桶且由后端给出 |
| 指标「待办」错绑 `stats.monthPendingCount`（本月待补点数），与待办清单的 `stats.todoCount`（未挂账退款笔数）不一致 | `WorkbenchView.vue:80,361` | `pendingCount` 取 `monthPendingCount` 供问候副文案；`todoCount` 取 `todoCount` 供指标与清单 |
| 一屏内滚后「处理今日课程」「上月漏点」滚动目标失效 | `WorkbenchView.vue:200-209` 滚 `scrollIntoView` | 改为滚动对应内部容器至顶部：今日面板 `todayPanelRef.querySelector('.timeline-body')`、下部 `tabsPanelRef` 固定可见无需整页滚动 |
| 重试按钮 `size="small"` 违反全站 default 口径 | `WorkbenchView.vue:357` | 去掉 `size="small"` |
| 月度列表加载失败静默吞错，易误判空列表 | `WorkbenchView.vue:149,164` | 增 `monthError` / `missedError` 与重试按钮 |
| `refreshAll()` 并行时 `loadMonthLessons` 读旧 `overview.month` | `WorkbenchView.vue:167-169` | `refreshAll()` 先 `await loadOverview()`，再并行加载月度和漏点 |
| `layout.css` 约 79 行工作台废弃样式 | `layout.css:499-577`（`.today-*` / `.todo-sec` / `.todo-item` / `.todo-ops` 等） | 删除死样式，保留仍在使用的 `.empty-line` |
| 入口删除后的无用 import | `ArrowRight` / `Collection` / `currentMonth` / `prevMonth` / `monthLabel` 等 | 同步清理，通过 `pnpm typecheck` 校验 |

## Risks / Trade-offs

- [分页导致助手引导目标不在当前页] → D4 按 `lessonId` 计算并自动翻页，且引导只定位已渲染行；需在工作台引导单测/浏览器实测覆盖「目标在第 2 页」。
- [VO 契约变更破坏旧测试与前端类型] → 同步更新 `WorkbenchApiTest`、`api-contract.md §14.2/14.3`、`frontend-design.md` 与前端类型；后端先部署、前端随后部署，灰度窗口内旧前端不传 `page`/`size` 仍可拿到第 1 页而非报错。
- [小屏高度过紧导致双栏都需内滚] → 中部 `min-height:160px` + `max-height:38%`、下部 `min-height:300px` 保证下部表格至少可见 3~5 行、指标与标题始终可见；接受小屏下双栏各自内滚。
- [排序不稳定造成翻页重复/遗漏] → 切片必须在 `LESSON_ORDER` 排序之后，且保持「日期 ASC、时段开始 ASC、id ASC」不变。
- [`overview.todos` 仍全量返回] → 待办条目极多时面板内滚较长；本次不做退款待办分页，避免扩大 `overview` 契约影响 `todoCount` 指标与助手概览工具。

## Migration Plan

1. 后端：新增分页方法、Service 双重载与 `weeklyCounts`，更新 VO/Controller 与 `WorkbenchApiTest`，`mvn test` 通过。
2. 文档与契约：同步 `docs/design/api-contract.md`、`backend-design.md`、`frontend-design.md`。
3. 前端：更新 `types/workbench.ts`、`api/workbench.ts`、工作台布局与各面板内滚、分页器、漏点入口收敛与引导定位；`pnpm test` / `pnpm typecheck` / `pnpm build` 通过。
4. 部署：先替换后端 jar 并重启，再替换前端 dist；无 DDL、无数据迁移。回滚按逆序恢复上一版前后端制品即可（Service 原方法未删除，助手无回滚风险）。

## Open Questions

无。
