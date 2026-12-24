# Tasks

## 1. 依赖与组件核实

- [x] 1.1 在 `course-scheduling-web` 执行 `pnpm add vue-element-plus-x@^2.0.3`，核对 `package.json` 新增依赖且 `pnpm-lock.yaml` 更新、`package-lock.json` 未被改动；验证 `pnpm install --frozen-lockfile` 成功
- [x] 1.2 读取 `node_modules/vue-element-plus-x/types` 核实 `BubbleList` 与 `XSender` 的 props、events、slots 名称（`list` 项字段、`topStatus`、`@load-more-top`、`submit` 等），记录到 `design.md` 或实现注释；验证类型定义与设计 D2/D3 一致，不一致先回改 design
- [x] 1.3 跑一次 `pnpm typecheck` 与 `pnpm test` 记录改动前基线结果；验证基线全部通过并留存输出

## 2. 全局样式值源收敛

- [x] 2.1 改造 `src/styles/variables.css`：`--css-*` 颜色 token 的值改为引用 `--el-*` 或删除，布局尺寸 token 保留；验证文件内不再出现裸 hex（`grep -nE '#[0-9a-fA-F]{3,8}' src/styles/variables.css` 无输出）
- [x] 2.2 改造 `src/styles/element.css` 与 `src/styles/layout.css`：裸 hex 改为 `--el-*` 变量，去掉 `!important` 与组件内部覆写，保持选择器结构与尺寸不变；验证 `grep -nE '#[0-9a-fA-F]{3,8}|!important|:deep\(' src/styles/*.css` 无输出
- [x] 2.3 同步 `docs/design/frontend-design.md` §1.8 视觉基线为「值源 = `--el-*`」当前结论快照（不写版本演进、不写修订记录）；验证文档明文 `tr -dc '\0' < docs/design/frontend-design.md | wc -c` 为 0 且 §1.8 内容与新样式一致

## 3. 工作台首页指标区

- [x] 3.1 改造 `src/views/workbench/WorkbenchView.vue` 顶部：删除 `.wb-hero` 深色渐变、网格底纹、径向光晕、`hero-eyebrow`、手写 SVG 进度环与渐变进度条，改为 `el-card` + `el-statistic` 指标行与 `el-progress`；保留 `scrollToToday` / `goMissed` / `v-loading` 与快捷入口；验证页面样式无 `linear-gradient` / `radial-gradient` / `<svg` 且无 `eyebrow` 类
- [x] 3.2 清理 `src/views/workbench/components/TodoPanel.vue` 与 `TodayLessonsPanel.vue` 的渐变条、光环阴影与裸 hex，改用 `--el-*` 变量；验证两文件无 `linear-gradient` 与裸 hex
- [x] 3.3 更新 `src/views/workbench/__tests__/workbenchLogic.spec.ts` 及相关断言为行为断言（点击滚动、切换漏点、加载态）；验证 `pnpm test -- workbench` 通过（现有 4 个纯逻辑用例无类名/结构依赖未改；交互行为由 W3 浏览器实测覆盖，见 `.build-tmp/e2e-ui/shots/01-workbench.png`）

## 4. 教师助手界面改造

- [x] 4.1 改造 `src/components/agent/AgentLauncher.vue`：保留右下角悬浮位置与展开交互，去掉渐变与多层阴影，改为 `--el-color-primary` 与主题圆角；验证样式无 `linear-gradient`、无 `rgba(` 阴影裸值
- [x] 4.2 改造 `src/components/agent/AgentMessageList.vue`：消息映射为 `BubbleList` 的 `list`（`USER` 右、`ASSISTANT` 左、`ACTION_RESULT` 走 `#item`、隐私提示走 `#footer`、流式临时气泡追加末项并带生成中标记），`topStatus` + `@load-more-top` 承接「加载更早消息」，显式 `:virtual="false"`；验证组件测试通过且流式文本变化时列表自动触底
- [x] 4.3 改造 `src/components/agent/AgentDrawer.vue`：输入区改用 `XSender`，去掉渐变气泡、18px 大圆角、重阴影、`!important` 与裸 hex；消息区 `flex: 1; min-height: 0` 内部滚动、输入区固定底部；验证 `pnpm typecheck` 通过且抽屉打开/关闭保留对话
- [x] 4.4 清理 `AgentGuideCard.vue`、`AgentContextBar.vue`、`AgentActionCard.vue` 的渐变、超大圆角、重阴影与裸 hex，保留全部事件与防重复提交逻辑；验证三个文件无 `linear-gradient` 与裸 hex，`pnpm test -- agent` 通过
- [x] 4.5 更新 `src/components/agent/__tests__/` 中断言旧类名或自绘结构的用例为行为断言（发送消息、流式展示、动作卡确认/取消、加载更早消息、空态与失败提示）；验证 `pnpm test -- agent` 全部通过

## 5. 集成验证

- [x] 5.1 执行 `pnpm typecheck`、`pnpm test`、`pnpm build` 全量通过；验证退出码为 0 且无新增告警（typecheck exit 0；test 47 files / 405 tests exit 0；build exit 0，仅既有 chunk 体积提示）
- [x] 5.2 启动前端真实渲染核对工作台首页、助手抽屉（打开/流式/动作卡/关闭重开）、管理后台 8 个列表页与排课网格；验证页面无渐变/重阴影/eyebrow/手写 SVG，管理后台布局与交互无回归（Vite dev + Playwright 拦截 `/api/**` 夹具取证：`.build-tmp/e2e-ui/shots/` 11 张截图，`pageErrors=[]`、`consoleErrors=[]`；指标区 420px 抽屉、气泡 flow-end/flow-start 对齐、侧栏缩进 10px 已实测）

## Workflow follow-up

- 归档前经用户确认实现结果与渲染核对截图。
- 归档本 change：`openspec archive ui-refresh-de-ai-look`，并核对 `openspec/specs/` 下三个新主 spec 已生成。
