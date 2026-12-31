# Design

## Context

前端为 Vue 3 + Element Plus 单工程，管理后台与工作台共用外壳但视觉变量分两套：管理后台由 `styles/variables.css` 的 `--el-*` / `--css-*` 驱动，工作台由 `WorkbenchLayout.vue` 的 `--wbv-*` 暖色板驱动。教师助手以右侧 `el-drawer` + `vue-element-plus-x` 承载，澄清候选已由服务端写入 `agent_message.meta_json.clarification` 并随 `AgentMessageVO.meta` 下发，但前端只渲染 markdown 文字。管理后台 `/admin/analytics` 已是默认落地页，四项指标来自 `POST /api/dashboard/stats`，其余分布与排行由前端分页拉取当月课次自行聚合。详见 proposal.md 与各 delta spec。

## Goals / Non-Goals

**Goals:**
- 在不改变业务口径的前提下收敛视觉与交互缺口。
- 复用既有主题变量、组件库图标和助手澄清协议，尽量少新增后端契约。
- 深色主题覆盖管理后台与工作台两套样式，不出现半浅半深。

**Non-Goals:**
- 不做自定义头像上传、账号资料扩展或图片存储改造。
- 不做多套主色皮肤、不做字号大小全局开关。
- 不把助手候选选择卡做成业务写确认入口，不绕过动作卡确认语义。
- 不引入状态管理以外的服务端会话配置存储；主题只存浏览器本地。

## Decisions

### 1. 默认头像：前端角色映射，零后端改动
在 `AccountMenu`、工作台各课次/学生/收费列表及管理后台学生列表统一使用 `el-avatar` + `@element-plus/icons-vue`：教师 `UserFilled`，学生 `Avatar`，颜色取 `--el-color-primary-light-8` / `--el-color-primary`。原因：实体无头像字段，纯展示诉求不需要数据库迁移与上传链路。替代方案（新增 avatar 字段 + 上传）代价大且本轮明确排除。为避免同一首字逻辑散落多处，抽一个按角色渲染头像的小组件，各列表直接引用。

### 2. 助手面板拖拽：保留 `el-drawer`，标题栏 pointer 拖拽 + 视口钳制
在 `AgentDrawer` 头部增加拖拽把手（排除操作按钮区域），按下记录起点与当前偏移，移动时用 `transform: translate(dx, dy)` 平移抽屉面板，松手后保留偏移至本次会话内关闭；标题栏提供「复位右侧」按钮。打开时若视口变化导致偏移越界，将偏移钳制回可见范围。原因：`el-drawer` 的消息流、`:modal="false"`、`XSender` 与不阻塞业务页的行为已经稳定，平移是最小侵入；换成 `el-dialog draggable` 需要重写抽屉动画与停靠语义，风险更高。拖拽只改视觉定位，不改 `agent` store、SSE 运行和动作卡生命周期。

### 3. 结构化候选选择卡：复用 `meta.clarification`，结构化追问走既有 run
服务端在写 `meta_json.clarification` 时附加可选 `selectionMode`（`SINGLE` / `MULTIPLE`，由产生候选的只读工具的批量参数特征决定）；`AgentClarificationLoader.parse` 仅读取既有字段，新增字段向后兼容。前端 `AgentMessageList` 从 `AgentMessageVO.meta.clarification` 读取候选，按 `selectionMode` 渲染 `el-radio-group` 或 `el-checkbox-group` 卡片，选中后调用既有 `agent.sendMessage` 发送带明确候选 ID 与标签的结构化追问文本，仍走 `POST /api/agent/runs` 与服务端 TTL / 轮次 / 话题一致性校验。原因：不改请求协议即可复用 `AgentClarificationPolicy` 的 ID 白名单校验与不可信数据隔离；候选过期时服务端自然不再注入候选上下文，前端提示重新查询即可。替代方案（新增选择专用 API）会增加鉴权与并发状态面，无收益。

