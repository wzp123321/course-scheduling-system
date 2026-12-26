# 详设 · workbench-view-tabs

> 决策与边界见 `openspec/changes/workbench-view-tabs/design.md`（本文只引用章节号，不复制背景）；需求见同 change 的 `specs/workbench-overview/spec.md` 与 `tasks.md`。

## 1. 屏型与固定骨架

- 屏型：数据看板（`dashboard`），沿用 `ts-frontend-design/references/recipes/dashboard.md` §1 骨架。
- 配方路径：`C:/Users/wanzh/.workbuddy/skills/ts-frontend-design/references/recipes/dashboard.md`
- 设计系统：`C:/Users/wanzh/.workbuddy/skills/ts-frontend-design/references/design-systems/element-plus/DESIGN.md`（`--el-*` 为唯一值源）
- 固定骨架：应用壳 `WorkbenchLayout`（已有，不动）→ 视图菜单（`el-tabs`，承担业务页签角色）→ 指标行（`el-card` + `el-statistic`，仅今日视图）→ 次区（今日课表 / 月度 `el-table`）→ 明细区（待处理侧栏，仅今日视图）。不新增页面级标题区，不加 eyebrow、装饰卡、渐变或手写 SVG。
- 视觉验收清单：`dashboard.md` §7 自检 + `DESIGN.md` §4 反 AI 味清单 + §7 样式边界 + 五态（loading / empty / error / populated / edge，错误不显示为 0）。

## 2. 文件级改动表

| 文件 | 改动 | 对应 tasks |
|---|---|---|
| `course-scheduling-web/src/views/workbench/WorkbenchView.vue` | 视图状态切换、按需加载、角标、模板重排、样式清理、助手引导联动 | 1.1–1.3、2.1–2.2、3.1–3.2 |
| `course-scheduling-web/src/views/workbench/components/TodoPanel.vue` | 待办默认前 3 条 + 展开更多 | 1.2、2.2 |
| `course-scheduling-web/src/views/workbench/__tests__/WorkbenchView.spec.ts`（新建） | 视图切换、角标、按需加载、助手引导定位测试 | 1.4、2.3、3.3 |
| `course-scheduling-web/src/views/workbench/__tests__/TodoPanel.spec.ts`（新建） | 待办前 3 条与展开测试 | 1.4 |
| `docs/design/frontend-design.md` §3.4 | 工作台呈现口径同步为三视图菜单切换 | 4.1 |

不动：`WorkbenchLayout.vue`、`TodayLessonsPanel.vue`、`MonthLessonsPanel.vue`、`MissedLessonsPanel.vue`、后端与 `openspec/specs/` 主规格。

## 3. `WorkbenchView.vue` 精确锚点

### 3.1 状态与计算属性

| 锚点（现有行号） | 改动 |
|---|---|
| `activeTab`（L55）、`tabsPanelRef`（L56）、`missedTabLabel`（L106）、`rhythmBars`（L114–124） | 删除 |
| `todayPanelRef`（L57） | 保留，作为今日课表滚动定位锚点 |
| `stats` / `todayLessons` / `todoCount` / `todoCountNumber` / `missedCount` / `todayDone` / `todayProgress`（L77–88） | 保留，口径不变 |
| 新增 `type ViewKey = 'today' \| 'month' \| 'missed'` | `activeView = ref<ViewKey>('today')`；`loadedViews = ref<Set<ViewKey>>(new Set())` |
| 新增角标 computed | `todayOperableCount = computed(() => todayLessons.value.filter((l) => l.operable).length)`；`monthTotalBadge = computed<string \| number>(() => monthData.value?.total ?? '—')`；`missedTotalBadge = computed<string \| number>(() => missedData.value?.total ?? stats.value?.missedCount ?? 0)` |
| `pendingCount` / `greeting` / `heroDate` / `heroSub` / `transferHint` | 保留；`heroSub` 用于指标卡副文案，不新增标题 |

### 3.2 加载与操作函数

| 锚点（现有行号） | 改动 |
|---|---|
| `loadOverview`（L126）、`loadMonthLessons`（L139）、`loadMissedLessons`（L156） | 保留请求与错误态处理；月度/漏点加载成功时 `loadedViews.value.add('month' \| 'missed')`（触发响应式，用 `new Set(loadedViews.value)` 赋值） |
| `refreshAll`（L167） | 改为 `loadOverview()` + 仅对 `loadedViews` 中的视图调用对应加载函数，统一 `Promise.allSettled` |
| `onMounted`（L230） | 仅 `await subjectsStore.loadEnabled()` + `await loadOverview()`；删除 `Promise.all([loadMonthLessons(), loadMissedLessons()])` |
| 新增 `watch(activeView)` | `view === 'month'` 且未加载 → `loadMonthLessons()`；`view === 'missed'` 且未加载 → `loadMissedLessons()` |
| `goMissed`（L200） | 改为 `activeView.value = 'missed'`，删除 `nextTick` 与 `scrollIntoView` |
| `scrollToToday`（L206） | 保留；主操作点击时若 `activeView !== 'today'` 先切回，再 `nextTick` + `todayPanelRef.scrollIntoView` |
| `onActionChanged`（L191）、`onSubjectChange`（L195）、`onTransferConfirm`（L211） | 复用现有逻辑，成功后走 `refreshAll()`；转账 `ApiError.code === 42205` 分支保留 |

