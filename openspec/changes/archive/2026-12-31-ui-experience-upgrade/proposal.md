# Proposal

## Why

管理后台与工作台的视觉与交互存在六处缺口：师生头像依赖首字而非统一图标、教师助手面板固定右侧不能移动、助手澄清仍靠自由文本没有结构化单选/多选、全站只有浅色一套皮肤且工作台自成一派暖色变量、工作台存在大量 10–12px 小字、管理后台统计看板只有手写条形图且缺少跨月趋势。一次收敛这些问题，避免零散改动造成样式与契约漂移。

## What Changes

- 学生与教师在所有展示位置使用默认头像图标：教师 `UserFilled`、学生 `Avatar`，通过 `el-avatar` 与组件库图标呈现，不新增数据库字段与上传入口。
- 教师助手抽屉支持按住标题栏拖拽移动，并提供「复位右侧」入口；拖拽不关闭业务页面、不中断运行中的对话与待确认动作。
- 教师助手消息流新增结构化候选选择卡：单选（radio）用于单对象澄清，多选（checkbox）用于批量工具候选；选择后作为结构化追问消息进入既有 run 流程，不构成业务写确认。
- 新增浅色 / 深色主题切换，开关位于账号菜单并本地持久化；深色主题覆盖管理后台 `--css-*`、工作台 `--wbv-*` 及组件裸色值。
- 工作台字号基准提升到 14px、正文下限 12px，消除 10/11px 小字，字号统一通过变量表达。
- 管理后台默认落地页升级为首页：以 ECharts 呈现近 6 个月排课/完成趋势、收入趋势、课次状态分布与学生课时排行，并新增后端多月份趋势聚合接口；保留现有四项月度指标与最近课次。

## Capabilities

### New Capabilities
- `default-avatars`: 学生与教师默认头像图标的展示位置、图标语义与降级规则
- `admin-home-charts`: 管理后台首页的图表构成、近 6 个月趋势聚合接口口径与空/失败态

### Modified Capabilities
- `ui-theme-baseline`: 主题切换（浅色/深色）的变量来源、工作台字号下限与独立色板变量化边界
- `agent-assistant-ui`: 助手面板可拖拽移动与结构化候选选择卡的消息流承载

## Impact

- 前端：`course-scheduling-web` 的 `styles/variables.css`、`styles/element.css`、`layouts/AdminLayout.vue`、`layouts/WorkbenchLayout.vue`、`components/AccountMenu.vue`、`components/agent/AgentDrawer.vue`、`components/agent/AgentMessageList.vue`、`components/agent/AgentActionCard.vue`、`views/admin/DashboardView.vue`、`views/workbench/**`；新增主题 store、候选选择卡组件。
- 后端：`course-scheduling-server` 新增管理后台趋势聚合接口与对应 VO，复用现有教师归属与状态口径。
- 依赖：新增 `echarts`（前端图表）；`@element-plus/icons-vue` 与 `element-plus` 暗色 CSS 均已存在。
- 规格：`ui-theme-baseline` 与 `agent-assistant-ui` 需同步修订，使工作台独立变量色板与拖拽面板成为正式口径。
