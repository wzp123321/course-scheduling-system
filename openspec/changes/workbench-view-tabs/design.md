# Design

## Context

`WorkbenchView.vue` 当前纵向堆叠指标区、今日课表时间轴、待处理聚焦磁贴、待办列表、本月排课/上月漏点切换与本月节奏柱状图；`workbench-overview` 与 `ui-theme-baseline` 已生效，后端提供端点 45–47 且 `operable` 由 `WorkbenchService` 按东八区今天与本月/上月规则判定。前端 `WorkbenchLayout.vue`、`AppSwitcher`、`AgentLauncher` / `AgentDrawer` 与四个工作台面板组件均已稳定。

## Goals / Non-Goals

**Goals:**

- 以视图切换替代纵向堆叠，使一屏只承载一个主题，不新增工作台子路由。
- 复用现有四个面板组件与三个课次办理弹窗，保持行为与操作记录口径不变。
- 顺带收敛违反 `ui-theme-baseline` 的手写标签页与手写柱状图。

**Non-Goals:**

- 不改后端接口、课次状态机、操作记录与助手协议。
- 不改 `WorkbenchLayout.vue` 外壳、顶栏导航与右下角助手入口位置。
- 不新增待办独立视图，不引入建档、排课写入、账务或看板能力。

## Decisions

### D1 顶部 `el-tabs` 视图菜单，不加侧栏菜单

「今日」「本月排课」「上月漏点」三视图放在工作台内容区顶部，用 `el-tabs` + `el-tab-pane` 承载，角标通过 `#label` 插槽以纯文本数字呈现。

- 理由：顶栏已有 `AppSwitcher` 做「工作台 / 管理后台」区级切换，再加左侧菜单会形成两级导航；3 个视图不值得占 208px 侧栏宽度。用 `el-tabs` 直接消除现有手写 `<button role="tab">` 与 `ui-theme-baseline` 的冲突。
- 替代：左侧 `el-menu` —— 否决，导航层级冗余且压缩内容宽度；抽屉承载月度列表 —— 否决，切视图时无法直接看到月度表格全宽。

### D2 视图内 `v-if` 渲染，指标行仅归「今日」

`activeView: 'today' | 'month' | 'missed'` 默认 `'today'`，当前原 `activeTab: 'month' | 'missed'` 不再需要；`el-tab-pane` 内容按当前视图渲染，今日指标行、今日课表与待处理侧栏只在「今日」视图内出现。

- 理由：指标为今日口径，若固定在菜单外，切到月度视图会造成口径错配。
- 替代：指标行常驻顶栏 —— 否决，同上。

### D3 菜单角标口径与按需加载

| 菜单项 | 角标来源 | 首次加载时机 |
|---|---|---|
| 今日 | 今日课表中 `operable` 的课次数 | 进页即拉 `/workbench/overview` |
| 本月排课 | `monthData.total`（未加载时可用 `stats.monthPendingCount` 之外的真实总数兜底，缺失显示 `—`） | 首次切到该视图 |
| 上月漏点 | `missedData.total`，未加载时用 `overview.stats.missedCount` | 首次切到该视图 |

用 `loadedViews` 记录已加载视图，`watch(activeView)` 首次进入时拉取；办理成功或转账后按 `loadedViews` 重新拉取并刷新 `overview`，保证角标一致。

- 理由：避免进页即发 3 个请求；漏点数已由 `overview.stats.missedCount` 给出，菜单首屏即可显示。
- 替代：切视图每次都重拉 —— 否决，来回切换产生无谓请求。

### D4 移除重复块与手写绘制

删除 `.focus-card` 双磁贴（上月漏点与待办数量已由菜单角标与待办列表表达）、`.rhythm` 柱状图与 `rhythmBars` computed（月度节奏非 PRD 要求的手写绘制）。保留四个面板组件既有行为。

### D5 助手 `LESSON_DAILY` 联动

`handleGuideIntent` 保持参数校验与 `getLesson` 存在性校验，数据准备阶段按目标日期补齐所需列表（今日由 `overview`、本月由 `month-lessons`、上月由 `missed-lessons`），判断 `inToday / inMonth / inMissed` 后设置 `activeView` 为对应视图，`await nextTick()` 再按 `.agent-guided-lesson[data-lesson-id="..."]` 滚动定位；不自动打开弹窗，最后清除引导查询参数。补加载的视图同步记入 `loadedViews`。

- 理由：原实现只查 `todayPanelRef` 与 `tabsPanelRef`，切视图后必须显式先选视图才能定位到行。
- 上下文登记仍为 `routeName: 'workbench-home'`，不下发视图状态，助手协议与后端均不变。

### D6 样式收敛

`el-tabs` 外观由主题变量驱动，不写 `:deep()`、`!important`、裸 hex 或新建 token；删除 `.focus-*`、`.tile-*`、`.lower-*`、`.rhythm-*` 等废弃样式，保留指标区、主网格与侧栏叠放样式。主操作仍只有「处理今日课程」一个 `type="primary"` 按钮。

## Risks / Trade-offs

- [按需加载与助手引导的加载时机交叉] → 引导补加载的列表同步写 `loadedViews`，切到该视图时不重复请求；操作刷新按 `loadedViews` 统一重载。
- [切换视图丢失滚动位置] → 每个视图独立滚动由 `.wb-page` 容器承担，切视图时回到内容顶部；教师切换后再滚动定位由助手引导逻辑显式处理。
- [菜单角标在月度列表未加载时与总数口径不一致] → 上月漏点用 `overview.stats.missedCount` 兜底；本月排课未加载角标显示 `—`，加载后替换为 `monthData.total`，不显示猜测值。
- [删除 `.focus-card` 与节奏图后信息减少] → 两者与菜单角标、待办面板重复或非需求项；若后续需要月度节奏，另立 change 并按组件化方式实现。

## Migration Plan

1. 调整 `WorkbenchView.vue`：引入 `activeView` / `loadedViews`，替换 `activeTab` 与 `goMissed` / `scrollToToday` 的视图联动，接入 `el-tabs`。
2. 移除 `.focus-card`、`.rhythm` 与对应样式和 computed；保留四个面板组件与弹窗调用不变。
3. 更新 `handleGuideIntent` 的视图切换与定位逻辑。
4. 同步 `docs/design/frontend-design.md` §3.4 工作台呈现描述。
5. 更新工作台相关单元测试并运行 `pnpm test`、`pnpm typecheck`、`pnpm build`，在浏览器逐视图核对加载、切换、补点、转账与助手引导。

回滚：纯前端视图层改动，无后端与数据迁移；`git revert` 对应提交即可恢复。
