# ui-experience-upgrade 波次与依赖

> 依据：`openspec/changes/ui-experience-upgrade/tasks.md` 编号 1.1–7.1 与 `.sdd/ui-experience-upgrade/design-detail.md`。
> **硬门禁：Wave 0 后端契约冻结（`POST /api/dashboard/trend` 请求/响应 JSON、错误码、6 条升序空月补 0；`meta_json.clarification.selectionMode` 枚举与兼容语义）并经接口/单测确认后，才允许进入 Wave 2 前端实现波（5.2 前端、5.3、5.4、6.2）。**

| 波次 | 路 | tasks 编号 | 范围 | 依赖 |
|---|---|---|---|---|
| Wave 0（后端契约冻结） | W0-A | 5.1、5.2（仅后端 VO） | `DashboardController.trend`、`DashboardService.trend`、`DashboardMapper.selectTrendAggregate`、`TrendMonthRequest`/`DashboardTrendVO`/`DashboardTrendMonthVO`；接口单测 + service 单测；冻结请求 `{"endMonth":"YYYY-MM"}` 与响应 `{"months":[...]}` | 无 |
| Wave 0（后端契约冻结） | W0-B | 6.1（仅服务端） | `AgentClarificationMetaCodec.F_SELECTION_MODE` / `selectionModeOf` / `writeLifecycle` 重载、`AgentRunLoop.completeText` 写点、`AgentClarificationLoader.parse` 兼容；`AgentClarificationLoaderTest` 含/不含字段用例；冻结 `SINGLE`/`MULTIPLE` 语义 | 无 |
| Wave 1（前端底座，无后端依赖） | W1-A | 1.1、1.2、1.3 | 新增 `RoleAvatar.vue`；替换 `AccountMenu.vue`、工作台四个列表首字头像、`StudentsView.vue` 姓名列 | 无 |
| Wave 1（前端底座，无后端依赖） | W1-B | 2.1、2.2、2.3 | `AgentDrawer.vue` 拖拽把手、pointer 平移与视口钳制、复位右侧、resize 钳制；`AgentDrawer.drag.spec.ts` | 无 |
| Wave 1（前端底座，无后端依赖） | W1-C | 3.1、3.2、4.1、4.2 | `stores/theme.ts`、`main.ts` 挂载前应用、EP `dark/css-vars.css`；`variables.css` 的 `html.dark` `--el-*`/`--css-*`、`WorkbenchLayout.vue` 的 `html.dark .wbv-shell` 与 `--wbv-font-*`、工作台字号与裸 hex 清理；`AppSwitcher.vue` 裸 hex 清理 | 无（同文件 `WorkbenchLayout.vue`/`WorkbenchView.vue` 在同一路串行合并，避免跨路冲突） |
| Wave 2（前端实现波，需 Wave 0 冻结 + Wave 1 底座） | W2-A | 4.3 | `AccountMenu.vue` 主题切换下拉项与 `onCommand('theme')` | 4.1 |
| Wave 2（前端实现波，需 Wave 0 冻结 + Wave 1 底座） | W2-B | 5.2（前端）、5.3、5.4、4.4 | `types/dashboard.ts` + `api/dashboard.ts`；`echarts` 按需引入与 `DashboardView.vue` 四图、空态/失败态/重试；`AdminLayout.vue` 菜单改「首页」；图表配色随主题更新 | Wave 0 W0-A 契约冻结；4.1、4.2 |
| Wave 2（前端实现波，需 Wave 0 冻结 + Wave 1 底座） | W2-C | 6.2 | `types/agent.ts` 解析 `meta.clarification`；新增 `AgentClarificationCard.vue`；`AgentMessageList.vue`/`AgentDrawer.vue` 走既有 `agent.sendMessage`；单选/多选/过期单测 | Wave 0 W0-B 契约冻结 |
| Wave 3（静态校验） | W3-A | 7.1 | 核对 `openspec/specs/ui-theme-baseline/spec.md`、`agent-assistant-ui/spec.md` 与本 change 一致性；`openspec validate`；归档不在本波 | 全部 Wave 0–2 |

## 关键依赖边

- `5.1 + 5.2（后端 VO）` → 契约冻结门禁 → `5.2（前端类型/封装）` → `5.3`（图表绑定 `getDashboardTrend`）→ `5.4`（月份切换联动刷新）与 `4.4`（配色跟随主题）。
- `6.1` → 契约冻结门禁 → `6.2`（`selectionMode` 决定 `el-radio-group` / `el-checkbox-group`）。
- `4.1` → `4.3`（下拉切换入口）；`4.2` → `4.4`（派生变量供图表取色）；`3.1`/`3.2` 与 `4.2` 同改 `WorkbenchLayout.vue`、`WorkbenchView.vue`，合并到 W1-C 串行执行。
- `1.1` → `1.2`、`1.3`（共用 `RoleAvatar.vue` 组件接口）。

## 验收口径

- Wave 0：趋势接口单月、非法参数（缺 `endMonth` → 40001、格式非法 → 40002，不兜底当前月）、空月 0 与固定 6 条升序；澄清元数据兼容旧 `meta_json`。
- Wave 1：头像角色/空姓名、拖拽与复位/resize、工作台 `grep` 无 10px/11px、主题刷新保持且组件样式无裸 hex。
- Wave 2：首页四指标/四图/最近课次与月份联动、空态与失败重试、主题切换图表可读；候选单选/多选/过期与提交仅走 `agent.sendMessage`。
- Wave 3：`openspec validate` 通过，静态口径一致。