### 4. 主题切换：Element Plus 暗色变量 + 两层派生变量统一覆写
引入 `element-plus/theme-chalk/dark/css-vars.css`，由轻量 `useThemeStore`（Pinia）管理 `light` / `dark` 并写 `localStorage` 与 `document.documentElement.classList.toggle('dark')`；在 `main.ts` 挂载前从本地存储同步应用一次以防闪屏。主题变量集中在 `styles/variables.css`（`--el-*` 与 `--css-*`）和 `WorkbenchLayout.vue` 的 `.wbv-shell` / `html.dark .wbv-shell`（`--wbv-*`）；清理 `AppSwitcher.vue` 与工作台组件中剩余裸 hex。开关放在 `AccountMenu` 下拉。原因：EP 暗色 CSS 官方维护，覆盖成本最低；保留 `--css-*` / `--wbv-*` 两个派生层比把工作台强行并入管理后台色板代价小，且通过修订 `ui-theme-baseline` 将其纳入受控 token 边界。

### 5. 工作台字号：基准 14px，下限 12px，变量化
将工作台局部字号声明收敛到统一变量（如 `--wbv-font-xs: 12px`、`--wbv-font-base: 14px` 等），把 10/11px 提到 12px、12px 正文提到 13–14px；同步检查 216px 侧栏与课次卡片的行高、padding，必要时放宽最小列宽。原因：当前 108 处 ≤12px 硬编码既影响可读性也违反 `ui-theme-baseline` 的字号变量要求。

### 6. 管理后台首页图表：升级既有看板 + 后端 6 个月趋势聚合 + ECharts
不新建重复页面，把 `/admin/analytics` 菜单改为「首页」并作为 `/admin` 默认落地页。新增 `POST /api/dashboard/trend`，入参 `endMonth`（必填，YYYY-MM），复用 `DashboardService` 与 `DashboardMapper` 的 `LessonQuery.LIVE` / `TAUGHT` 和 `BillStatus.PAID` 口径，按 6 个月一次聚合查询返回有序序列，避免前端逐月分页拉取。前端引入 `echarts` 呈现近 6 个月排课/完成双折线（或柱状+折线）、近 6 个月收入折线、所选月状态分布环图、学生课时横向条形图；图表配色从 `--el-*` 派生并随主题重绘，四项指标卡与最近课次表保留。原因：手写 CSS 条形图无法表达趋势且违反视觉规范；多月份数据由后端聚合才能保证口径一致与分页上限安全。

## Risks / Trade-offs

- [深色主题遗漏局部裸色值] → 以全局搜索裸 hex 与逐页抽查作为交付前检查；后续新增样式受修订后的 `ui-theme-baseline` 约束。
- [字号提升导致工作台密集区域换行或横向溢出] → 优先调整行高与容器内边距，必要时放宽网格最小列宽；不影响服务端数据结构。
- [拖拽偏移导致抽屉在窄屏或缩放后不可见] → 移动与窗口 resize 均做视口钳制，并提供复位入口；抽屉内容区保持内部滚动。
- [候选卡过期或被误当业务确认] → 卡片提交只调用既有 run 流程，文案明确「仅用于澄清，不执行操作」；服务端仍按 TTL/轮次/话题与候选 ID 白名单校验。
- [ECharts 增加包体积，且深色主题需重建实例或更新配色] → 图表按需引入（仅折线/柱状/饼图模块），主题切换时销毁并按当前 `--el-*` 重建或用 `setOption` 更新配色。
- [趋势接口与单月指标口径漂移] → 直接复用 `LessonQuery.LIVE`、`LessonQuery.TAUGHT`、`BillStatus.PAID` 与教师归属过滤，不复制状态集合字面量。

## Migration Plan

按两批落地，便于分批验收：

1. 第一批（纯前端小改）：默认头像、助手拖拽、工作台字号，随后修订 `ui-theme-baseline` / `agent-assistant-ui` 口径中对应部分。
2. 第二批（主题 + 契约）：浅色/深色主题与裸色值清理、管理后台首页趋势接口与 ECharts 图表、结构化候选选择卡。

主题偏好仅存 `localStorage`，无服务端迁移；趋势接口为新增只读端点，不影响现有 `/api/dashboard/stats` 与既有客户端。回滚只需撤回前端构建与新增端点，数据库无变更。
