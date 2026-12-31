# ui-experience-upgrade 详细设计（实现细节）

> 依据：`openspec/changes/ui-experience-upgrade/design.md`（决策 1–6）、`tasks.md`（1.1–6.2）、`specs/admin-home-charts/spec.md`。仅记录文件名、方法名、字段类型、JSON 契约、CSS 变量名与组件名；不重复设计理由。
> 后端根目录：`course-scheduling-server/src/main/java/com/css/`；前端根目录：`course-scheduling-web/src/`。

## 1 后端冻结契约

### 1.1 `POST /api/dashboard/trend`（决策 6 / tasks 5.1、5.2）

**请求（JSON body，必填字段）**

```json
{ "endMonth": "YYYY-MM" }
```

- `endMonth`：`String`，必填，正则 `^\d{4}-(0[1-9]|1[0-2])$`。
- 缺失 `endMonth` → 参数错误 `40001`；格式非法 → `40002`（`MonthUtil.parseMonth`，复用 `ErrorCode.DATE_FORMAT_INVALID`）；**不按服务器当前月兜底**，不依赖 `YearMonth.now()` / `DateTimeUtil.currentMonth()`。

**响应（200 `data`）**

```json
{
  "months": [
    { "month": "YYYY-MM", "scheduledLessons": 0, "completedLessons": 0, "actualIncome": 0 }
  ]
}
```

- `months`：`List<DashboardTrendMonthVO>`，**固定 6 条**，按 `endMonth.minusMonths(5)` … `endMonth` 升序排列。
- `month`：`String`（`YYYY-MM`）；`scheduledLessons`：`int`；`completedLessons`：`int`；`actualIncome`：`int`（单位：分）。
- 无课次/无收款单的月份三项数值为 `0`，仍占位输出；`code = 0`。

**落点与方法**

| 文件 | 新增/改动 |
|---|---|
| `dashboard/controller/DashboardController.java` | 在 `stats(...)` 旁新增 `@PostMapping("/trend")` 方法 `DashboardTrendVO trend(@RequestBody TrendMonthRequest request)`；教师 ID 取 JWT（与 `stats` 同源）；调用 `MonthUtil.parseMonth(request.endMonth())` 后转交 `DashboardService.trend(teacherId, endMonth)` |
| `dashboard/vo/TrendMonthRequest.java` | `public record TrendMonthRequest(String endMonth) {}` |
| `dashboard/vo/DashboardTrendVO.java` | `public record DashboardTrendVO(List<DashboardTrendMonthVO> months) {}` |
| `dashboard/vo/DashboardTrendMonthVO.java` | `public record DashboardTrendMonthVO(String month, int scheduledLessons, int completedLessons, int actualIncome) {}` |
| `dashboard/service/DashboardService.java` | 新增 `public DashboardTrendVO trend(Long teacherId, YearMonth endMonth)`：计算 `startMonth = endMonth.minusMonths(5)`、`startDay = startMonth.atDay(1)`、`endDay = endMonth.atEndOfMonth()`；传入 `LessonQuery.LIVE`、`LessonQuery.TAUGHT`、`BillStatus.PAID.getCode()` 调用 mapper；按 6 个月升序键填充聚合行，缺月补 0，复用既有 `toInt(long)` 收敛为 `int` |
| `dashboard/mapper/DashboardMapper.java` | 新增 `@Select` 方法 `List<DashboardTrendAggregateRow> selectTrendAggregate(@Param("teacherId") Long teacherId, @Param("startMonth") String startMonth, @Param("endMonth") String endMonth, @Param("startDay") LocalDate startDay, @Param("endDay") LocalDate endDay, @Param("liveStatuses") List<String> liveStatuses, @Param("taughtStatuses") List<String> taughtStatuses, @Param("paidStatus") String paidStatus)`；返回行类型 `DashboardTrendAggregateRow(String month, long scheduledLessons, long completedLessons, long actualIncome)` |

