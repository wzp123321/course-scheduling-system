# Proposal

## Why

设计规范（ts-frontend-design：Element Plus 设计系统 + 反 AI 味 P0 + ai-embed 配方）更新后，教师助手与工作台 Hero 这两块后加的自建样式成为页面上唯一的「AI 味」来源：深墨蓝渐变 Hero、网格背景、eyebrow 小标签、手写 SVG 进度环、蓝紫渐变悬浮球、18px 大圆角气泡与多层重阴影，并绕开了项目原有的 `styles/` 基线，自建 `--css-*` token 与大量裸 hex。同时项目未引入 Element Plus X，AI 对话区仍是自绘气泡与输入框。管理后台 8 个列表页与排课网格沿用 `prototype/index.html` 的克制基线（无阴影、13px、4px 圆角），与新规范同向，不在本次范围。

## What Changes

- 工作台 Hero 改为 Element Plus 指标区：`el-card` + `el-statistic` 承载今日已点 / 待办指标，今日进度用 `el-progress` 或文本表达；删除深色渐变、网格、径向光晕、eyebrow 小标签、手写 SVG 进度环与渐变进度条
- 教师助手入口 **保留右下角悬浮位置**（用户已确认），只把蓝紫渐变与多层阴影收敛为 `--el-color-primary` 扁平样式 + 主题圆角
- 引入 `vue-element-plus-x@^2.0.3`（peer 要求 `vue ^3.5.17`、`element-plus ^2.9.7`；项目实装 `vue 3.5.48`、`element-plus 2.14.10`，满足）；**BREAKING**：`AgentMessageList.vue` 消息流改用 `BubbleList`，`AgentDrawer.vue` 输入区改用 `XSender`，移除自绘气泡与输入框样式
- 清理 `AgentDrawer` / `AgentGuideCard` / `AgentContextBar` / `AgentActionCard` / `AgentLauncher` / `TodoPanel` / `TodayLessonsPanel` / `WorkbenchView` 中的渐变、重阴影、超大圆角、`!important` 与裸 hex，收敛到 `--el-*` 语义变量
- 全局样式 `styles/variables.css` / `styles/element.css` / `styles/layout.css` 的裸 hex 收敛到 `--el-*` 变量；壳层 `--css-*` token 保留，值改由主题变量派生
- 不改后端、接口、数据结构与业务交互逻辑（流式输出、上下文登记、引导 intent、动作卡确认均保持现有行为）
- 不在本次范围：管理后台 8 个列表页与排课网格布局；`pnpm-lock.yaml` / `package-lock.json` 双锁文件统一（待单独确认）

## Capabilities

### New Capabilities
- `ui-theme-baseline`: 全局视觉值源与样式边界——页面颜色、字号、圆角来自 Element Plus 主题变量，不写裸 hex、不覆写组件外观
- `workbench-overview`: 工作台首页布局——今日进度与指标由 Element Plus 组件承载，不使用渐变 Hero、装饰性小标题或手写 SVG
- `agent-assistant-ui`: 教师助手界面——悬浮入口的视觉、抽屉承载与 Element Plus X 对话组件（`BubbleList` / `XSender`）

### Modified Capabilities

（无。`openspec/specs/` 目前为空，既有变更的 delta spec 尚未归档为主 spec，本次不修改它们。）

## Impact

- 依赖：`course-scheduling-web/package.json` 新增 `vue-element-plus-x@^2.0.3`
- 样式：`src/styles/variables.css`、`src/styles/element.css`、`src/styles/layout.css`
- 组件：`src/components/agent/AgentLauncher.vue`、`AgentDrawer.vue`、`AgentMessageList.vue`、`AgentGuideCard.vue`、`AgentContextBar.vue`、`AgentActionCard.vue`
- 页面：`src/views/workbench/WorkbenchView.vue`、`src/views/workbench/components/TodoPanel.vue`、`TodayLessonsPanel.vue`
- 测试：`src/components/agent/__tests__/`、`src/views/workbench/__tests__/` 中引用被移除类名或自绘结构的断言需同步
- 文档：`docs/design/frontend-design.md` §1.8 视觉基线在执行阶段同步更新
