# Design

## Context

动机见 `proposal.md` 的 Why。现状约束：

- 前端技术栈 Vue 3 + TypeScript + Vite + Element Plus，样式为原生 CSS（`src/styles/variables.css` / `element.css` / `layout.css`），未引入 sass，也未安装 `vue-element-plus-x`。
- 管理后台 8 个列表页与排课网格沿用 `prototype/index.html` 基线，且已使用 `--el-*` 变量为主；「AI 味」集中在两处自建样式：`views/workbench/WorkbenchView.vue` 的深色渐变 Hero，`components/agent/*` 的蓝紫渐变悬浮球、18px 大圆角气泡与重阴影。
- 助手已有完整行为层：`stores/agent.ts` 维护会话、动作、`streamingText` / `streamingRunId`，SSE 事件由 `api/agent.ts` 校验；`AgentMessageList.vue` 负责消息渲染、自动触底与动作卡区，`AgentDrawer.vue` 负责抽屉壳与输入区。本次只替换呈现层，不改事件协议与 store 结构。
- 已核实依赖：`vue-element-plus-x@2.0.3` 的 peerDependencies 为 `vue ^3.5.17`、`element-plus ^2.9.7`；项目实装 `vue 3.5.48`、`element-plus 2.14.10`、`@element-plus/icons-vue 2.3.2`，满足要求。v2 组件名为 `XSender`（v1 为 `Sender`），`BubbleList` 延续。
- 仓库同时存在 `pnpm-lock.yaml` 与 `package-lock.json`，本次不处理锁文件统一（见 Risks）。

## Goals / Non-Goals

**Goals:**

- 页面样式值全部来自 Element Plus 主题变量或组件默认值，去掉自建颜色 token 与裸 hex。
- 工作台首页与助手界面符合反 AI 味清单（无渐变、无重阴影、无 eyebrow、无手写 SVG、无超大圆角）。
- 助手对话由 `BubbleList` + `XSender` 承载，消息、流式生成、动作卡、上下文与引导行为保持不变。
- 管理后台 8 个列表页与排课网格的布局与交互零改动。

**Non-Goals:**

- 不改后端、接口契约、数据库与 SSE 事件格式。
- 不重排管理后台列表页、排课网格、弹窗/抽屉的业务结构。
- 不统一双锁文件，不改包管理器脚本。
- 不做主题切换、暗色模式或设计 token 平台化。

## Decisions

### D1 悬浮入口保留，仅收敛视觉

保留 `AgentLauncher.vue` 右下角悬浮位置与现有展开/收起交互（用户已确认）。样式从 `linear-gradient(140deg, #3b7bff, #2b62e6, #6b56e8)` + 三层阴影改为 `--el-color-primary` 扁平背景、主题圆角与单层轻阴影（`--el-box-shadow-light` 或主题阴影变量）。

- 理由：悬浮入口是已上线的操作习惯，位置变更属于交互改动，超出「去 AI 味」范围。
- 替代：按 `ai-embed.md` 把入口移到页头工具行——否决，改变既有操作路径。
- 偏差记录：与 `ai-embed.md`「不用漂浮按钮」一条不一致，属于用户明确决定的取舍。

### D2 引入 `vue-element-plus-x@^2.0.3`，按需引入 `BubbleList` 与 `XSender`

`AgentMessageList.vue` 用 `BubbleList` 渲染消息，`AgentDrawer.vue` 的输入区用 `XSender`，只按需 import 两个组件，不全局 `app.use`。组件 props / events 按安装版本的类型定义核实（`node_modules/vue-element-plus-x/types`），不凭文档记忆。

- 理由：新规范要求 AI 对话直接用 Element Plus X，不另造气泡与输入框；依赖 peer 兼容已核实。
- 替代：保留自绘气泡只改颜色——否决，与用户「要」的决定和新规范冲突。

### D3 消息映射放在渲染层，`BubbleList` 关闭虚拟滚动

在 `AgentMessageList.vue` 内部把 `AgentMessageVO[]` 映射为 `BubbleList` 的 `list` 项：`USER` 映射为右侧用户气泡，`ASSISTANT` 为左侧助手气泡，`ACTION_RESULT` 走 `#item` 插槽渲染办理结果标签与文本；流式临时气泡作为 `list` 末项追加，`content` 取 `streamingText` 并带生成中标记。隐私提示与安全提示文案通过 `#footer` 插槽保留。

`BubbleList` 显式 `:virtual="false"`；「加载更早消息」改由 `topStatus`（`loading` / `no-more`）+ `@load-more-top` 触发，沿用现有 `load-older` 事件与 `hasOlder` / `loadingOlder` 状态；自动触底交给 `autoScroll`。

- 理由：单会话消息量小，虚拟滚动对动态高度插槽与流式变高有额外测量成本，关闭后行为可预期；`topStatus` 正好承接现有分页加载语义。
- 替代：保留现有 `v-for` + 自管滚动——否决，自绘气泡与输入框不符合规范。

### D4 动作卡与引导卡保留在消息流下方的独立区块

`AgentActionCard.vue` 与 `AgentGuideCard.vue` 保持现有组件与事件（确认 / 取消 / 重试 / 刷新 / 打开引导），仍在 `BubbleList` 之外的区块渲染，只清理渐变、超大圆角、重阴影与裸 hex，样式改用 `--el-*` 变量。

