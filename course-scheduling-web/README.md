# course-scheduling-web — 前端技术架构

Vue 3 + TypeScript + Vite 6 单页应用，一套工程两个路由区：管理后台 `/admin` 与 Web 工作台 `/workbench`，共用统一外壳（顶栏日期 + 主题切换 + 账户菜单，左侧栏按当前区域切菜单）。只请求同源相对路径 `/api/**`、`/uploads/**`，开发期由 Vite 代理、生产由 Nginx 反代。

## 技术栈

| 关注点 | 选型 |
| --- | --- |
| 框架 / 构建 | Vue 3.5（`<script setup>`） + Vite 6 + TypeScript 5.7（`vue-tsc --noEmit` 严格类型检查） |
| 路由 / 状态 | vue-router 4.5（`createWebHistory(import.meta.env.BASE_URL)`） + Pinia 3 |
| UI | Element Plus 2.9（全站统一 default 尺寸）+ `@element-plus/icons-vue`；AI 对话组件 `vue-element-plus-x` |
| 图表 / 导出 | ECharts 6（驾驶舱与看板）、exceljs 4（收费单 / 课次 / 学生导出） |
| 其它 | axios 1.7（统一请求层）、markdown-it（助手消息渲染） |
| 测试 | Vitest 3 + `@vue/test-utils` + jsdom，测试文件与源码同目录 `__tests__/*.spec.ts` |

## 目录结构

```text
src/
├─ api/             按领域拆分的接口封装（auth/student/schedule/lesson/billing/workbench/dashboard/slot/subject/oplog/file/meta/feedback/agent）＋ request.ts 请求层
├─ components/      公共组件：AppSidebar、AppSwitcher、TopbarActions、AccountMenu、StatusTag、StatCard、MonthSwitcher、ImageUpload、OpConfirmDialog、OperationTimeline、LessonActionButtons、OnboardingChecklist、agent/*、lesson/*、feedback/*
├─ composables/     usePagination（列表分页）、useScheduleDraft（排课草稿）、useCountUp（数字滚动）
├─ layouts/         AdminLayout（管理后台壳）、WorkbenchLayout（工作台壳）
├─ router/          routes.ts 路由表、guards.ts 路由守卫、index.ts
├─ stores/          auth / enums / dicts / subjects / regions / theme / agent / agentContext
├─ styles/          全局样式与主题变量（浅色 + 深色驾驶舱，由 html.dark 驱动）
├─ types/           API 与领域模型类型
├─ utils/           日期、金额、时长、表单校验、tokenStorage、sourceClient 等
└─ views/
   ├─ auth/          LoginView（登录 / 注册切换）
   ├─ admin/         DashboardView、StudentsView、PausedStudentsView、ScheduleView、LessonsView、SlotsView、BillsView、RefundsView、OperationLogsView、SubjectsView、feedback/FeedbackInboxView
   └─ workbench/     WorkbenchView + cockpit/、components/、workbenchLogic.ts（驾驶舱 / 今日课程 / 月度概况 / 月度明细 / 学生与课程）
```

## 路由与布局

| 路径 | 区域 | 说明 |
| --- | --- | --- |
| `/login` | auth | 公开页，登录 / 注册切换（`?mode=register`） |
| `/admin/analytics` | admin | 首页：按月汇总指标、趋势图、状态分布、学生排行、最近课次；首次登录展示「新手指引」清单 |
| `/admin/students`、`paused`、`schedule`、`lessons`、`slots` | admin | 教务：学生管理、停课与待复课、排课管理、课次管理、时段模板 |
| `/admin/bills`、`refunds` | admin | 账务：收费单、退费单 |
| `/admin/operation-logs` | admin | 操作记录全局查询 |
| `/admin/subjects`、`feedback-inbox` | admin | 学科只读展示、开发者收件箱 |
| `/workbench` | workbench | 工作台：`?view=today` 切今日课程（默认驾驶舱），月度概况 / 月度明细 / 学生与课程按需加载；页头「进入今日课程」 |

- 根路径 `/` 重定向 `/admin/analytics`；未匹配路径回首页；路由 `meta` 声明 `title` / `desc` / `public` / `area`，`guards.ts` 负责登录态校验与 `redirect` 回跳。
- 外壳统一：`AppSwitcher` 在「工作台 / 管理后台」间切换并记住最近访问的管理页（`sessionStorage` 键 `css:lastAdminPath`）；侧栏菜单按区域定义在 `AppSidebar`（ADMIN_GROUPS / WORKBENCH 菜单），不出现「进入管理后台」跳链。
- 主题：`stores/theme.ts` 默认深色驾驶舱，显式存过 `'light'` 才回浅色（`localStorage` 键 `css-ui-theme`），`html.dark` 同时驱动自定义变量与 Element Plus 暗色变量。

