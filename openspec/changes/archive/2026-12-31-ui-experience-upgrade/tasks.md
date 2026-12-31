# Tasks

## 1. 默认头像图标

- [x] 1.1 新增按角色渲染的默认头像组件（教师 `UserFilled`、学生 `Avatar`，使用 `el-avatar` 与主题变量色），替换 `AccountMenu.vue` 的 `.u-avatar` 首字头像，并通过账号菜单页面观察与现有 `auth` store 相关单测验证显示正确
- [x] 1.2 替换工作台今日课表、月度课次、学生名录、收费列表中的学生首字头像为默认头像组件，并核对空姓名条目仍正常显示；验证方式为对应组件单测一次与页面抽查
- [x] 1.3 在管理后台学生管理列表姓名列加入学生默认头像图标，通过页面抽查确认与工作台一致且风格符合 `ui-theme-baseline`

## 2. 教师助手面板拖拽

- [x] 2.1 在 `AgentDrawer.vue` 标题栏加入拖拽把手与 pointer 事件处理，用偏移量平移抽屉并做视口钳制、排除操作按钮区域；验证方式为拖拽与视口边界的页面观察
- [x] 2.2 在标题栏加入「复位右侧」入口，并在窗口 resize 时钳制越界偏移；验证方式为复位与缩放后页面观察，确认消息流、输入区与业务页面交互不受影响
- [x] 2.3 补充 `AgentDrawer` 拖拽偏移钳制与复位行为的单元测试一次，确认不中断运行中对话与待确认动作状态

## 3. 工作台字号提升

- [x] 3.1 在工作台样式中定义统一字号变量（正文基准 14px、下限 12px），把 `WorkbenchView.vue`、`WorkbenchLayout.vue` 及 `views/workbench/components/**` 中全部 10/11px 提到 12px、正文 12px 提到变量值；用 `grep` 静态检查确认工作台范围内无 10px / 11px 声明
- [x] 3.2 调整 216px 侧栏与密集课次卡片的 padding 与最小列宽，避免文字换行裁切或按钮重叠；验证方式为常见桌面宽度下的页面抽查

## 4. 浅色与深色主题切换

- [x] 4.1 新增主题 store（light/dark，localStorage 持久化）并在 `main.ts` 挂载前同步应用 `html.dark` 与 Element Plus 暗色 CSS，避免首屏闪屏；验证方式为刷新与重新登录后主题保持的页面观察
- [x] 4.2 在 `styles/variables.css` 中补齐 `html.dark` 下的 `--el-*` 与 `--css-*` 派生变量，在 `WorkbenchLayout.vue` 中补齐 `html.dark .wbv-shell` 的 `--wbv-*` 变量，并清理 `AppSwitcher.vue` 与工作台组件剩余裸 hex；用全局 `grep` 静态检查确认组件样式无裸 hex
- [x] 4.3 在 `AccountMenu.vue` 下拉增加主题切换入口，切换时保持当前页面状态、未提交输入与助手运行；验证方式为切换与切回的页面观察
- [x] 4.4 使管理后台首页 ECharts 图表配色跟随主题变化（由 `--el-*` 派生并在切换时更新），验证方式为深浅切换后图表可读性的页面观察

## 5. 管理后台首页与趋势图表

- [x] 5.1 后端新增 `POST /api/dashboard/trend`（`endMonth` 必填 YYYY-MM，近 6 个月排课节数 / 已完成节数 / 实际收入），复用 `LessonQuery.LIVE` / `TAUGHT` 与 `BillStatus.PAID` 口径并按教师归属过滤；验证方式为单个月份与非法参数的接口调用检查
- [x] 5.2 新增趋势 VO 与前端 `api/dashboard.ts` 类型/请求封装，核对空月份返回 0 且序列固定 6 条；验证方式为对应后端 service 单测一次
- [x] 5.3 安装 `echarts` 并按需引入折线、柱状、饼图模块，在 `DashboardView.vue` 替换手写 CSS 条形图，呈现近 6 个月排课/完成趋势、收入趋势、状态分布与学生课时排行，保留四项指标与最近课次；验证方式为接口成功与失败重试、空态的页面观察
- [x] 5.4 将 `/admin/analytics` 菜单与页面标题改为「首页」，确认 `/admin` 默认落地到该页，月份切换后四项指标、分布、排行、最近课次与 6 个月趋势同步刷新；验证方式为月份切换页面观察

## 6. 助手结构化候选选择卡

- [x] 6.1 服务端在 `meta_json.clarification` 写入可选 `selectionMode`（SINGLE / MULTIPLE，按来源工具批量参数特征判定），保持 `AgentClarificationLoader.parse` 对旧元数据兼容；验证方式为澄清候选加载相关单测一次
- [x] 6.2 前端在 `AgentMessageList.vue` 中解析 `meta.clarification`，新增单选/复选候选卡组件（含提交、空选禁用、过期与失败提示），提交仅走既有 `agent.sendMessage` 结构化追问，不触发业务写操作；验证方式为单选、多选、过期三类场景的页面观察与组件单测一次

## 7. 集成口径检查

- [x] 7.1 核对 `openspec/specs/ui-theme-baseline/spec.md` 与 `openspec/specs/agent-assistant-ui/spec.md` 在归档后与新增行为一致，确认本 change 的 `openspec validate` 通过；归档由后续流程执行，本项仅做静态校验