- 理由：动作卡来自 `actionMap` 而非消息数组，混入 `#item` 需要伪造节点并处理虚拟滚动高度；独立区块行为不变、改动面最小。
- 替代：把动作卡嵌入气泡 `#footer`——否决，会改变 store 与组件职责。

### D5 壳层 `--css-*` token 保留，颜色值改为引用 `--el-*`

`styles/variables.css` 中的 `--css-sidebar-width`、`--css-header-height`、`--css-page-max-width` 等布局尺寸保留（Element Plus 无对应变量）；`--css-sidebar-bg`、`--css-sidebar-text`、`--css-panel-border`、`--css-table-head-bg` 等颜色 token 的值改为 `var(--el-*)` 或直接删除并让引用点改用 `--el-*`。`layout.css` / `element.css` 中的裸 hex 一并收敛。

- 理由：布局尺寸无主题变量可替代，全删会波及所有布局引用；颜色有对应 `--el-*`，应回到唯一值源。
- 替代：整体删除 `--css-*`——否决，改动面大且收益低。

### D6 工作台 Hero 改为指标区

`WorkbenchView.vue` 顶部 `.wb-hero` 改为 `el-card` + `el-statistic` 指标行（今日已点 / 今日总数、待办笔数），今日进度用 `el-progress`；快捷操作（处理今日课程、排课、上月漏点）改用 `el-button`，主操作只保留「处理今日课程」一个 `type="primary"`。删除深色渐变、网格底纹、径向光晕、`hero-eyebrow`、手写 SVG 进度环与渐变进度条；保留 `scrollToToday` / `goMissed` 行为与 `v-loading`。

- 理由：`dashboard.md` 骨架明确禁止 hero / 渐变 / eyebrow / 手写 SVG；`el-statistic` 自带数字排版与口径呈现。
- 替代：保留深色 Hero 只去渐变——否决，eyebrow 与手写 SVG 仍在。

### D7 测试以行为断言为主，类名断言同步更新

现有 `components/agent/__tests__/`、`views/workbench/__tests__/workbenchLogic.spec.ts` 中依赖被删类名或自绘结构的断言改为行为断言（点击、事件、文案、状态）；不删除用例。

- 理由：样式类名变更属预期，行为契约不变。

## Risks / Trade-offs

- [`BubbleList` 关闭虚拟滚动后长对话渲染成本上升] → 单会话消息量小；若后续出现超长会话再评估开启虚拟滚动并适配 `#item` 高度。
- [`XSender` 与现有抽屉布局（消息区内部滚动、输入区固定底部）冲突] → 抽屉内用 flex 列布局，消息区 `flex: 1; min-height: 0`，输入区固定在底部；用 `npx vite build` 与真实渲染核对。
- [v2 组件 API 与文档/记忆不一致（`Sender` vs `XSender`、props 命名）] → 按 `node_modules/vue-element-plus-x/types` 类型定义核实，不凭记忆写 props。
- [流式增量在 `BubbleList` 全量替换模式下自动触底失效] → 流式临时气泡采用增量追加（`streamingText` 已是累计文本，替换末项 content 后由 `autoScroll` 跟随）；如失效，用 `#footer` 渲染生成中标记并手动 `scrollToBottom()`。
- [样式收敛触及全局 `styles/`，可能影响未改动的管理后台页面] → 只替换等价变量值（同色值映射到 `--el-*`），不改选择器结构与尺寸；改完逐页抽查 8 个列表页与排课网格。
- [双锁文件并存，安装新依赖可能分叉] → 本次只按 `pnpm add vue-element-plus-x@^2.0.3` 安装并提交 `pnpm-lock.yaml`；`package-lock.json` 统一另行确认，不在本次删除。
- [测试断言依赖旧结构导致 CI 红] → 同步更新断言并跑 `pnpm test` 与 `vue-tsc --noEmit`。

## Migration Plan

1. 安装依赖：`course-scheduling-web` 下 `pnpm add vue-element-plus-x@^2.0.3`，核对 `package.json` 与 `pnpm-lock.yaml`。
2. 全局样式收敛：`styles/variables.css` / `element.css` / `layout.css` 裸 hex → `--el-*`。
3. 工作台 Hero 改造（D6）。
4. 助手组件改造：`AgentMessageList.vue`（`BubbleList`）、`AgentDrawer.vue`（`XSender`）、`AgentLauncher.vue` / `AgentGuideCard.vue` / `AgentContextBar.vue` / `AgentActionCard.vue` 视觉收敛。
5. 同步测试断言，执行 `pnpm test`、`pnpm typecheck`、`pnpm build`，并启动前端真实渲染核对工作台、助手抽屉、8 个列表页与排课网格。
6. 同步 `docs/design/frontend-design.md` §1.8 视觉基线与 `prototype/` 不一致处（如仍需原型对齐则一并更新）。

回滚：纯前端改动、无数据迁移；`git revert` 本次提交即可恢复，依赖变更随提交回退。

## Open Questions

- `docs/design/frontend-design.md` §1.8 是否同步更新为「值源 = `--el-*`」，还是保留原表格并追加一句「以 `--el-*` 为准」——执行阶段按「只写当前结论快照」原则改写为前者。