## 数据层

- `api/request.ts` 是唯一 axios 实例：`baseURL = VITE_API_BASE || '/api'`，默认 15s 超时、上传 60s；请求拦截器统一注入 `X-Source-Client`（按当前区域取 `web-admin` / `web-workbench`）与 `Authorization: Bearer <token>`，并清理空查询参数 `cleanParams`。
- 统一响应体 `{code, message, data}`：`code !== 0` 抛 `ApiError`（`api/error.ts` 带 `code` / `data` / `httpStatus`，`code=40001` 且带 `fieldErrors` 时供表单回填字段错误）；`401 / 40101` 走并发共享的令牌刷新并只重放一次原请求，失败则清会话跳登录。单请求可用 `meta: { skipAuth, silentError, skipRefresh, skipUnauthorized }` 控制行为。
- 字典 / 枚举 / 学科 / 行政区划由 `stores/enums`、`dicts`、`subjects`、`regions` 缓存，登录后统一加载；`stores/auth.ts` 管令牌与当前教师。

## 交互与页面约定

- 列表页统一：筛选栏 + 分页（`usePagination`，分页器带 background）+ 行内 link 操作与「更多」下拉；详情走右侧抽屉（档案 + Tab + 操作记录时间线）；状态变更、收款、退款、取消课次等统一走「操作确认弹窗」（备注 + 图片上传，`OpConfirmDialog` + `ImageUpload`）。
- 排课页：以统一课次数据集驱动整月月历，拖拽排课、调课、取消、顺延补课、复制上月、按周重复都落到同一份草稿（`useScheduleDraft`）；保存弹窗只确认顺延清单。
- 表格页采用 `.panel-fill` + 内部滚动表格，表头与筛选固定、分页固定底部；空态 / 加载 / 错误用组件呈现，不用大面积彩色提示条。
- 教师助手：`components/agent/*` 提供入口与右侧抽屉，状态在 `stores/agent.ts`，接口在 `api/agent.ts`。只消费服务端 SSE 预览事件，写操作由教师点卡片「确认执行」（只传 `expectedRevision`）；抽屉 / 事件流只在本地区域生效，离开页面只停本地订阅；页面上下文只发送白名单字段（见 `docs/design/api-contract.md` §17）。

## 构建与部署

```bash
pnpm install --frozen-lockfile
pnpm dev        # 开发服务器 http://127.0.0.1:19399（strictPort）
pnpm typecheck  # vue-tsc --noEmit
pnpm test       # Vitest 单元测试
pnpm build      # npm run gen && vue-tsc --noEmit && vite build，产物在 dist/
```

- **开发代理**：`vite.config.ts` 把 `/api`、`/uploads` 代理到 `process.env.VITE_PROXY_TARGET || "http://47.116.35.76:10097/"`（远程环境）。本机联调本地后端时显式指定：`VITE_PROXY_TARGET=http://127.0.0.1:8080 pnpm dev`。
- **子路径**：开发 base 为 `/`；生产构建 `base` 自动切 `/web/courseSchedulingWeb/`，路由与资源都带该前缀，dist 整个文件夹放到 Nginx html 的 `web/courseSchedulingWeb/` 下（见 `deploy/nginx.conf`）。
- **产物优化**：`manualChunks` 把 vue 系、element-plus、axios 独立分包；生产 `esbuild` 去 `console` / `debugger`；`target: es2020`、CSS 分包、≤4KB 资源内联、hash 文件名。配合 Nginx `gzip`，element-plus 929KB → gzip 约 300KB。
- **版本核对**：`pnpm build` 先执行 `scripts/genCommitId.js` 生成 `public/about.json`（`commitId` + `date`），线上访问 `/web/courseSchedulingWeb/about.json` 即可与 `git rev-parse HEAD` 比对。
- 环境文件：`.env.development` / `.env.production` 均为 `VITE_API_BASE=/api`；前端不配置后端绝对地址、不保存任何模型密钥或 baseUrl。

## 测试与规范

- 测试覆盖：请求层与 401 处理、stores、路由守卫、排课棋盘 / 拖拽 / 草稿与选择持久化、工作台与课次操作、账务页、公共组件、金额 / 时长 / 日期 / 表单等工具函数与文案边界。执行 `pnpm test`，明细见 [`.sdd/self-test-report.md`](../.sdd/self-test-report.md)。
- 输入治理：所有文本输入按后端 `@Size` 设 `maxlength` + `clearable` + `show-word-limit`；表单校验与服务端字段错误回填统一走 `utils/form`。
- 列表治理：查询带请求序号防竞态、失败清空列表与总数、条件变化重置分页；异步写操作先置 loading 防重入。
- 设计口径与字段联调见 [docs/design/frontend-design.md](../docs/design/frontend-design.md)。