**Mapper 聚合 SQL（单条 SQL 一次查出 6 个月，按教师归属 + 月份区间；禁止逐月循环分页）**

```sql
SELECT month,
       SUM(scheduled) AS scheduledLessons,
       SUM(completed) AS completedLessons,
       SUM(income)    AS actualIncome
FROM (
  SELECT belong_month AS month,
         CASE WHEN status IN <foreach liveStatuses> THEN 1 ELSE 0 END AS scheduled,
         CASE WHEN status IN <foreach taughtStatuses> THEN 1 ELSE 0 END AS completed,
         0 AS income
  FROM css_lesson
  WHERE teacher_id = #{teacherId}
    AND belong_month BETWEEN #{startMonth} AND #{endMonth}
    AND status IN <foreach liveStatuses>
  UNION ALL
  SELECT DATE_FORMAT(paid_date, '%Y-%m') AS month,
         0, 0, COALESCE(total_amount, 0) AS income
  FROM css_bill
  WHERE teacher_id = #{teacherId}
    AND status = #{paidStatus}
    AND paid_date BETWEEN #{startDay} AND #{endDay}
) t
GROUP BY month
```

- 状态集合只由 `DashboardService` 从 `LessonQuery.LIVE`、`LessonQuery.TAUGHT` 与 `BillStatus.PAID.getCode()` 传入，Mapper 不硬编码状态字面量。
- 前端契约：`types/dashboard.ts` 新增 `DashboardTrendVO { months: DashboardTrendMonthVO[] }` 与 `DashboardTrendMonthVO { month: string; scheduledLessons: number; completedLessons: number; actualIncome: number }`；`api/dashboard.ts` 新增 `getDashboardTrend(endMonth: string): Promise<DashboardTrendVO>` → `request.post<DashboardTrendVO>('/dashboard/trend', { endMonth })`。

### 1.2 `meta_json.clarification.selectionMode`（决策 3 / tasks 6.1、6.2）

- `agent/context/AgentClarificationMetaCodec.java`：
  - 常量 `public static final String F_SELECTION_MODE = "selectionMode"`；`MODE_SINGLE = "SINGLE"`；`MODE_MULTIPLE = "MULTIPLE"`。
  - 新增 `public static String selectionModeOf(ClarifyCandidateBlock block, Map<String, ?> toolArguments)`：按来源只读工具的批量参数特征判断（工具入参含集合/批量字段如 `studentIds` / `ids` / 多个查询对象 → `MULTIPLE`，否则 `SINGLE`；无法判定返回 `null`）。
  - 新增重载 `writeLifecycle(ObjectNode clarification, LocalDateTime createdAt, Integer turnIndex, String topicGroup, String selectionMode)`：委托既有四参方法后，当 `selectionMode` 非空时 `clarification.put(F_SELECTION_MODE, selectionMode)`；为空写 `putNull` 或不写（可选字段）。
- `agent/runtime/AgentRunLoop.java#completeText(AgentRunContext, String)`：在 `writeLifecycle(...)` 写点追加 `selectionMode` 计算与写入（`block.put(AgentClarificationMetaCodec.F_SELECTION_MODE, ...)`），位于 `candidates` 数组写入之前；`privacyMetaPolicy.apply(meta, ...)` 调用位置不变。
- `agent/context/AgentClarificationLoader.java#parse(String)`：签名与六步校验不变；不要求 `selectionMode`，保留未知字段忽略语义，旧 `meta_json` 向后兼容；`AgentClarificationContext.toBlock()` 输出结构不变（不把 `selectionMode` 送入模型提示）。
- 前端 `types/agent.ts`：`AgentMessageVO.meta` 增加 `AgentClarificationMeta` 结构声明（`sourceTool: string; queryFingerprint?: string; createdAt?: string; turnIndex?: number; topicGroup?: string; selectionMode?: 'SINGLE' | 'MULTIPLE'; candidates: Array<{ type: string; id: number; label: string; hint?: string | null }>`）；`components/agent/AgentMessageList.vue` 从 `message.meta.clarification` 读取并传给候选卡组件。

