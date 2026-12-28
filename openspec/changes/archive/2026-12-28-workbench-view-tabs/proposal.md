# Proposal

## Why

工作台首页把指标区、今日课表、待办聚焦、待办列表、本月排课/上月漏点切换与本月节奏图纵向堆叠在同一屏，首屏过长，教师每次都要滚动找今天要处理的事；其中手写 tab、手写柱状图与自定义磁贴还偏离 `ui-theme-baseline` 的组件与视觉约束。需要以视图切换替代纵向堆叠，让一屏只承载一个主题。

## What Changes

- 工作台首页改为 3 个视图：`今日`（默认）、`本月排课`、`上月漏点`，通过顶部 `el-tabs` 菜单切换，菜单项带数量角标。
- 指标行（`el-card` + `el-statistic` + `el-progress`）仅置于「今日」视图内；「今日」视图承载今日课表与待处理侧栏（上月漏点汇总行 + 未挂账退款待办），主操作每屏不超过一个。
- 「本月排课」视图承载按学科切换的月课次列表与补点操作；「上月漏点」视图承载上月漏点列表与补点操作；四个现有面板组件保持原有行为。
- 移除 `.focus-card` 双磁贴与 `.rhythm` 手写柱状图，消除与今日课表/待办列表的重复信息及非组件化绘制。
- 数据加载改为按需：`overview` 进页即拉；`month-lessons` 与 `missed-lessons` 首次切到对应视图时拉取，切换不重复请求。
- 教师助手 `LESSON_DAILY` 引导按目标课次自动切到对应视图并滚动定位，不自动打开办理弹窗。
- 后端接口、请求契约、课次状态机与操作记录口径不变。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `workbench-overview`: 顶部指标与待办面板改为「今日」视图内的呈现；「本月排课」「上月漏点」由同页纵向区块改为菜单切换视图；快捷入口语义由按钮调整为视图菜单与今日视图内操作。

## Impact

- 前端：`course-scheduling-web/src/views/workbench/WorkbenchView.vue` 及其四个面板组件、`styles/layout.css`、相关组件测试；`WorkbenchLayout.vue` 外壳与顶栏不变。
- 文档：`docs/design/frontend-design.md` §3.4 工作台呈现口径同步更新。
- 后端与 API：无改动，复用端点 45–47 与现有课次操作接口，`X-Source-Client: web-workbench` 口径不变。
