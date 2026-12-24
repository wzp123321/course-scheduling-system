# ui-refresh-de-ai-look 问题账本

> Change：`ui-refresh-de-ai-look`
> 需求来源：OpenSpec change（proposal / specs / design / tasks 已确认，用户 2026-12-24 回复「执行」进入接力模式）
> 账本建立：2026-12-24

| 编号 | 问题 / 决策 | 结论 | 来源 | 状态 |
|---|---|---|---|---|
| Q1 | 本次刷新范围 | 只刷「AI 味」集中的三块：全局样式值源（`src/styles/`）、工作台首页指标区、教师助手组件；管理后台 8 个列表页与排课网格布局不动。 | OpenSpec proposal「不在本次范围」；用户「动手」确认 | 已闭环 |
| Q2 | 右下角悬浮入口是否保留 | 保留悬浮位置与开合交互，只把蓝紫渐变与多层阴影收敛为 `--el-color-primary` 扁平 + 主题圆角。与 `ai-embed`「不用漂浮按钮」的偏差是用户明确取舍。 | 用户答复「1、留」 | 已闭环 |
| Q3 | 是否引入 vue-element-plus-x | 引入 `vue-element-plus-x@^2.0.3`（peer `vue ^3.5.17` / `element-plus ^2.9.7`；实装 vue 3.5.48 / element-plus 2.14.10）；按需 import `BubbleList` / `Bubble` / `XSender`，不全局 `app.use`。 | 用户答复「2、要」 | 已闭环 |
| Q4 | 双锁文件是否统一 | 不纳入本次：按 pnpm 安装并提交 `pnpm-lock.yaml`，`package-lock.json` 不动，统一另行确认。 | proposal / design Risks；用户未提出异议 | 已闭环（默认决策） |
| Q5 | 抽屉载体 | 改用 `el-drawer`（`direction=rtl`、`:modal="false"`、`:size="420"`、`:with-header="false"`、`append-to-body`，内边距由 `--el-drawer-padding-primary: 0px` 收口）；抽屉打开期间隐藏右下角悬浮入口（`AgentLauncher` 根节点 `v-if="!agent.opened"`），关闭走头部按钮与 ESC；关闭不销毁内容。 | 用户 2026-12-24 卡点②回复「通过」 | 已闭环 |
| Q6 | 样式边界例外 | ① 深色侧栏壳 token `--css-sidebar-*` 保留在 `variables.css`（EP 无深色导航变量）；② `element.css` 组件覆写收敛为组件根选择器上的 `--el-*` 变量赋值，无变量可表达的字重类覆写删除、回归 EP 默认（管理后台 8 页表头 500→400、弹窗标题 600→400、`el-descriptions` 标签 400→700，弹窗与消息框圆角维持 8px）。 | 用户 2026-12-24 卡点②回复「通过」 | 已闭环 |
| Q7 | 无引用的 `AgentEntry.vue` | 直接删除（全库无引用，两布局只挂 `AgentDrawer` + `AgentLauncher`），符合 spec「每屏唯一助手入口」。 | 用户 2026-12-24 卡点②回复「通过」 | 已闭环 |
| Q8 | 工作台指标失败态 | 新增 `overviewError` 状态与「加载失败 + 重试」区块（spec workbench-overview 场景「指标加载失败」要求）；现状 catch 后只保留空态。 | 详设 §4.3；spec 场景 | 已闭环（按 spec 执行） |
| Q9 | 加载更早消息的触发方式 | `BubbleList` 在 `:virtual="false"` 下 `requestLoadMoreTop` 直接 return（包内 `dist/es/BubbleList/index.js` 核实），`@load-more-top` 永不触发；改为保留显式「加载更早消息」按钮（`hasOlder` / `loadingOlder` 驱动），不使用 `topStatus` / `@load-more-top`。 | W2 交叉评审 R3 阻断 B1 | 已闭环 |
| Q10 | XSender 发送中状态 | 不绑 `:loading`（其预设取消按钮 emit 的 `cancel` 无可执行语义），发送中由 `:disabled="!canSend"` 禁用输入并显示待发送条，避免死按钮。 | W2 交叉评审 R3 建议 | 已闭环 |
| Q11 | 非模态抽屉遮罩、窄屏与空态 | `el-drawer` 加 `modal-penetrable`（遮罩不拦截页面点击）、`maxWidth: calc(100vw - 16px)` 防窄屏溢出；空列表不渲染 `BubbleList`，避免空态提示被 `flex: 1` 挤到底部；`#item` 内用 `.agent-bubble-row`（`width: 100%` + 按 `placement` 左右对齐）修正自定义项默认居中。 | W2 交叉评审 R3 阻断 B2 与建议 | 已闭环 |
| Q12 | 侧栏菜单缩进 | `.side-menu` 用 `--el-menu-base-level-padding: 10px` / `--el-menu-level-padding: 10px` 控制缩进，删除 `.el-menu-item` 的 `padding-left: 10px`（无 `!important` 时会被 EP 特异度 (0,4,0) 的 `calc()` 规则覆盖）。 | W2 交叉评审 R1 阻断 | 已闭环 |