## 2 前端逐文件改动清单（tasks 1.1–6.2）

### 1. 默认头像（决策 1）

| task | 文件 | 改动 |
|---|---|---|
| 1.1 | 新增 `components/RoleAvatar.vue` | props：`role: 'TEACHER' \| 'STUDENT'`（必填）、`size?: number`（默认 24）、`name?: string`（仅 `aria-label`）；`<el-avatar :size="size">` + `<el-icon>`，教师 `UserFilled`（背景 `var(--el-color-primary-light-8)`、图标 `var(--el-color-primary)`），学生 `Avatar`（背景 `var(--el-color-primary)`、图标 `var(--el-color-white)`） |
| 1.1 | `components/AccountMenu.vue` | `.u-avatar` 首字节点替换为 `<RoleAvatar role="TEACHER" :size="24" :name="auth.displayName" />`；`stores/auth.ts#avatarChar` 保留不动 |
| 1.1 | `styles/layout.css`、 `layouts/WorkbenchLayout.vue` | `.u-avatar`（约 243 行）尺寸变量化，`.wbv-side-bottom :deep(.hd-user .u-avatar)`（约 268 行）保持 30px 且仅覆写尺寸，避免覆盖 `el-avatar` 背景色 |
| 1.2 | `views/workbench/components/TodayLessonsPanel.vue`（`.tl-avatar`）、`MonthLessonsPanel.vue`（`.ml-avatar`）、`StudentsDirectory.vue`（`.sd-avatar`）、`views/workbench/WorkbenchView.vue`（`.wbv-bill-avatar`） | 学生首字 `<span>` 全部替换为 `<RoleAvatar role="STUDENT" :size="24" />`；`studentName` 为空时姓名文本显示占位符，头像仍渲染；同步更新相关 `views/workbench/__tests__/*.spec.ts` 选择器 |
| 1.3 | `views/admin/StudentsView.vue` | `label="姓名"` 列（约 524–528 行）姓名文本前加入 `<RoleAvatar role="STUDENT" :size="24" />`，`min-width` 100 → 130 |

### 2. 教师助手面板拖拽（决策 2）

| task | 文件 | 改动 |
|---|---|---|
| 2.1 | `components/agent/AgentDrawer.vue` | 新增 `dragOffset = ref({ x: 0, y: 0 })`、`dragStart = ref<{ pointerId, startX, startY, originX, originY } \| null>(null)`、`drawerPanelRef`；`.agent-head-brand` 内新增 `.agent-head-drag-handle` 与 `pointerdown`/`pointermove`/`pointerup`/`pointercancel` 处理（`setPointerCapture`）；排除 `.agent-head-actions` 操作按钮区域；`clampOffset(dx, dy)` 按视口宽高校验 `.agent-shell` / 抽屉面板矩形边界（保留 ≥16px 可见边距）；`.agent-shell` 绑定 `transform: translate(dx, dy)` |
| 2.2 | `components/agent/AgentDrawer.vue` | 标题栏新增「复位右侧」按钮调用 `resetDrawerOffset()`（置 `{ x: 0, y: 0 }`）；`onMounted` 注册 `window.resize` 监听调用 `clampOffset`，`onBeforeUnmount` 移除；拖拽只改本地偏移 ref，不触碰 `stores/agent.ts`、SSE 运行与动作卡状态 |
| 2.3 | 新增 `components/agent/__tests__/AgentDrawer.drag.spec.ts` | 单元测试覆盖越界钳制、复位右侧、resize 钳制、运行中对话与待确认动作状态不被中断 |

### 3. 工作台字号提升（决策 5）

