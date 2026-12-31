# Design

## Context

- 一期已完成并落码（未提交）：`variables.css` 已有 `--css-*` Token 命名空间、字阶六档、语义色、侧栏 `#1f2430`；`layout.css` 有卡片圆角/阴影；工作台与后台侧栏已统一深色。
- 定稿视觉稿：`mockup_dark.html`（工作台动效版）、`mockup_admin_dark.html`（管理端列表稿，位于 WorkBuddy 工作区 `D:/application/work-buddy/datacache/2026-12-31-08-58-43/`），已逐张确认。
- 技术栈：Vue3 + TS + Element Plus（无暗色主题包引入需求，EP 内置 `html.dark` 变量集）。
- 约束：不引第三方动效库与图表库；不改业务接口与数据模型；资金状态色语义不变。

## Goals / Non-Goals

**Goals:**
- 全站深色驾驶舱统一（工作台 + 管理后台同一氛围）
- Element Plus 全组件暗色适配（含浮层）
- 工作台驾驶舱首屏（KPI 数字滚动 / 时间轴 / 待办三层分组 / 纯 CSS 图表）
- 动效系统（CSS only）+ `prefers-reduced-motion` 降级
- 列表页科技化元素（KPI 条 / chip / 行扫光 / 流光进度条 / 状态 pill）

**Non-Goals:**
- 不做浅色主题的完整重设计（Token 预留切换，只保证可回退）
- 不做移动端
- 不改任何统计口径、接口契约、业务规则

## Decisions

1. **暗色基座用 EP 内置 `html.dark` + 项目级 CSS 变量覆盖**，不引入额外主题包。入口在 `main.ts` 初始化时给 `document.documentElement` 加 `dark` class；项目深色 Token 定义在 `variables.css` 的 `html.dark` 块，覆盖 EP 的 `--el-*` 变量。浅色 Token 保留原值，切换 = 移除 class（Token 预留能力，本期不暴露入口）。
2. **动效统一收口在 `styles/motion.css`**：入场 stagger（`.m-in` + `animation-delay` 变量）、扫光（伪元素 + translateX 合成层）、光晕漂移、呼吸、流光、光流、涟漪，全部 keyframes 集中一处；组件内只挂 class 不写 keyframes，避免散落。`@media (prefers-reduced-motion: reduce)` 在该文件末尾统一关停。
3. **数字滚动用一个 composable `useCountUp`**：requestAnimationFrame + easeOutCubic，挂载后从 0 滚到目标值；目标值变化时重滚。单测覆盖缓动终点与重滚。
4. **图表纯 CSS/SVG，数据全部来自既有接口**：环形图（课次状态分布）数据由 month-summary 的已上/部分/待上计数派生；柱图（近 6 个月课量趋势）用 dashboard-trend 的 completedLessons，趋势失败时展示空态与重试（兼容旧后端无 trend 接口）；不引图表库，与 `admin-home-charts` spec 的图表内容要求不冲突（它管内容与口径，本变更管呈现）。
5. **工作台首屏重写为驾驶舱组件组**：`views/workbench/cockpit/` 下新增 `CockpitHero.vue`（问候条+KPI）、`TodayTimeline.vue`、`TodoStack.vue`、`StatusDonut.vue`、`WeekBars.vue`；现有工作台四个视图（今日课程/月度概况/月度明细/学生与课程）保留为 Tab，驾驶舱为默认首屏，数据全部来自既有接口，无新接口。
6. **列表页科技化走全局样式 + 少量组件级 class**：行 hover 扫光、进度条、状态 pill 做成通用 class（`.row-shine` / `.flow-bar` / `.status-pill`）与小组件，列表页挂 class 即得，不逐页写样式。
7. **实施顺序**：① Token/EP 暗色基座 + motion.css → ② 工作台驾驶舱 → ③ 列表页通用元素 + 逐页适配 → ④ 排课管理（发光单元格/周末底色）→ ⑤ 统计看板（复用图表组件）。每步完成后跑受影响单测一次。

## Risks / Trade-offs

- **EP 浮层暗色遗漏**：个别组件（如 DatePicker 面板、消息气泡）可能残留白底——交付时逐页人工过一遍浮层，列入 tasks 检查项。
- **动效性能**：KPI 扫光/光晕在低端核显有开销——只用 opacity/transform 合成层属性，光晕元素固定 will-change，必要时减数量。
- **测试断言面**：深色化会动文案与结构的测试断言（菜单、快照类），按「预期变更同步更新断言」处理，不做行为回退。
- **深色投影/打印场景偏暗**：Token 已预留浅色切换能力，记入 PRD 后续可选主题，本期不实现入口。