### 3.3 助手引导联动

| 锚点（现有行号） | 改动 |
|---|---|
| `ensureWorkbenchDataLoaded`（L271） | 改为按 `intent` 所需视图补齐：默认仅确保 `overview`；由 `handleGuideIntent` 按日期按需调 `loadMonthLessons()` / `loadMissedLessons()`，并同步写入 `loadedViews` |
| `handleGuideIntent`（L276） | 判定 `inToday / inMonth / inMissed` 后设置 `activeView.value = inToday ? 'today' : inMonth ? 'month' : 'missed'`；`await nextTick()` 后定位 |
| 定位选择器（L317–322） | `today` 用 `.agent-guided-lesson[data-lesson-id="${lessonId}"]`；`month` / `missed` 用 `.agent-guided-lesson`（`MonthLessonsPanel` / `MissedLessonsPanel` 的 `rowClassName` 仅给目标行加该类，表格行无 `data-lesson-id`，故按唯一类定位）；不再依赖 `tabsPanelRef` |
| 上下文登记 `watch`（L246）、`clearGuideQuery`（L265）、`watch(() => route.query)`（L329） | 保持不变；`routeName` 仍为 `workbench-home` |

### 3.4 模板与样式

- 模板结构：

```text
<el-tabs v-model="activeView" class="wb-view-tabs" lazy>
  <el-tab-pane name="today">
    <template #label>今日 <span class="num">{{ todayOperableCount }}</span></template>
    <template v-if="activeView === 'today'">
      <section class="wb-metrics">...指标行 + 主操作按钮...</section>
      <div ref="todayPanelRef" class="wb-grid wb-main-grid">
        <TodayLessonsPanel ... />
        <div class="wb-side-stack"><TodoPanel ... /></div>
      </div>
    </template>
  </el-tab-pane>
  <el-tab-pane name="month">
    <template #label>本月排课 <span class="num">{{ monthTotalBadge }}</span></template>
    <MonthLessonsPanel v-if="activeView === 'month'" ... />
  </el-tab-pane>
  <el-tab-pane name="missed">
    <template #label>上月漏点 <span class="num">{{ missedTotalBadge }}</span></template>
    <MissedLessonsPanel v-if="activeView === 'missed'" ... />
  </el-tab-pane>
</el-tabs>
```

- 模板删除：`.focus-card` 区块（L383–406）、`.lower-head` + `.lower-tabs` + `.rhythm`（L420–450）、`el-button` 的「上月漏点」快捷入口（L351）。指标区操作保留「处理今日课程」（唯一 `type="primary"`）与「排课」。
- `<style scoped>` 删除：`.focus-*`、`.tile-*`、`.wb-lower`、`.lower-head`、`.lower-tabs*`、`.tab-badge`、`.rhythm*`；新增 `.wb-view-tabs` 仅做外边距布局，不写颜色/字号/圆角覆盖 `el-tabs` 内部，不写 `:deep()`、裸 hex、`!important`。
- 事实校正：`TodayLessonsPanel.vue` 现有实现为平铺时间轴，不含 `el-collapse`「已处理」折叠；以代码为准，`design.md` D4 中该表述在文档同步时改为「保留四个面板组件既有行为」。

## 4. `TodoPanel.vue` 精确锚点

- 新增 `const VISIBLE_LIMIT = 3`、`const expanded = ref(false)`、`const visibleTodos = computed(() => expanded.value ? props.todos : props.todos.slice(0, VISIBLE_LIMIT))`、`const hiddenCount = computed(() => Math.max(0, props.todos.length - VISIBLE_LIMIT))`。
- 模板 `v-for="todo in todos"`（约 L45）改为 `v-for="todo in visibleTodos"`；列表末尾在 `hiddenCount > 0` 时渲染 `<el-button link type="primary" @click="expanded = !expanded">{{ expanded ? '收起' : \`还有 ${hiddenCount} 项\` }}</el-button>`。
- `.todo-total` 与 `.todo-count` 仍显示 `todos.length` 全量，不随折叠变化；`open-missed` 与 `transfer` emit 不变。

## 5. 测试与验收锚点

- 单测框架：Vitest（项目现有 `*.spec.ts`）；当前 `src/views/workbench/__tests__/` 仅有 `workbenchLogic.spec.ts`，新建两个 spec 文件。
- 用例覆盖：默认「今日」、切「本月排课」/「上月漏点」、角标数值、按需加载次数、操作后刷新、待办 3 条截断与展开、助手 `LESSON_DAILY` 切视图及定位、`route.query` 清理。
- 打包门：`pnpm test`、`pnpm typecheck`、`pnpm build`（均以退出码 0 为准，仅在开发完成后统一执行）。
- 运行时实测门（浏览器）：1440×900 与 390×844 逐视图切换、按需加载请求数、补点、转账、助手引导定位、五态取证、截图路径与无 console error / 无横向溢出。