| task | 文件 | 改动 |
|---|---|---|
| 3.1 | `layouts/WorkbenchLayout.vue` | `.wbv-shell` 新增 `--wbv-font-xs: 12px; --wbv-font-sm: 13px; --wbv-font-base: 14px; --wbv-font-lg: 15px;` |
| 3.1 | `views/workbench/WorkbenchView.vue`、`layouts/WorkbenchLayout.vue`、`views/workbench/components/**` | 10px / 11px 声明全部替换为 `var(--wbv-font-xs)`（12px 下限）；正文 12px 替换为 `var(--wbv-font-sm)` 或 `var(--wbv-font-base)`（14px 基准）；静态检查工作范围内无 `10px`/`11px` |
| 3.2 | `layouts/WorkbenchLayout.vue`、`views/workbench/WorkbenchView.vue`、`views/workbench/components/**` | 216px 侧栏（`.wbv-side` / `grid-template-columns: 216px minmax(0, 1fr)`）与密集课次卡片调整 `padding`、`line-height`、`min-width`，防止换行裁切与按钮重叠 |

### 4. 浅色与深色主题切换（决策 4）

| task | 文件 | 改动 |
|---|---|---|
| 4.1 | 新增 `stores/theme.ts` | `useThemeStore`（Pinia）：`theme: 'light' \| 'dark'`，`STORAGE_KEY = 'css-ui-theme'`，`applyTheme(): void`（`document.documentElement.classList.toggle('dark', this.theme === 'dark')`）、`setTheme(mode)`、`toggle()`；写 `localStorage` |
| 4.1 | `main.ts` | 在 `element-plus/dist/index.css` 之后引入 `element-plus/theme-chalk/dark/css-vars.css`；`app.use(pinia)` 后、`app.mount('#app')` 前执行 `useThemeStore(pinia).applyTheme()` |
| 4.2 | `styles/variables.css` | 保留 `:root` 中既有 `--el-*`（`--el-color-primary` 及 `-light-3/5/7/8/9/-dark-2`、`--el-text-color-primary/regular/secondary/placeholder`、`--el-border-color`/`-light`/`-lighter`、`--el-fill-color-light`、`--el-bg-color-page`、`--el-font-size-base`、`--el-color-success/warning/danger` 及其阶梯）与 `--css-*`（`--css-sidebar-width`、`--css-sidebar-bg`、`--css-sidebar-text`、`--css-sidebar-group`、`--css-sidebar-hover`、`--css-header-height`、`--css-page-max-width`、`--css-page-bg`、`--css-panel-border`、`--css-divider-inner`、`--css-table-head-bg`、`--css-table-row-hover`）；新增 `html.dark` 块覆写上述两组变量及 `--el-bg-color`、`--el-fill-color-blank`、`--el-color-white` |
| 4.2 | `layouts/WorkbenchLayout.vue` | `.wbv-shell` 现有 `--wbv-bg`、`--wbv-panel`、`--wbv-line`、`--wbv-line-soft`、`--wbv-text`、`--wbv-text-2`、`--wbv-text-3`、`--wbv-side-active`、`--wbv-side-active-text` + `--wbv-font-*`；新增 `html.dark .wbv-shell` 覆写全部 `--wbv-*` |
| 4.2 | `components/AppSwitcher.vue`、`layouts/WorkbenchLayout.vue`、`views/workbench/**` | 清理裸 hex：`AppSwitcher.vue` 114/120/130/133/134 行与 `WorkbenchLayout.vue` 152/173/174/220 行等替换为 `var(--el-*)` / `var(--wbv-*)`；全局 grep 组件样式无裸 hex |
| 4.3 | `components/AccountMenu.vue` | 下拉新增 `<el-dropdown-item command="theme">` 切换深浅色；`onCommand` 分支 `'theme'` 调用 `useThemeStore().toggle()`；不重建页面/组件、不清空 `agent` store |
| 4.4 | `views/admin/DashboardView.vue` | 图表配色由 `getComputedStyle(document.documentElement).getPropertyValue('--el-color-primary' / '--el-color-success' / '--el-color-warning' / '--el-text-color-regular' / '--el-border-color-lighter')` 派生；`watch(themeStore.theme)` 调用各 ECharts 实例 `setOption` 更新配色（或 dispose + init 重建） |

### 5. 管理后台首页与趋势图表（决策 6）

| task | 文件 | 改动 |
|---|---|---|
| 5.1 | 后端 5 个文件 | 见 §1.1（`DashboardController`、`DashboardService`、`DashboardMapper`、VO ×3） |
| 5.2 | `types/dashboard.ts`、`api/dashboard.ts` | 见 §1.1 前端契约；新增 `DashboardTrendVO`、`DashboardTrendMonthVO`、`getDashboardTrend` |
| 5.3 | `package.json` | 新增依赖 `echarts` |
| 5.3 | `views/admin/DashboardView.vue` | 按需引入：`echarts/core`（`* as echarts`）、`echarts/charts`（`LineChart`, `BarChart`, `PieChart`）、`echarts/components`（`GridComponent`, `TooltipComponent`, `LegendComponent`）、`echarts/renderers`（`CanvasRenderer`），`echarts.use([...])`；移除手写 `.bar-row`/`.bar-track`/`.bar-fill` CSS 条形图；新增 4 个容器 ref（`lessonsTrendRef`、`incomeTrendRef`、`statusPieRef`、`studentRankRef`）与 `initCharts()` / `updateCharts()` / `disposeCharts()`；`fetchData()` 并行 `getDashboardStats(month)`、`getDashboardTrend(month)`、`fetchMonthLessons(month)`，以 `seq` 防止旧响应覆盖；空态 `hasChartData` 展示可读文案不画 0 值图；失败态清空图表并显示失败说明 + 重试按钮；保留 4 个 `StatCard` 与最近课次表 |
| 5.4 | `layouts/AdminLayout.vue`、`views/admin/DashboardView.vue` | 菜单项 `label: '统计看板'` → `'首页'`（路径仍 `/admin/analytics`），页内标题改「首页」；`router/routes.ts` 中 `/` 与 `/admin` 已重定向至 `/admin/analytics`，保持不变；月份变更时四项指标、4 张图表与最近课次按同一 `month` 同步刷新 |

### 6. 助手结构化候选选择卡（决策 3）

| task | 文件 | 改动 |
|---|---|---|
| 6.1 | 后端 3 个文件 | 见 §1.2（`AgentClarificationMetaCodec`、`AgentRunLoop`、`AgentClarificationLoader`）；单测 `src/test/java/com/css/agent/context/AgentClarificationLoaderTest.java` 增补含/不含 `selectionMode` 两类元数据用例 |
| 6.2 | `types/agent.ts`、`components/agent/AgentMessageList.vue` | 解析 `meta.clarification`（校验 `candidates` 为数组、`selectionMode` 默认 `SINGLE`、`createdAt` 解析过期态），向新组件传 `clarification` 并监听提交事件 |
| 6.2 | 新增 `components/agent/AgentClarificationCard.vue` | props：`clarification: AgentClarificationMeta`、`expired: boolean`；`selectionMode === 'MULTIPLE'` 用 `el-checkbox-group`，否则 `el-radio-group`；选中集合为空时提交按钮 `disabled`；展示过期提示与失败提示；文案「仅用于澄清，不执行操作」；emit `submit` 携带 `{ ids: number[], labels: string[] }` |
| 6.2 | `components/agent/AgentDrawer.vue`、`stores/agent.ts` | `AgentDrawer` 接收 `clarification-submit` 后拼结构化追问文本（候选 ID + 标签）调用既有 `agent.sendMessage(text)` → `POST /api/agent/runs`，不新增写操作 API；新增 `components/agent/__tests__/AgentClarificationCard.spec.ts` 并扩展 `AgentMessageList.spec.ts`（单选、多选、过期三类场景） |
