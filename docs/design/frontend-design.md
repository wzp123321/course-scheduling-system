# 前端详细设计（frontend-design）

> 上游依据：`openspec/changes/course-core-design/design.md`（D11 前端结构与拖拽、D12 接口与错误约定；本文只引用编号不复述理由）、`openspec/changes/course-core-design/specs/*/spec.md`、`docs/PRD.md`、`docs/design/api-contract.md`（冻结版 v1.0，47 个端点，下文简称「契约 §x」）、`prototype/index.html`（页面结构、菜单分组、文案与视觉基线）。
> 定位：文件 / 组件 / composable / 函数级实现锚点，供并行编码直接按锚点落文件。技术基线：Vue 3 + TypeScript + Vite + Element Plus + Pinia + vue-router；单工程两路由区 `/admin`、`/workbench`；拖拽用原生 HTML5 `dragstart / dragover / drop`（不引入 `vue-draggable-next`）；包管理 pnpm；Node v22 / pnpm 10；代码根 `course-scheduling-web/`（与 `course-scheduling-server/` 平级）。
> 标注约定：契约 / spec 已确定的口径直接写来源章节；**凡标注「设计拟稿」的条目是本文给出的界面默认值（字符上限、分页条数、防抖时长、默认月份、文案等），不属于需求条款，实现时可按需微调。**

目录：§1 工程基线 · §2 路由与布局 · §3 公共层 · §4 页面设计 · §5 单测 · §6 任务对照 · §7 波次建议 · §8 待确认项

---

## 1. 工程基线与目录结构

### 1.1 技术基线

| 项              | 取值                                                 | 说明                                  |
| --------------- | ---------------------------------------------------- | ------------------------------------- |
| 运行时 / 包管理 | Node v22 / pnpm 10                                   | 锁文件 `pnpm-lock.yaml`               |
| 框架            | Vue 3.5.x（`<script setup lang="ts">`）              | 组合式 API                            |
| 语言 / 类型检查 | TypeScript 5.7.x / vue-tsc 2.2.x                     | `strict: true`                        |
| 构建            | Vite 6.x + `@vitejs/plugin-vue` 5.x                  | dev 端口 5173                         |
| UI              | Element Plus 2.9.x + `@element-plus/icons-vue` 2.3.x | 中文 locale `zh-cn`；图标按需 import  |
| 状态 / 路由     | Pinia 3.x / vue-router 4.5.x                         | history 模式                          |
| HTTP            | axios 1.7.x                                          | 见 §3.1 选型理由                      |
| 单测            | Vitest 3.x + jsdom                                   | 仅 composable / 工具单测（任务 6.10） |
| 样式            | 原生 CSS（不引入 sass）                              | 设计 token 对齐原型（§1.8）           |

### 1.2 目录结构（`course-scheduling-web/`）

```text
course-scheduling-web/
├─ index.html                           # 挂载点 #app，标题「课时管理」
├─ package.json
├─ pnpm-lock.yaml
├─ vite.config.ts                       # 代理 /api、/uploads；别名 @；vitest 配置
├─ tsconfig.json
├─ tsconfig.node.json                   # vite.config.ts 的 Node 侧类型
├─ .env.example                         # VITE_API_BASE=/api
├─ .env.development                     # VITE_API_BASE=/api
├─ .env.production                      # VITE_API_BASE=/api
├─ .gitignore                           # node_modules / dist / .env.local
├─ nginx.conf                           # 部署示例（任务 8.3，见 §1.7）
└─ src/
   ├─ main.ts                           # 创建 app、pinia、router、ElementPlus(zh-cn)、注册 401 处理器
   ├─ App.vue                           # <router-view/> + <ProfileGuideDialog/>（全局首次登录画像引导）
   ├─ env.d.ts                          # vite/client 类型 + ImportMetaEnv
   ├─ router/
   │  ├─ index.ts                       # createRouter(createWebHistory) + 安装 guards
   │  ├─ routes.ts                      # 路由表（§2.1）
   │  └─ guards.ts                      # 全局前置守卫、title 设置、区域标记 setClientArea
   ├─ layouts/
   │  ├─ AdminLayout.vue                # 管理后台布局壳（深色侧栏 208px + 顶栏 52px）
   │  └─ WorkbenchLayout.vue            # 工作台布局壳（浅色顶栏 + 单栏内容）
   ├─ styles/
   │  ├─ index.css                      # @import variables/element/layout
   │  ├─ variables.css                  # :root 设计 token（§1.8）
   │  ├─ element.css                    # Element Plus 变量与组件覆写（对齐原型）
   │  └─ layout.css                     # 原型通用类：.panel/.stat/.filters/.op-links/.cell-*/.hint-box 等
   ├─ api/
   │  ├─ request.ts                     # axios 实例、拦截器、request.get/post/put/delete、setUnauthorizedHandler
   │  ├─ error.ts                       # ApiError、isFieldValidationError、toFieldErrorMap
   │  ├─ auth.ts                        # 端点 1–5（注册/登录/教师/改密）
   │  ├─ meta.ts                        # 端点 6（枚举字典）
   │  ├─ subject.ts                     # 端点 7
   │  ├─ student.ts                     # 端点 8–18
   │  ├─ slot.ts                        # 端点 19–23
   │  ├─ lesson.ts                      # 端点 24–31
   │  ├─ schedule.ts                    # 端点 32–33
   │  ├─ billing.ts                     # 端点 34–42（收费单/退费单/未挂账退款）
   │  ├─ file.ts                        # 端点 43（上传）
   │  ├─ dashboard.ts                   # 端点 44
   │  └─ workbench.ts                   # 端点 45–47
   ├─ types/
   │  ├─ index.ts                       # 统一 re-export
   │  ├─ common.ts                      # ApiResponse/PageResult/AttachmentVO/OperationLogVO/EnumItem…
   │  ├─ teacher.ts                     # TeacherVO/LoginResultVO/请求体
   │  ├─ subject.ts                     # SubjectVO
   │  ├─ slot.ts                        # SlotVO/SlotSaveReq
   │  ├─ student.ts                     # Student*VO/请求体/WithdrawSettlementVO
   │  ├─ lesson.ts                      # Lesson*VO/请求体/LessonNoteVO
   │  ├─ schedule.ts                    # ScheduleGridVO/ScheduleChange/ScheduleSaveResultVO…
   │  ├─ billing.ts                     # Bill*/Refund*/RefundPending* VO 与请求体
   │  ├─ dashboard.ts                   # DashboardStatsVO
   │  └─ workbench.ts                   # Workbench* VO
   ├─ stores/
   │  ├─ auth.ts                        # token / teacher / profileCompleted，localStorage 持久化
   │  ├─ enums.ts                       # /api/meta/enums 缓存 + labelOf/options
   │  └─ subjects.ts                    # 学科字典缓存（enabled / all）
   ├─ composables/
   │  ├─ useScheduleDraft.ts            # 排课草稿（§4.6.8）
   │  ├─ usePagination.ts               # 分页表格封装（§3.6.9）
   │  └─ __tests__/
   │     ├─ useScheduleDraft.spec.ts    # 任务 6.10 单测（§5）
   │     └─ fixtures.ts                 # 测试用 ScheduleGridVO 构造器
   ├─ utils/
   │  ├─ money.ts                       # 分↔元、金额/区间格式化
   │  ├─ duration.ts                    # 分钟↔小时、时长文案
   │  ├─ time.ts                        # HH:mm 转分钟、区间重叠、时段文本
   │  ├─ date.ts                        # 纯字符串 YYYY-MM-DD / YYYY-MM 运算（不经过 new Date('YYYY-MM-DD')）
   │  ├─ form.ts                        # 通用校验规则、服务器字段错误映射
   │  ├─ debounce.ts                    # debounce(fn, wait)
   │  ├─ oplog.ts                       # OperationLogVO.extra 摘要文案
   │  ├─ billingText.ts                 # billSummaryText：收费单明细摘要（收费单列表 / 学生详情复用）
   │  ├─ tokenStorage.ts                # localStorage 读写（key: css.auth）
   │  ├─ sourceClient.ts                # 当前路由区 → web-admin / web-workbench
   │  └─ __tests__/                     # 可选：money.spec.ts、time.spec.ts
   ├─ components/
   │  ├─ OpConfirmDialog.vue            # 通用「备注 + 图片」确认弹窗（§3.6.1）
   │  ├─ ImageUpload.vue                # 图片上传（先传 /api/files/upload 取 id）
   │  ├─ StatusTag.vue                  # 状态标签（code → el-tag type + 文案；§3.6.3）
   │  ├─ OperationTimeline.vue          # 操作记录时间线
   │  ├─ StatCard.vue                   # 指标卡
   │  ├─ MonthSwitcher.vue              # 月份 ‹ › 切换
   │  ├─ StudentSelect.vue              # 学生远程搜索下拉（学生/课次/收费单/退费单筛选复用）
   │  ├─ AccountMenu.vue                # 顶栏账号区（修改密码 / 退出登录）
   │  ├─ ChangePasswordDialog.vue       # 修改密码弹窗
   │  ├─ ProfileGuideDialog.vue         # 首次登录画像引导弹窗（全局）
   │  └─ lesson/
   │     ├─ CompleteLessonDialog.vue    # 完成课次（课后记录 + 备注 + 图片）
   │     ├─ PartialLessonDialog.vue     # 部分上课（实上小时 + 少上/折价≈ + 备注 + 图片）
   │     ├─ CorrectLessonDialog.vue     # 后台纠错：改判为部分上课（实上时长 + 课后记录 + 备注 + 图片）
   │     └─ LessonNoteDialog.vue        # 课后记录补录 / 修改（POST / PUT）
   └─ views/
      ├─ auth/
      │  └─ LoginView.vue               # 登录 / 注册（同页切换）
      ├─ admin/
      │  ├─ DashboardView.vue           # 统计看板
      │  ├─ StudentsView.vue            # 学生管理
      │  ├─ SubjectsView.vue            # 学科管理（只读）
      │  ├─ SlotsView.vue               # 时段模板
      │  ├─ ScheduleView.vue            # 排课管理
      │  ├─ LessonsView.vue             # 课次管理
      │  ├─ BillsView.vue               # 收费单
      │  ├─ RefundsView.vue             # 退费单 + 未挂账退款
      │  ├─ students/
      │  │  ├─ StudentFormDialog.vue
      │  │  ├─ StudentPriceDialog.vue
      │  │  ├─ StudentActionDialog.vue
      │  │  ├─ StudentDetailDrawer.vue
      │  │  └─ WithdrawResultDialog.vue
      │  ├─ slots/
      │  │  └─ SlotFormDialog.vue
      │  ├─ lessons/
      │  │  └─ LessonDetailDrawer.vue
      │  ├─ schedule/
      │  │  ├─ StudentPool.vue
      │  │  ├─ ScheduleGrid.vue
      │  │  ├─ DeferredPool.vue
      │  │  ├─ DeferredConfirmDialog.vue
      │  │  ├─ ScheduleResultDialog.vue
      │  │  └─ useScheduleBoard.ts
      │  └─ billing/
      │     ├─ BillDetailBlock.vue      # 收费单明细/少上扣减/合计（列表展开行与详情弹窗复用）
      │     ├─ BillDetailDialog.vue
      │     └─ RefundDetailDialog.vue
      └─ workbench/
         ├─ WorkbenchView.vue           # 工作台页（/workbench，顶部三视图菜单切换）
         └─ components/
            ├─ TodayLessonsPanel.vue
            ├─ TodoPanel.vue
            ├─ MonthLessonsPanel.vue
            └─ MissedLessonsPanel.vue
```

### 1.3 `vite.config.ts` 要点

```ts
// course-scheduling-web/vite.config.ts
import { fileURLToPath, URL } from "node:url";
import vue from "@vitejs/plugin-vue";
import { defineConfig } from "vitest/config";

const BACKEND = "http://127.0.0.1:8080";

export default defineConfig({
  plugins: [vue()],
  resolve: { alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) } },
  server: {
    port: 5173, // 设计拟稿
    strictPort: true,
    proxy: {
      "/api": { target: BACKEND, changeOrigin: true },
      "/uploads": { target: BACKEND, changeOrigin: true },
    },
  },
  build: { outDir: "dist", sourcemap: false },
  test: {
    environment: "jsdom", // 提供 localStorage
    include: ["src/**/__tests__/**/*.spec.ts"],
  },
});
```

- 前端只请求同源相对路径 `/api/**`、`/uploads/**`：开发期由 Vite 代理到 `http://127.0.0.1:8080`，生产期由 Nginx 反代（§1.7）；**不**在代码里配置后端绝对地址。
- `base` 保持默认 `/`，构建产物资源路径绝对。
- `/uploads/**` 用于展示 `AttachmentVO.url`（契约 §1.6，相对路径）。

### 1.4 `package.json` 要点

```json
{
  "name": "course-scheduling-web",
  "private": true,
  "type": "module",
  "scripts": {
    "dev": "vite",
    "build": "vue-tsc --noEmit && vite build",
    "preview": "vite preview",
    "typecheck": "vue-tsc --noEmit",
    "test": "vitest run",
    "test:watch": "vitest"
  },
  "dependencies": {
    "@element-plus/icons-vue": "^2.3.1",
    "axios": "^1.7.9",
    "element-plus": "^2.9.1",
    "pinia": "^3.0.1",
    "vue": "^3.5.13",
    "vue-router": "^4.5.0"
  },
  "devDependencies": {
    "@vitejs/plugin-vue": "^5.2.1",
    "@vue/test-utils": "^2.4.6",
    "jsdom": "^26.0.0",
    "typescript": "~5.7.3",
    "vite": "^6.0.7",
    "vitest": "^3.0.4",
    "vue-tsc": "^2.2.0"
  }
}
```

- 依赖清单锁定：**不装** `vue-draggable-next` / `sortablejs`（D11：原生 HTML5 拖拽）；不装 UI 框架、不装 sass、不装图表库。
- `pnpm build` = `vue-tsc --noEmit` 类型检查通过 + `vite build` 产出 `course-scheduling-web/dist`（任务 1.4、3.5、5.5、6.10、7.1、7.4、8.3 的验证命令）。

### 1.5 `tsconfig.json` / `env.d.ts`

- `compilerOptions`：`target: ES2022`、`module: ESNext`、`moduleResolution: Bundler`、`lib: [ES2022, DOM, DOM.Iterable]`、`strict: true`、`noUnusedLocals: true`、`noUnusedParameters: true`、`jsx: preserve`、`isolatedModules: true`、`esModuleInterop: true`、`skipLibCheck: true`、`resolveJsonModule: true`、`types: ["vite/client"]`、`baseUrl: "."`、`paths: { "@/*": ["src/*"] }`；`include: ["src/**/*.ts", "src/**/*.d.ts", "src/**/*.vue"]`；`exclude: ["node_modules", "dist"]`。
- `tsconfig.node.json`：仅 `include: ["vite.config.ts"]`，`types: ["node"]`（可装 `@types/node` 作为 devDependency，设计拟稿）。
- `src/env.d.ts`：声明 `ImportMetaEnv { readonly VITE_API_BASE: string }`；`declare module '*.vue'` 由 vue-tsc 处理，无需手写。
- 路由 meta 扩展类型写在 `router/routes.ts`：`declare module 'vue-router' { interface RouteMeta { title?: string; desc?: string; public?: boolean; area?: 'auth' | 'admin' | 'workbench' } }`。

### 1.6 `.env` 约定

| 文件                         | 内容                 | 说明          |
| ---------------------------- | -------------------- | ------------- |
| `.env.example`（入库）       | `VITE_API_BASE=/api` | 模板          |
| `.env.development`（入库）   | `VITE_API_BASE=/api` | 走 Vite 代理  |
| `.env.production`（入库）    | `VITE_API_BASE=/api` | 走 Nginx 反代 |
| `.env.local`（`.gitignore`） | 个人覆盖             | 不入库        |

- 仅 `VITE_` 前缀变量会暴露到浏览器，禁止放密钥；契约无跨域需求，API 基址统一 `/api`。`request.ts` 以 `import.meta.env.VITE_API_BASE || '/api'` 作为 axios `baseURL`，各 api 模块写资源路径（如 `/auth/login`、`/students/${id}`）。

### 1.7 构建与部署（任务 8.3 前端部分）

1. 构建：在 `course-scheduling-web/` 下 `pnpm install` → `pnpm build` → 产物 `course-scheduling-web/dist/`（`index.html` + `assets/`）。
2. 部署：将 `course-scheduling-web/dist/` 内容拷到 Nginx 静态目录（示例 `/usr/share/nginx/html`）；Nginx 配置模板写入 `course-scheduling-web/nginx.conf`：

```nginx
server {
    listen 80;
    server_name _;

    root /usr/share/nginx/html;          # 拷贝 course-scheduling-web/dist 内容到此处
    index index.html;

    location / {
        try_files $uri $uri/ /index.html; # history 路由回退：/admin、/workbench 直接刷新可用
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8080; # 不带尾斜杠：原样转发 /api/...
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        client_max_body_size 6m;          # 上传单文件 ≤ 5 MB（契约 §12.1），留余量
        proxy_read_timeout 60s;
    }

    location /uploads/ {
        proxy_pass http://127.0.0.1:8080; # 附件静态映射由后端提供
    }

    gzip on;
    gzip_types text/plain text/css application/javascript application/json image/svg+xml;
}
```

3. 验收（对应任务 8.3）：`/admin`、`/workbench` 可直接访问与刷新；`/api/**` 正确反代（登录、枚举可用）；`/uploads/**` 图片可访问；上传 5 MB 图片不被 Nginx 413 拦截。

### 1.8 视觉基线（值源 = `--el-*`）

样式值源分三层，规则固定：

| 层             | 文件                                                | 允许写什么                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| -------------- | --------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 主题定义层     | `styles/variables.css`                              | 唯一允许出现裸 hex 的文件：`:root` 下定义 `--el-color-primary` 及阶梯（主色 `#2b62e6`）、语义色 `--el-color-{success,warning,danger}` 及阶梯（成功 `#1a8f5a`、警告 `#a55a00`、危险 `#d03050`）、文本四档、边框三档、填充、`--el-bg-color-page`、`--el-border-radius-base: 4px`、`--el-font-size-base: 13px`；Element Plus 没有对应变量的深色侧栏壳 token `--css-sidebar-*`（底色 `#1d2129`、文字 `#a9aeb8`、组标题 `#606673`、悬停 `#2a2f3a`）与布局尺寸 token（侧栏 208px、顶栏 52px、内容区 max-width 1500px）也定义在这里 |
| 组件主题层     | `styles/element.css`                                | 只在组件根选择器上赋值 `--el-*` 变量（`.el-table` 的表头底色 / 边框 / 行 hover / 字号，`.el-card` 边框，`.el-dialog` 圆角与标题字号，`.el-drawer` 内边距，`.el-descriptions` 标签底色，`.el-message-box` 圆角）；不写 `background` / `border` / `padding` 等外观属性，不写 `:deep()` 与 `!important`                                                                                                                                                                                                                         |
| 布局与组件样式 | `styles/layout.css` 与各 `.vue` 的 `<style scoped>` | 只用 `var(--el-*)` / `var(--css-*)`，零裸 hex、零 `rgba()`、零渐变、零重阴影；面板圆角 6px、控件圆角不超过 `--el-border-radius-base`（4px）；不用 `:deep()` / `!important` 覆写组件内部外观，自定义高亮用独立类名（如 `.el-table .agent-guided-lesson > td.el-table__cell`）表达                                                                                                                                                                                                                                             |

其余约定：

- 图标统一用 `@element-plus/icons-vue` 的 `el-icon` 包裹，不手写 `<svg>`。
- AI 对话消息流与输入用 `vue-element-plus-x` 的 `BubbleList` / `Bubble` / `XSender`（按需 import，不全局注册），不另造气泡与输入框；右下角悬浮入口保留悬浮位置，视觉用 `--el-color-primary` 扁平样式与主题圆角。
- 卡片用 `el-card`（`shadow="never"`）或原型 `.panel`（白底 + `1px solid var(--el-border-color-light)` + 6px 圆角，**无阴影**）。
- 工作台首页以 `el-tabs` 视图菜单切换「今日」「本月排课」「上月漏点」，默认进入「今日」，同一时刻仅呈现当前视图内容；指标区仅在「今日」视图内，用 `el-card` + `el-statistic`（今日已点 / 总数、待办）+ `el-progress`（今日进度）呈现，失败态显示说明与「重试」按钮；不使用深色渐变背景、装饰性小标题或手写 SVG 进度环，不新增页面级标题区。

原型通用类原样迁入 `layout.css`（类名一致，组件直接复用）：`.login-page/.login-box`、`.panel/.panel-head(.br)/.panel-title/.panel-sub/.panel-foot/.filters`、`.stats/.stat/.stat-label/.stat-value/.stat-foot`、`.op-links/.link-btn/.op-divider`、`.cell-strong/.cell-sub/.num/.muted/.push/.danger-text`、`.hint-box/.task-tip/.empty-line`、`.drawer-title/.drawer-sec/.drawer-sec-title`、`.expand/.exp-row(.total)`、`.wb-grid/.today-item/.todo-sec/.todo-item`、`.sched-bar/.sched-wrap/.sched-side/.side-panel/.side-head/.side-body/.side-tip/.pool-chip(.mk/.placed)`、`.grid-wrap/table.tgrid/.chip(.done/.part/.mk/.draggable/.conflict)/.mktag/.cx`、`.log-title/.log-desc/.log-meta`、`.bar-row` 等。图片上传缩略图卡片 84×84（原型 `<style>` 片段）。

---

## 2. 路由与布局

### 2.1 路由表（`router/routes.ts`，全部组件 `() => import(...)` 异步加载）

| 路径                    | name              | 组件                                | meta                                                                                                              | 布局            | 说明                                                         |
| ----------------------- | ----------------- | ----------------------------------- | ----------------------------------------------------------------------------------------------------------------- | --------------- | ------------------------------------------------------------ |
| `/`                     | —                 | redirect                            | —                                                                                                                 | —               | `redirect: '/admin/analytics'`（设计拟稿：登录后默认落地页） |
| `/login`                | `login`           | `views/auth/LoginView.vue`          | `{ public: true, area: 'auth', title: '登录' }`                                                                   | 无布局          | 登录/注册同页，`?mode=register` 切注册；`?redirect=` 回跳    |
| `/admin`                | `admin`           | `layouts/AdminLayout.vue`           | `{ area: 'admin' }`                                                                                               | 自身            | `redirect: '/admin/analytics'`；子路由见下                   |
| `/admin/analytics`      | `admin-dashboard` | `views/admin/DashboardView.vue`     | `{ title: '统计看板', desc: '按月汇总课次进度与实收' }`                                                           | AdminLayout     | 看板四项指标                                                 |
| `/admin/students`       | `admin-students`  | `views/admin/StudentsView.vue`      | `{ title: '学生管理', desc: '单价按「学生 + 学科」记录；暂停 / 结课 / 退课在档案上操作，每次变更留痕' }`          | AdminLayout     | 学生档案、收费标准、状态操作                                 |
| `/admin/schedule`       | `admin-schedule`  | `views/admin/ScheduleView.vue`      | `{ title: '排课管理', desc: '按学科整月排课；拖入月历格子即排课，保存时统一校验冲突并同步收费单' }`               | AdminLayout     | 月历拖拽排课                                                 |
| `/admin/lessons`        | `admin-lessons`   | `views/admin/LessonsView.vue`       | `{ title: '课次管理', desc: '按时间查看全部学科课次；纠错仅限已完成、部分上课与请假之间互改；支持补录课后记录' }` | AdminLayout     | 列表/详情/纠错/补录                                          |
| `/admin/slots`          | `admin-slots`     | `views/admin/SlotsView.vue`         | `{ title: '时段模板', desc: '月历列头使用的时段；修改只影响以后排课，已排课次保留当时的时间快照' }`               | AdminLayout     | 时段增删改/排序                                              |
| `/admin/bills`          | `admin-bills`     | `views/admin/BillsView.vue`         | `{ title: '收费单', desc: '每生每月一张，内部分学科明细；金额 = 各科节数 × 单价快照 − 上月少上折价' }`            | AdminLayout     | 收费单列表/明细/已收/撤销                                    |
| `/admin/refunds`        | `admin-refunds`   | `views/admin/RefundsView.vue`       | `{ title: '退费单', desc: '退课整退结算生成；未挂账的少上折价线下转账后在此处理' }`                               | AdminLayout     | 上半：未挂账退款；下半：退费单                               |
| `/admin/subjects`       | `admin-subjects`  | `views/admin/SubjectsView.vue`      | `{ title: '学科管理', desc: '学科由系统统一开通，当前仅语文；暂不支持在此增删改' }`                               | AdminLayout     | 只读列表                                                     |
| `/workbench`            | `workbench`       | `layouts/WorkbenchLayout.vue`       | `{ area: 'workbench' }`                                                                                           | 自身            | 工作台壳；子路由 `index`                                     |
| `/workbench`（子 `''`） | `workbench-home`  | `views/workbench/WorkbenchView.vue` | `{ title: '今日工作台', desc: '今天要上的课与本月待办' }`                                                         | WorkbenchLayout | 今日课表/本月排课/上月漏点/待办                              |
| `/:pathMatch(.*)*`      | `not-found`       | redirect                            | —                                                                                                                 | —               | `redirect: '/'`（由守卫再分流登录页）                        |

- 路由 `meta.title` 在 `router.afterEach` 中写入 `document.title = \`${to.meta.title ?? ''} · 课时管理\``。
- `AdminLayout` 内部页面标题/副标题取 `route.meta.title / route.meta.desc`（原型顶栏样式 `.hd-title/.hd-desc`）。

### 2.2 路由守卫与首次登录画像引导（`router/guards.ts`）

```ts
// 伪代码：router.beforeEach(async (to) => { ... })
setClientArea(to.path.startsWith("/workbench") ? "workbench" : "admin"); // 任何请求发出前先标记路由区
const auth = useAuthStore();
if (to.meta.public) {
  if (auth.isLoggedIn) return safeRedirect(to.query.redirect); // 已登录访问 /login → 回 redirect 或 /admin/analytics
  return true;
}
if (!auth.isLoggedIn) {
  return {
    name: "login",
    query: to.fullPath && to.fullPath !== "/" ? { redirect: to.fullPath } : {},
  };
}
// 已登录进入业务路由：确保画像已加载 + 枚举字典已缓存（均失败不阻塞进入，请求层统一报错）
await Promise.allSettled([
  auth.ensureTeacher(),
  useEnumsStore().ensureLoaded(),
]);
return true;
```

- `safeRedirect(raw)`：仅接受以 `/` 开头且不以 `//` 开头、且不是 `/login` 的站内路径，否则返回 `/admin/analytics`（设计拟稿：登录后默认落地页）。
- 未登录访问 `/admin/*`、`/workbench` → `{ name: 'login', query: { redirect: to.fullPath } }`；登录/注册成功后 `router.replace(safeRedirect(route.query.redirect))` 回到原路由（任务 2.4）。
- 首次登录画像引导：`App.vue` 常驻 `<ProfileGuideDialog />`；显示条件 `auth.isLoggedIn && auth.teacher !== null && !auth.profileCompleted`（登录 / 注册响应 `profileCompleted=false` 时自动弹出）；保存成功后 `auth.setTeacher(teacher)` → `profileCompleted=true` → 自动关闭（组件详细规格见 §3.7.3）。**不**在守卫里拦截，避免无画像时无法进入任何页面。
- 401 处理：`main.ts` 调用 `setUnauthorizedHandler(...)`：清 auth（token/teacher/localStorage）→ 当前不在登录页则 `router.replace({ name: 'login', query: { redirect: 当前 fullPath } })`，并提示一次「登录已失效，请重新登录」。

### 2.3 `AdminLayout.vue`（管理后台壳）

- 结构（对齐原型）：
  - `<el-aside width="208px" class="aside">`：`.brand`（蓝底方块 logo「课」+「课时管理」/「独立教师工作台」）→ `<el-menu class="side-menu" :default-active="route.path" @select="onSelect">` 按分组渲染 → 底部 `.aside-foot`「当前城市：{{ auth.teacher?.city || '未填写' }}」。
  - 右侧 `<el-container direction="vertical">`：`<el-header class="header" height="52px">` 左 `.hd-title`/`.hd-desc`（来自 `route.meta`），右 `.hd-date`（`todayCnLabel()`，如「2027年1月5日 周二」）+ `<AccountMenu />`；`<el-main class="main">` → `.page`（max-width 1500px）→ `<router-view />`。
- 菜单分组数据 `MENU_GROUPS`（**以原型实际菜单为准**；与任务描述的差异见 §8-Q3）：

| 分组   | 菜单项（label → 跳转 `to`，图标）                                                                                                                                  |
| ------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 工作台 | 今日工作台 → `/workbench`（`Odometer`，跨布局 `router.push`）                                                                                                      |
| 教务   | 学生管理 → `/admin/students`（`User`）；排课管理 → `/admin/schedule`（`Calendar`）；课次管理 → `/admin/lessons`（`Tickets`）；时段模板 → `/admin/slots`（`Clock`） |
| 账务   | 收费单 → `/admin/bills`（`Wallet`）；退费单 → `/admin/refunds`（`RefreshLeft`）                                                                                    |
| 数据   | 统计看板 → `/admin/analytics`（`DataAnalysis`）                                                                                                                    |
| 设置   | 学科管理 → `/admin/subjects`（`Collection`）                                                                                                                       |

- `onSelect(path: string)`：`router.push(path)`；菜单 `index` 即路径。图标从 `@element-plus/icons-vue` 显式 import。

### 2.4 `WorkbenchLayout.vue`（工作台壳）

- 结构：白底顶栏（height 52px，border-bottom `#e5e6eb`）：左 `.brand`（logo「课」+「课时管理 · 工作台」）+ 当前页标题「今日工作台」；右：`<el-button link type="primary" @click="router.push('/admin/analytics')">进入管理后台</el-button>` + `<AccountMenu />`。
- 主体：`.main`（底色 `#f4f5f7`）→ `.page`（max-width 1500px）→ `<router-view />`；**不使用**深色侧栏。
- 共用鉴权：与 `/admin` 同一 `auth` store、同一 `request.ts`；写请求 `X-Source-Client` 由当前路由区判定为 `web-workbench`（§3.1）。

### 2.5 顶栏账号区（`AccountMenu.vue`，两个布局复用）

- 展示：头像圆 `.u-avatar`（`auth.avatarChar`）、姓名 `auth.displayName`、`ArrowDown`；`el-dropdown trigger="click"`：
  - `修改密码`（command `pwd`）→ 打开 `<ChangePasswordDialog v-model="pwdVisible" />`；
  - `退出登录`（command `logout`，divided）→ `ElMessageBox.confirm('确定退出登录吗？', '退出登录', { type: 'warning', confirmButtonText: '退出', cancelButtonText: '取消' })` → `auth.logout()` → `router.replace({ name: 'login' })` → `ElMessage.info('已退出登录')`（契约无登出接口，仅清本地会话）。

---

## 3. 公共层

### 3.1 HTTP 请求层（`api/request.ts`、`api/error.ts`、`utils/tokenStorage.ts`、`utils/sourceClient.ts`）

**选型：axios。** 理由：需要请求/响应拦截器统一注入请求头、解包 `{code,message,data}`、统一 401 跳转与错误提示；需要上传进度（`onUploadProgress`）与超时/取消；原生 `fetch` 需自行实现上述全部能力且无超时语义。

**模块边界（避免循环依赖）**：`request.ts` 只依赖 `axios`、`element-plus`、`api/error.ts`、`utils/tokenStorage.ts`、`utils/sourceClient.ts`，**不 import** store 或 router；401 跳转通过 `setUnauthorizedHandler(fn)` 由 `main.ts` 注入。

```ts
// api/error.ts
export class ApiError extends Error {
  constructor(public code: number, message: string, public data: unknown = null, public httpStatus?: number) { super(message) }
  get fieldErrors(): FieldError[] { /* data 为 { fieldErrors: FieldError[] } 时返回，否则 [] */ }
  get isFieldValidation(): boolean { return this.code === 40001 && this.fieldErrors.length > 0 }
}
export function toFieldErrorMap(err: unknown): Record<string, string> | null  // ApiError 且 isFieldValidation → { [field]: message }，否则 null

// utils/tokenStorage.ts  —— localStorage key: 'css.auth'（设计拟稿），结构 { token: string; teacher: TeacherVO }
loadAuth(): PersistedAuth | null; saveAuth(v: PersistedAuth): void; clearAuthStorage(): void; getToken(): string | null

// utils/sourceClient.ts
type ClientArea = 'admin' | 'workbench'
setClientArea(area: ClientArea): void                 // 路由 before/afterEach 调用
getSourceClient(): 'web-admin' | 'web-workbench'      // 'workbench' → 'web-workbench'，其余（含登录页）→ 'web-admin'
```

**axios 实例**：`baseURL = import.meta.env.VITE_API_BASE || '/api'`，`timeout = 15000`（上传单独 60000，设计拟稿）。导出 `request.get<T>(url, config?) / post<T> / put<T> / delete<T>`，运行时返回**已解包**的 `data`；`RequestConfig = AxiosRequestConfig & { meta?: { skipAuth?: boolean; silentError?: boolean } }`（在 `request.ts` 内 `declare module 'axios'` 扩展 `AxiosRequestConfig.meta`）。

**请求拦截器**：

| 规则                            | 实现                                                                                                  |
| ------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `Authorization: Bearer <token>` | `getToken()` 非空且 `config.meta?.skipAuth !== true` 时写入（注册/登录传 `meta: { skipAuth: true }`） |
| `X-Source-Client`               | 所有请求都写入 `getSourceClient()`（契约 §1.5 要求全部写方法必带，GET 带上无害）                      |
| JSON / multipart                | 普通对象由 axios 自动 `application/json`；`FormData` 时删除 `Content-Type` 让浏览器生成 boundary      |
| Query 清洗                      | `cleanParams(obj)` 去掉 `undefined / null / ''`，`params` 仅传有效条件                                |

**响应拦截器（HTTP 200 分支）**：

| 条件                                      | 行为                                                                                                                                                         |
| ----------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| body 为 `{code: 0, ...}`                  | `return body.data`（解包）                                                                                                                                   |
| `code === 40101`                          | 调 `handleUnauthorized()`（清 token、跳登录、只提示一次），`reject(ApiError)`                                                                                |
| `code === 40001`                          | `ElMessage.error(message)`（`meta.silentError` 时跳过）；`reject(new ApiError(40001, message, body.data))`，调用方用 `toFieldErrorMap(err)` 回填表单字段错误 |
| 其他 `code !== 0`                         | `ElMessage.error(message)`（`meta.silentError` 时跳过）；`reject(new ApiError(code, message, body.data))`                                                    |
| body 不是统一包装体（如 Spring 默认 404） | `ElMessage.error('请求失败，请稍后重试')`；`reject(new ApiError(-1, ...))`                                                                                   |

**响应错误拦截器（HTTP 非 2xx / 网络错误）**：

| 条件                             | 行为                                                                                   |
| -------------------------------- | -------------------------------------------------------------------------------------- |
| `error.response?.status === 401` | `handleUnauthorized()`；`reject(ApiError(40101, '登录已失效，请重新登录', null, 401))` |
| `error.code === 'ECONNABORTED'`  | `ElMessage.error('请求超时，请稍后重试')`（`silentError` 跳过）；reject                |
| 无响应（网络断开）               | `ElMessage.error('网络异常，请检查网络后重试')`；reject                                |
| 其他 HTTP 状态                   | `ElMessage.error(\`请求失败（HTTP ${status}）\`)`；reject                              |

- `handleUnauthorized()`：`clearAuthStorage()` → 调注入的 `unauthorizedHandler`（清 Pinia auth + 跳 `/login?redirect=当前路径`）；模块级 `unauthorizedNotified` 标记保证并发 401 只提示一次（跳转登录页后由 `resetUnauthorizedNotified()` 重置，或 500ms 节流，设计拟稿）。
- 页面约定：业务错误提示已由请求层统一弹出，**页面不再重复 `ElMessage.error`**；仅需 `try/catch/finally` 处理 `loading` 复位、`40001` 字段回填与状态码分支（如 40103 原密码错误）。
- 上传单独封装在 `api/file.ts`：

```ts
// api/file.ts
export function uploadImage(
  file: File,
  onProgress?: (percent: number) => void,
): Promise<UploadResultVO> {
  const form = new FormData();
  form.append("file", file);
  return request.post<UploadResultVO>("/files/upload", form, {
    timeout: 60000,
    onUploadProgress: (e) => {
      if (e.total) onProgress?.(Math.round((e.loaded / e.total) * 100));
    },
  });
}
```

### 3.2 `stores/auth.ts`

```ts
export const useAuthStore = defineStore("auth", () => {
  const token = ref(loadAuth()?.token ?? "");
  const teacher = ref<TeacherVO | null>(loadAuth()?.teacher ?? null);

  const isLoggedIn = computed(() => !!token.value);
  const profileCompleted = computed(
    () => teacher.value?.profileCompleted ?? false,
  );
  const displayName = computed(
    () =>
      teacher.value?.name?.trim() || maskPhone(teacher.value?.phone) || "老师",
  ); // maskPhone: 138****8000
  const avatarChar = computed(() =>
    (teacher.value?.name?.trim() || "师").slice(0, 1),
  );

  function setAuth(r: LoginResultVO) {
    token.value = r.token;
    teacher.value = r.teacher;
    saveAuth({ token: r.token, teacher: r.teacher });
  }
  function setTeacher(t: TeacherVO) {
    teacher.value = t;
    if (token.value) saveAuth({ token: token.value, teacher: t });
  }
  function clearAuth() {
    token.value = "";
    teacher.value = null;
    clearAuthStorage();
  }
  async function login(req: LoginReq) {
    const r = await loginApi(req);
    setAuth(r);
    return r;
  }
  async function register(req: RegisterReq) {
    const r = await registerApi(req);
    setAuth(r);
    return r;
  }
  async function ensureTeacher(force = false) {
    if (!force && teacher.value) return teacher.value;
    const t = await getMe();
    setTeacher(t);
    return t;
  }
  async function fetchMe() {
    return ensureTeacher(true);
  } // App.vue onMounted 且已登录时调用（非阻塞）
  async function updateProfile(req: UpdateProfileReq) {
    const t = await updateProfileApi(req);
    setTeacher(t);
    return t;
  }
  function logout() {
    clearAuth();
  }
  return {
    token,
    teacher,
    isLoggedIn,
    profileCompleted,
    displayName,
    avatarChar,
    setAuth,
    setTeacher,
    clearAuth,
    login,
    register,
    ensureTeacher,
    fetchMe,
    updateProfile,
    logout,
  };
});
```

- 持久化：`setAuth / setTeacher` 写 `localStorage['css.auth']`；`clearAuth` 移除；刷新后由本地恢复 token 与 teacher，再由 `fetchMe()` 校准（401 自动走统一处理）。

### 3.3 `stores/enums.ts` 与 `stores/subjects.ts`

```ts
// stores/enums.ts —— 契约 §3.1：POST /api/meta/enums，前端不复制枚举定义
export const ENUM_NAMES = [
  "lessonStatus",
  "studentStatus",
  "courseStatus",
  "billStatus",
  "billItemType",
  "refundStatus",
  "refundPendingStatus",
  "originType",
  "deductionState",
  "sourceClient",
  "objectType",
  "operationAction",
  "gender",
  "scheduleChangeType",
  "scheduleConflictReason",
  "billGenerateAction",
  "deferredOutcome",
] as const;
export type EnumName = (typeof ENUM_NAMES)[number];

// state: dict: Partial<Record<EnumName, EnumItem[]>>, loaded: boolean, loadingPromise: Promise<void> | null
// getters:
//   items(name): EnumItem[]
//   options(name, opts?: { includeDerived?: boolean }): Array<{ label: string; value: string }>
//     过滤 derived===true 的项（lessonStatus.PAUSED_PENDING 仅 includeDerived:true 时保留，用于课次状态筛选）
//   labelOf(name, code: string | null | undefined): string     // 空 → ''；未命中 → 返回 code 兜底
//   actionLabel(code): string                                  // operationAction 的 label
// actions:
//   ensureLoaded(force = false): Promise<void>                 // 已 loaded 直接返回；并发调用复用 loadingPromise；失败重置 loadingPromise 以便重试
//   refresh(): Promise<void>                                   // force 拉取
```

- 加载时机：路由守卫对已登录目标 `await useEnumsStore().ensureLoaded()`（失败不阻塞）；页面/组件内用 `computed(() => enums.options('studentStatus'))` 响应式取选项。
- 展示优先用后端已给的 `statusLabel / actionLabel / reasonLabel / itemTypeLabel` 等字段，`labelOf` 仅作下拉与兜底。
- 类型 `EnumItem = { code: string; label: string; objectType?: string; derived?: boolean }`。

```ts
// stores/subjects.ts
// state: enabled: SubjectVO[], all: SubjectVO[], enabledLoaded: boolean, allLoaded: boolean
// actions: loadEnabled(force = false) → listSubjects({ enabledOnly: true })；loadAll(force = false) → listSubjects()；均缓存
```

- 使用方：排课页学科选择器、工作台学科切换、学生建档收费行、课次筛选用 `enabled`（课次筛选需历史学科时用 `all`）；学科管理页用 `loadAll(true)`。

### 3.4 `types/` 类型文件划分

通用约定：金额一律 `number`（整数**分**）；时长一律 `number`（整数**分钟**）；日期 `string`（`YYYY-MM-DD`）、月份 `string`（`YYYY-MM`）、时刻 `string`（`HH:mm`）、时间戳 `string`（`YYYY-MM-DD HH:mm:ss`）；ID 为 `number`（long）。字段名与契约逐字一致，不重命名。

`types/common.ts`（完整）：

```ts
export interface ApiResponse<T> {
  code: number;
  message: string;
  data: T;
}
export interface PageResult<T> {
  list: T[];
  total: number;
  page: number;
  size: number;
}
export interface PageQuery {
  page?: number;
  size?: number;
}
export interface FieldError {
  field: string;
  message: string;
}
export interface AttachmentVO {
  id: number;
  url: string;
}
export interface UploadResultVO {
  id: number;
  url: string;
  originalName: string;
  sizeBytes: number;
}
export interface EnumItem {
  code: string;
  label: string;
  objectType?: string;
  derived?: boolean;
}
export type EnumDict = Record<string, EnumItem[]>;
export interface OperationLogVO {
  id: number;
  objectType: string;
  objectTypeLabel: string;
  objectId: number;
  action: string;
  actionLabel: string;
  fromStatus: string | null;
  fromStatusLabel: string | null;
  toStatus: string | null;
  toStatusLabel: string | null;
  remark: string;
  extra: Record<string, unknown> | null;
  attachments: AttachmentVO[];
  actorId: number;
  actorName: string;
  sourceClient: string;
  sourceClientLabel: string;
  createdAt: string;
}
export type Option = { label: string; value: string };
```

`types/teacher.ts`：`TeacherVO { id; phone; name; city; profileCompleted: boolean; lastLoginAt: string | null; createdAt }`；`LoginResultVO { token: string; teacher: TeacherVO }`；`LoginReq { phone; password }`；`RegisterReq { phone; password; name?; city? }`；`UpdateProfileReq { name; city }`；`ChangePasswordReq { oldPassword; newPassword }`。

`types/subject.ts`：`SubjectVO { id; name; enabled: boolean; sortOrder; studentCount; priceMin: number | null; priceMax: number | null }`。

`types/slot.ts`：`SlotVO { id; name; startTime; endTime; plannedMinutes; sortOrder }`；`SlotSaveReq { name; startTime; endTime }`；`SlotSortReq { slotIds: number[] }`。

`types/student.ts`：

```ts
export type StudentStatus = "ACTIVE" | "PAUSED" | "CLOSED" | "WITHDRAWN";
export interface StudentPriceVO {
  subjectId: number;
  subjectName: string;
  unitPrice: number;
} // 分
export interface StudentListItemVO {
  id: number;
  name: string;
  gender: string;
  genderLabel: string;
  grade: string;
  status: StudentStatus;
  statusLabel: string;
  parentName: string;
  parentPhone: string;
  school: string;
  address: string;
  remark: string;
  prices: StudentPriceVO[];
  createdAt: string;
  updatedAt: string;
}
export interface StudentCourseVO {
  id: number;
  subjectId: number;
  subjectName: string;
  status: string;
  statusLabel: string;
  round: number;
  createdAt: string;
}
export interface StudentSummaryVO {
  taughtCount: number;
  completedCount: number;
  partialCount: number;
  pendingCount: number;
  pausedPendingCount: number;
  deferredPendingCount: number;
  liveLessonCount: number;
}
export interface StudentDetailVO extends StudentListItemVO {
  courses: StudentCourseVO[];
  summary: StudentSummaryVO;
}
export interface StudentListQuery extends PageQuery {
  keyword?: string;
  grade?: string;
  status?: StudentStatus;
}
export interface StudentPriceInput {
  subjectId: number;
  unitPrice: number;
} // 1..9999900 分
export interface StudentCreateReq {
  name: string;
  gender?: string;
  grade: string;
  address?: string;
  parentName?: string;
  parentPhone?: string;
  school?: string;
  remark?: string;
  prices: StudentPriceInput[];
}
export type StudentUpdateReq = Omit<StudentCreateReq, "prices">;
export interface StudentPriceUpdateReq {
  unitPrice: number;
}
export interface StudentStateReq {
  remark?: string;
  attachmentIds?: number[];
}
export interface StudentReopenReq extends StudentStateReq {
  prices: StudentPriceInput[];
}
export interface WithdrawSettlementVO {
  refunds: Array<{
    refundId: number;
    billId: number;
    billMonth: string;
    totalAmount: number;
  }>;
  cancelledBillIds: number[];
  recalculatedBills: Array<{
    billId: number;
    month: string;
    oldTotalAmount: number;
    newTotalAmount: number;
    items: BillItemVO[];
  }>;
  voidedLessonCount: number;
  offlineCollectLessons: Array<{
    lessonId: number;
    lessonDate: string;
    subjectId: number;
    subjectName: string;
    unitPrice: number;
  }>;
  refundPendingIds: number[];
}
export interface StudentStateResultVO {
  studentId: number;
  fromStatus: string;
  fromStatusLabel: string;
  toStatus: string;
  toStatusLabel: string;
  courseIds: number[];
  affectedLessonCount: number;
  settlement: WithdrawSettlementVO | null;
}
```

`types/lesson.ts`：

```ts
export type LessonStatus =
  | "PENDING"
  | "COMPLETED"
  | "PARTIAL"
  | "DEFERRED_PENDING"
  | "DEFERRED_SCHEDULED"
  | "RESCHEDULED"
  | "LEAVE"
  | "CANCELLED";
export interface LessonListItemVO {
  id: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  courseId: number;
  lessonDate: string | null;
  slotId: number | null;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  plannedMinutes: number;
  actualMinutes: number | null;
  shortMinutes: number;
  deductionState: string | null;
  deductionAmount: number;
  status: LessonStatus;
  statusLabel: string;
  pausedPending: boolean;
  originType: string;
  originTypeLabel: string;
  isMakeup: boolean;
  originLessonId: number | null;
  originLessonDate: string | null;
  billId: number | null;
  billMonth: string | null;
  remark: string;
  hasNote: boolean;
  createdAt: string;
  updatedAt: string;
}
export interface LessonNoteVO {
  lessonId: number;
  content: string;
  homework: string;
  feedback: string;
  createdAt: string;
  updatedAt: string;
}
export interface LessonDetailVO extends LessonListItemVO {
  note: LessonNoteVO | null;
  operationLogs: OperationLogVO[];
}
export interface LessonActionVO {
  lesson: LessonDetailVO;
  deferredLessonId: number | null;
  cancelledDeferredLessonId: number | null;
}
export interface LessonNoteInput {
  content?: string;
  homework?: string;
  feedback?: string;
}
export interface LessonListQuery extends PageQuery {
  month?: string;
  startDate?: string;
  endDate?: string;
  studentId?: number;
  keyword?: string;
  subjectId?: number;
  status?: LessonStatus | "PAUSED_PENDING";
  includeDead?: boolean;
}
export interface LessonCompleteReq {
  remark?: string;
  attachmentIds?: number[];
  note?: LessonNoteInput;
}
export interface LessonPartialReq extends LessonCompleteReq {
  actualMinutes: number;
}
export interface LessonLeaveReq {
  remark?: string;
  attachmentIds?: number[];
}
export interface LessonCorrectReq {
  targetStatus: "LEAVE" | "COMPLETED" | "PARTIAL";
  actualMinutes?: number;
  remark?: string;
  attachmentIds?: number[];
  note?: LessonNoteInput;
}
export type LessonNoteReq = LessonNoteInput;
// 弹窗通用目标（WorkbenchLessonVO / LessonListItemVO / LessonDetailVO 均可映射）
export interface LessonActionTarget {
  lessonId: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  lessonDate: string | null;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  plannedMinutes: number;
}
```

`types/schedule.ts`：

```ts
export interface GridLessonVO {
  id: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  status: string;
  statusLabel: string;
  pausedPending: boolean;
  originType: string;
  isMakeup: boolean;
  billId: number | null;
  slotStart: string;
  slotEnd: string;
}
export interface ScheduleCellVO {
  slotId: number;
  lesson: GridLessonVO | null;
}
export interface ScheduleDayVO {
  date: string;
  day: number;
  weekday: number;
  weekdayLabel: string;
  editable: boolean;
  cells: ScheduleCellVO[];
}
export interface DeferredCardVO {
  originLessonId: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  sourceMonth: string;
  plannedMinutes: number;
  slotName: string;
  createdAt: string;
}
export interface ScheduleGridVO {
  month: string;
  today: string;
  editable: boolean;
  editableFromDate: string | null;
  editableToDate: string | null;
  subject: { id: number; name: string };
  slots: SlotVO[];
  days: ScheduleDayVO[];
  students: Array<{
    id: number;
    name: string;
    grade: string;
    unitPrice: number;
  }>;
  deferred: DeferredCardVO[];
  deferredTotal: number;
}

export interface ScheduleChangeBase {
  clientId: string;
}
export interface ScheduleAddChange extends ScheduleChangeBase {
  type: "ADD";
  studentId: number;
  date: string;
  slotId: number;
}
export interface ScheduleMoveChange extends ScheduleChangeBase {
  type: "MOVE";
  lessonId: number;
  toDate: string;
  toSlotId: number;
}
export interface ScheduleRemoveChange extends ScheduleChangeBase {
  type: "REMOVE";
  lessonId: number;
}
export interface ScheduleUpdateChange extends ScheduleChangeBase {
  type: "UPDATE";
  lessonId: number;
  studentId?: number;
  date?: string;
  slotId?: number;
}
export interface ScheduleDeferMakeupChange extends ScheduleChangeBase {
  type: "DEFER_MAKEUP";
  originLessonId: number;
  date: string;
  slotId: number;
}
export type ScheduleChange =
  | ScheduleAddChange
  | ScheduleMoveChange
  | ScheduleRemoveChange
  | ScheduleUpdateChange
  | ScheduleDeferMakeupChange;
export type DraftChange =
  | ScheduleAddChange
  | ScheduleMoveChange
  | ScheduleRemoveChange
  | ScheduleDeferMakeupChange; // 排课页草稿仅用 4 类

export interface ScheduleSaveReq {
  subjectId: number;
  month: string;
  changes: ScheduleChange[];
}
export interface SavedChangeVO {
  clientId: string;
  type: string;
  lessonId: number | null;
  newLessonId: number | null;
  originLessonId: number | null;
}
export interface ConflictOccupantVO {
  studentId: number;
  studentName: string;
  lessonId: number;
  lessonDate: string;
  slotId: number;
  slotName: string;
  slotStart: string;
  slotEnd: string;
}
export interface ScheduleConflictVO {
  clientId: string;
  type: string;
  lessonId: number | null;
  originLessonId: number | null;
  date: string | null;
  slotId: number | null;
  studentId: number | null;
  reason: string;
  reasonLabel: string;
  occupant: ConflictOccupantVO | null;
}
export interface ScheduleBillResultVO {
  billId: number;
  studentId: number;
  studentName: string;
  month: string;
  action: "CREATED" | "UPDATED" | "REVIVED" | "SKIPPED_PAID" | string;
  actionLabel: string;
  totalAmount: number;
  status: string;
}
export interface DeferredSummaryItemVO {
  originLessonId: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  sourceMonth: string;
  outcome: "PLACED" | "CONFLICT" | "NOT_PLACED";
  reason: string | null;
  reasonLabel: string | null;
  newLessonId: number | null;
  date: string | null;
  slotId: number | null;
}
export interface DeferredSummaryVO {
  totalCount: number;
  placedCount: number;
  leftCount: number;
  items: DeferredSummaryItemVO[];
}
export interface ScheduleSaveResultVO {
  saved: SavedChangeVO[];
  conflicts: ScheduleConflictVO[];
  bills: ScheduleBillResultVO[];
  deferredSummary: DeferredSummaryVO;
}
```

`types/billing.ts`：

```ts
export interface BillItemVO {
  id: number;
  subjectId: number;
  subjectName: string;
  itemType: "NORMAL" | "PRIOR_MONTH";
  itemTypeLabel: string;
  sourceMonth: string;
  lessonCount: number;
  unitPrice: number;
  subtotal: number;
}
export interface BillDeductionVO {
  id: number;
  lessonId: number;
  subjectId: number;
  subjectName: string;
  sourceMonth: string;
  sourceLessonDate: string | null;
  shortMinutes: number;
  plannedMinutes: number;
  deductionAmount: number;
}
export interface BillListItemVO {
  id: number;
  month: string;
  studentId: number;
  studentName: string;
  totalAmount: number;
  status: string;
  statusLabel: string;
  paidDate: string | null;
  remark: string;
  items: BillItemVO[];
  deductionTotal: number;
  deductions: BillDeductionVO[];
  createdAt: string;
  updatedAt: string;
}
export interface BillDetailVO extends BillListItemVO {
  operationLogs: OperationLogVO[];
}
export interface BillListQuery extends PageQuery {
  month?: string;
  studentId?: number;
  status?: string;
  keyword?: string;
}
export interface BillMarkPaidReq {
  paidDate: string;
  remark?: string;
  attachmentIds?: number[];
}
export interface BillRevokePaidReq {
  remark?: string;
  attachmentIds?: number[];
}
export interface RefundItemVO {
  id: number;
  subjectId: number;
  subjectName: string;
  lessonCount: number;
  unitPrice: number;
  subtotal: number;
}
export interface RefundListItemVO {
  id: number;
  studentId: number;
  studentName: string;
  billId: number;
  billMonth: string;
  totalAmount: number;
  status: string;
  statusLabel: string;
  refundDate: string | null;
  remark: string;
  items: RefundItemVO[];
  createdAt: string;
  updatedAt: string;
}
export interface RefundDetailVO extends RefundListItemVO {
  operationLogs: OperationLogVO[];
}
export interface RefundListQuery extends PageQuery {
  status?: string;
  studentId?: number;
}
export interface RefundMarkRefundedReq {
  refundDate: string;
  remark?: string;
  attachmentIds?: number[];
}
export interface RefundPendingVO {
  id: number;
  studentId: number;
  studentName: string;
  sourceLessonId: number;
  sourceMonth: string;
  sourceLessonDate: string | null;
  subjectId: number;
  subjectName: string;
  shortMinutes: number;
  plannedMinutes: number;
  amount: number;
  status: string;
  statusLabel: string;
  processedAt: string | null;
  remark: string;
  createdAt: string;
}
export interface RefundPendingListQuery extends PageQuery {
  status?: string;
  studentId?: number;
}
export interface RefundPendingTransferReq {
  remark?: string;
  attachmentIds?: number[];
}
```

`types/dashboard.ts`：`DashboardStatsVO { month: string; scheduledLessonCount: number; completedLessonCount: number; actualIncome: number; activeStudentCount: number }`。

`types/workbench.ts`：

```ts
export interface WorkbenchLessonVO {
  lessonId: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  lessonDate: string;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  plannedMinutes: number;
  actualMinutes: number | null;
  shortMinutes: number;
  status: string;
  statusLabel: string;
  pausedPending: boolean;
  isMakeup: boolean;
  billId: number | null;
  operable: boolean;
}
export interface WorkbenchStatsVO {
  todayLessonCount: number;
  monthPendingCount: number;
  todoCount: number;
  missedCount: number;
}
export interface WorkbenchOverviewVO {
  date: string;
  month: string;
  stats: WorkbenchStatsVO;
  todayLessons: WorkbenchLessonVO[];
  todos: RefundPendingVO[];
}
export interface WorkbenchMonthLessonsVO {
  month: string;
  subjectId: number | null;
  total: number;
  lessons: WorkbenchLessonVO[];
  page: number;
  size: number;
  weeklyCounts: number[];
}
export interface WorkbenchMissedLessonsVO {
  month: string;
  total: number;
  lessons: WorkbenchLessonVO[];
  page: number;
  size: number;
}
export interface WorkbenchQuery {
  date?: string;
  month?: string;
}
export interface WorkbenchMonthQuery {
  month?: string;
  subjectId?: number;
  includeDead?: boolean;
  page?: number;
  size?: number;
}
export interface WorkbenchMissedQuery {
  month?: string;
  page?: number;
  size?: number;
}
```

`types/index.ts` 统一 `export * from './common'` 等。

### 3.5 `api/` 模块清单（覆盖契约全部 47 个端点）

约定：函数名即导出名；路径以 axios `baseURL=/api` 为基准；返回值均为**解包后的 `data`**；`P` = Promise。`cleanParams` 清洗可选 query。

| #   | 模块 / 函数签名                                                                                                           | Method + Path（契约）                       | 说明                      |
| --- | ------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------- | ------------------------- |
| 1   | `auth.register(req: RegisterReq): P<LoginResultVO>`                                                                       | POST `/api/auth/register`                   | `meta.skipAuth`           |
| 2   | `auth.login(req: LoginReq): P<LoginResultVO>`                                                                             | POST `/api/auth/login`                      | `meta.skipAuth`           |
| 3   | `auth.getMe(): P<TeacherVO>`                                                                                              | GET `/api/teachers/me`                      |                           |
| 4   | `auth.updateProfile(req: UpdateProfileReq): P<TeacherVO>`                                                                 | PUT `/api/teachers/me`                      | 画像引导                  |
| 5   | `auth.changePassword(req: ChangePasswordReq): P<null>`                                                                    | PUT `/api/teachers/me/password`             |                           |
| 6   | `meta.getEnums(): P<EnumDict>`                                                                                            | GET `/api/meta/enums`                       | 枚举字典                  |
| 7   | `subject.listSubjects(params?: { enabledOnly?: boolean }): P<SubjectVO[]>`                                                | GET `/api/subjects`                         | `enabledOnly` 仅传 `true` |
| 8   | `student.listStudents(query: StudentListQuery): P<PageResult<StudentListItemVO>>`                                         | GET `/api/students`                         |                           |
| 9   | `student.createStudent(req: StudentCreateReq): P<StudentDetailVO>`                                                        | POST `/api/students`                        |                           |
| 10  | `student.getStudent(id: number): P<StudentDetailVO>`                                                                      | GET `/api/students/{id}`                    |                           |
| 11  | `student.updateStudent(id: number, req: StudentUpdateReq): P<StudentDetailVO>`                                            | PUT `/api/students/{id}`                    |                           |
| 12  | `student.updateStudentPrice(id: number, subjectId: number, req: StudentPriceUpdateReq): P<StudentPriceVO>`                | PUT `/api/students/{id}/prices/{subjectId}` |                           |
| 13  | `student.closeStudent(id: number, req: StudentStateReq): P<StudentStateResultVO>`                                         | POST `/api/students/{id}/close`             |                           |
| 14  | `student.pauseStudent(id: number, req: StudentStateReq): P<StudentStateResultVO>`                                         | POST `/api/students/{id}/pause`             |                           |
| 15  | `student.resumeStudent(id: number, req: StudentStateReq): P<StudentStateResultVO>`                                        | POST `/api/students/{id}/resume`            |                           |
| 16  | `student.withdrawStudent(id: number, req: StudentStateReq): P<StudentStateResultVO>`                                      | POST `/api/students/{id}/withdraw`          | 返回 settlements          |
| 17  | `student.reopenStudent(id: number, req: StudentReopenReq): P<StudentStateResultVO>`                                       | POST `/api/students/{id}/reopen`            |                           |
| 18  | `student.listStudentOperationLogs(id: number, query: { objectType?: string } & PageQuery): P<PageResult<OperationLogVO>>` | GET `/api/students/{id}/operation-logs`     |                           |
| 19  | `slot.listSlots(): P<SlotVO[]>`                                                                                           | GET `/api/slots`                            |                           |
| 20  | `slot.createSlot(req: SlotSaveReq): P<SlotVO>`                                                                            | POST `/api/slots`                           |                           |
| 21  | `slot.updateSlot(id: number, req: SlotSaveReq): P<SlotVO>`                                                                | PUT `/api/slots/{id}`                       |                           |
| 22  | `slot.deleteSlot(id: number): P<null>`                                                                                    | DELETE `/api/slots/{id}`                    |                           |
| 23  | `slot.sortSlots(req: SlotSortReq): P<SlotVO[]>`                                                                           | PUT `/api/slots/sort`                       | `slotIds` 全量排列        |
| 24  | `lesson.listLessons(query: LessonListQuery): P<PageResult<LessonListItemVO>>`                                             | GET `/api/lessons`                          |                           |
| 25  | `lesson.getLesson(id: number): P<LessonDetailVO>`                                                                         | GET `/api/lessons/{id}`                     | 含 note、operationLogs    |
| 26  | `lesson.completeLesson(id: number, req: LessonCompleteReq): P<LessonActionVO>`                                            | POST `/api/lessons/{id}/complete`           |                           |
| 27  | `lesson.partialLesson(id: number, req: LessonPartialReq): P<LessonActionVO>`                                              | POST `/api/lessons/{id}/partial`            |                           |
| 28  | `lesson.leaveLesson(id: number, req: LessonLeaveReq): P<LessonActionVO>`                                                  | POST `/api/lessons/{id}/leave`              |                           |
| 29  | `lesson.correctLesson(id: number, req: LessonCorrectReq): P<LessonActionVO>`                                              | POST `/api/lessons/{id}/correct`            | 后台纠错                  |
| 30  | `lesson.createLessonNote(id: number, req: LessonNoteReq): P<LessonNoteVO>`                                                | POST `/api/lessons/{id}/note`               | 补录                      |
| 31  | `lesson.updateLessonNote(id: number, req: LessonNoteReq): P<LessonNoteVO>`                                                | PUT `/api/lessons/{id}/note`                | 修改已有                  |
| 32  | `schedule.getScheduleGrid(query: { subjectId: number; month: string }): P<ScheduleGridVO>`                                | GET `/api/schedule`                         |                           |
| 33  | `schedule.saveSchedule(req: ScheduleSaveReq): P<ScheduleSaveResultVO>`                                                    | POST `/api/schedule/save`                   |                           |
| 34  | `billing.listBills(query: BillListQuery): P<PageResult<BillListItemVO>>`                                                  | GET `/api/bills`                            |                           |
| 35  | `billing.getBill(id: number): P<BillDetailVO>`                                                                            | GET `/api/bills/{id}`                       |                           |
| 36  | `billing.markBillPaid(id: number, req: BillMarkPaidReq): P<BillDetailVO>`                                                 | POST `/api/bills/{id}/mark-paid`            |                           |
| 37  | `billing.revokeBillPaid(id: number, req: BillRevokePaidReq): P<BillDetailVO>`                                             | POST `/api/bills/{id}/revoke-paid`          |                           |
| 38  | `billing.listRefunds(query: RefundListQuery): P<PageResult<RefundListItemVO>>`                                            | GET `/api/refunds`                          |                           |
| 39  | `billing.getRefund(id: number): P<RefundDetailVO>`                                                                        | GET `/api/refunds/{id}`                     |                           |
| 40  | `billing.markRefundRefunded(id: number, req: RefundMarkRefundedReq): P<RefundDetailVO>`                                   | POST `/api/refunds/{id}/mark-refunded`      |                           |
| 41  | `billing.listRefundPendings(query: RefundPendingListQuery): P<PageResult<RefundPendingVO>>`                               | GET `/api/refund-pendings`                  |                           |
| 42  | `billing.transferRefundPending(id: number, req: RefundPendingTransferReq): P<RefundPendingVO>`                            | POST `/api/refund-pendings/{id}/transfer`   |                           |
| 43  | `file.uploadImage(file: File, onProgress?): P<UploadResultVO>`                                                            | POST `/api/files/upload`                    | multipart，见 §3.1        |
| 44  | `dashboard.getDashboardStats(month: string): P<DashboardStatsVO>`                                                         | GET `/api/dashboard/stats`                  | `month` 必填              |
| 45  | `workbench.getWorkbenchOverview(query?: WorkbenchQuery): P<WorkbenchOverviewVO>`                                          | GET `/api/workbench/overview`               |                           |
| 46  | `workbench.getWorkbenchMonthLessons(query?: WorkbenchMonthQuery): P<WorkbenchMonthLessonsVO>`                             | GET `/api/workbench/month-lessons`          |                           |
| 47  | `workbench.getWorkbenchMissedLessons(query?: WorkbenchMissedQuery): P<WorkbenchMissedLessonsVO>`                          | GET `/api/workbench/missed-lessons`         | 支持 `page`/`size`        |

### 3.6 通用组件与分页表格封装（`components/`）

#### 3.6.1 `OpConfirmDialog.vue`（状态变更统一确认弹窗）

所有「需要备注 + 图片」的状态变更（学生状态、请假/纠错确认、收费单已收/撤销、退费单已退、未挂账退款已转账、放弃草稿等）统一使用本组件；基于 `el-dialog`，禁止另写弹窗壳。

- Props：

| Prop              | 类型      | 默认      | 说明                                                                                                   |
| ----------------- | --------- | --------- | ------------------------------------------------------------------------------------------------------ |
| `modelValue`      | `boolean` | —         | `v-model` 显示                                                                                         |
| `title`           | `string`  | —         | 标题（如 `学生 · 退课`）                                                                               |
| `hint`            | `string`  | `''`      | 顶部 `.task-tip` 提示文案（对象、影响说明）                                                            |
| `okText`          | `string`  | `'确认'`  | 主按钮文案                                                                                             |
| `cancelText`      | `string`  | `'取消'`  |                                                                                                        |
| `danger`          | `boolean` | `false`   | 主按钮 `type="danger"`                                                                                 |
| `width`           | `string`  | `'460px'` |                                                                                                        |
| `remarkMaxlength` | `number`  | `500`     | 契约 `remark ≤500`                                                                                     |
| `maxImages`       | `number`  | `3`       | 契约 `attachmentIds ≤3`                                                                                |
| `requireRemark`   | `boolean` | `false`   | 为 `true` 时备注必填（设计拟稿能力，默认选填）                                                         |
| `loading`         | `boolean` | `false`   | 提交中：主按钮 loading、禁用取消与关闭（`:close-on-click-modal="!loading"`、`:show-close="!loading"`） |

- Slots：`#default="{ remark, attachments }"` —— 扩展字段区（渲染在备注之前；如收款日期、到账日期、复课单价表）；`#hint` 可覆盖提示区。
- Emits：`update:modelValue`；`confirm(payload: OpConfirmPayload)`，`OpConfirmPayload = { remark: string; attachments: UploadResultVO[]; attachmentIds: number[] }`（`remark` 已 trim，`attachmentIds = attachments.map(a => a.id)`）。
- 内部状态：`remark = ref('')`、`attachments = ref<UploadResultVO[]>([])`；`watch(() => props.modelValue, v => { if (v) reset() })` 打开时重置；`reset()` 清空备注与图片。
- 表单：`备注（选填）` `el-input type="textarea" :rows="2" :maxlength="remarkMaxlength" show-word-limit placeholder="留一句说明，方便以后查"`；`图片（选填）` `<ImageUpload v-model="attachments" :limit="maxImages" />`。
- 点击确认：`requireRemark && !remark.trim()` → `ElMessage.warning('请填写备注')`；否则 `emit('confirm', payload)`（**父组件**负责调用 API、维护 `loading`、成功后关闭并刷新）。
- `defineExpose({ reset })`。父组件接 `40001` 时可直接把字段错误映射到扩展字段（如 `paidDate`）。

#### 3.6.2 `ImageUpload.vue`

- Props：`modelValue: UploadResultVO[]`、`limit = 3`（默认值，设计拟稿）、`disabled = false`、`maxSizeMb = 5`、`accept = 'image/jpeg,image/png,image/webp,image/gif'`、`tip = ''`。Emits：`update:modelValue`、`uploading-change(boolean)`。Expose：`clear()`。
- UI：自管缩略图网格（84×84，`.el-upload--picture-card` 同尺寸）：每个附件用 `el-image :src="item.url" fit="cover" :preview-src-list="previewList" :initial-index="i" preview-teleported`；右上角删除按钮（`Close` 图标）；未达 `limit` 时显示 `el-upload` 添加格（`:auto-upload="false" :show-file-list="false" :accept="accept" :on-change="onFileChange"`）；上传中显示 loading 占位。
- `onFileChange(uploadFile)`：取 `raw = uploadFile.raw`；前端预校验：大小 ≤ `maxSizeMb * 1024 * 1024`、扩展名 ∈ {jpg,jpeg,png,webp,gif}（`/\.(jpe?g|png|webp|gif)$/i`）；不通过 → `ElMessage.warning('仅支持 jpg / jpeg / png / webp / gif 图片，单张不超过 5 MB')`，清空 `el-upload` 内部列表并 return；已满 → `ElMessage.warning('最多上传 3 张图片')`。通过 → `uploadImage(raw)`（§3.1）→ 成功后 emit 新数组 `[...modelValue, { id, url }]`；失败（如 40005）由请求层 `ElMessage.error` 提示；`finally` 清空 `el-upload` 列表与上传计数。同一次上传进行中不阻塞其他图片（计数式 loading）。
- 上传即传 `/api/files/upload` 拿 `id` 与 `url`；提交业务操作时只传 `attachmentIds`（契约 §16.6）。

#### 3.6.3 `StatusTag.vue`

- Props：`code: string`（状态 code）、`label?: string`（优先后端 `*Label` 字段）、`kind: StatusKind`、`paused?: boolean`（仅课次：`status=PENDING && pausedPending=true` 时按 `PAUSED_PENDING` 取色/取文案）、`size = 'small'`。`effect="light"`。
- `StatusKind = 'lesson' | 'student' | 'course' | 'bill' | 'refund' | 'refundPending' | 'deduction' | 'billItemType'`；kind → 枚举名映射：`lesson→lessonStatus`、`student→studentStatus`、`course→courseStatus`、`bill→billStatus`、`refund→refundStatus`、`refundPending→refundPendingStatus`、`deduction→deductionState`、`billItemType→billItemType`。文案：`label` 非空用 `label`；否则 `enums.labelOf(enumName, key)`；再否则 `key`。
- `el-tag type` 映射（对齐原型配色）：

| kind             | code → type                                                                                                                                                                              |
| ---------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| lesson           | `PENDING`→`primary`；`COMPLETED`→`success`；`PARTIAL`→`warning`；`DEFERRED_PENDING`→`warning`；`PAUSED_PENDING`→`warning`；`DEFERRED_SCHEDULED`/`RESCHEDULED`/`LEAVE`/`CANCELLED`→`info` |
| student / course | `ACTIVE`→`success`；`PAUSED`→`warning`；`CLOSED`→`info`；`WITHDRAWN`→`danger`                                                                                                            |
| bill             | `UNPAID`→`warning`；`PAID`→`success`；`CANCELLED`→`info`                                                                                                                                 |
| refund           | `PENDING_REFUND`→`warning`；`REFUNDED`→`success`                                                                                                                                         |
| refundPending    | `PENDING`→`warning`；`PROCESSED`→`success`                                                                                                                                               |
| deduction        | `PENDING`→`warning`；`BILLED`→`success`；`UNBILLED_REFUND`→`danger`                                                                                                                      |
| billItemType     | `NORMAL`→`primary`；`PRIOR_MONTH`→`warning`                                                                                                                                              |

（未命中 code → `info`；颜色表属于展示映射，不是业务枚举定义。）

#### 3.6.4 `OperationTimeline.vue`

- Props：`logs: OperationLogVO[]`、`loading?: boolean`、`emptyText = '暂无操作记录'`。
- 渲染：`el-timeline`（`v-loading="loading"`）；每条 `el-timeline-item :timestamp="log.createdAt" placement="top"`：
  - `.log-title`：`${log.actionLabel}`（后附 `.muted` 对象类型 `${log.objectTypeLabel}`）；
  - 状态变化行（`fromStatusLabel || toStatusLabel`）：`${fromStatusLabel ?? '—'} → ${toStatusLabel ?? '—'}`；
  - `extraSummary(log)`（`utils/oplog.ts`）非空时展示一行；
  - `log.remark` 非空：`.log-desc` `备注：${remark}`；
  - 附件：`log.attachments` 缩略图（40×40 `el-image`，`:preview-src-list="log.attachments.map(a => a.url)"`，`preview-teleported`）；
  - `.log-meta`：`${log.actorName} · ${log.sourceClientLabel}`。
- `utils/oplog.ts#formatOperationExtra(log)`：按 `extra` 已知键拼摘要（设计拟稿）：`paidDate`→`收款日期：x`；`originalPaidDate`→`原收款日期：x`；`refundDate`→`到账日期：x`；`processedAt`→`处理时间：x`；`actualMinutes/shortMinutes/deductionAmount`→`实上 x，少上 y，折价 ¥z`；未知键不展示。空数组时展示 `.empty-line`。

#### 3.6.5 `StatCard.vue` / `MonthSwitcher.vue` / `StudentSelect.vue`

- `StatCard.vue`：props `{ label: string; value: string | number; unit?: string; foot?: string; accent?: 'default' | 'success' | 'warning' | 'danger' }`；结构 `.stat > .stat-label + .stat-value（value + small 单位）+ .stat-foot`；`accent='success'` 时数值色 `#1a8f5a`，`danger` 用 `.danger-text`。
- `MonthSwitcher.vue`：props `{ modelValue: string /* YYYY-MM */; min?: string; max?: string }`；渲染 `.sched-bar` 内的 `el-button-group`（`ArrowLeft` / `ArrowRight`，到 `min/max` 边界禁用）+ 居中 `.sched-month` `monthLabel(modelValue)`；emit `update:modelValue`（`addMonths(±1)` 后仍在边界内才 emit）。
- `StudentSelect.vue`：props `{ modelValue: number | null; placeholder?: string }`（默认 `全部学生`）；用于课次/收费单/退费单筛选。`el-select filterable remote clearable :remote-method="onSearch" :loading="loading"`；`onSearch(keyword)` 防抖 300ms（设计拟稿）→ `listStudents({ keyword: keyword || undefined, page: 1, size: 20 })` → 选项 `{ value: s.id, label: s.name, sub: s.grade }`；选中后保留当前选项（即使后续搜索列表变化），`modelValue=null` 表示不限；emit `update:modelValue` 与 `change`。

#### 3.6.6 分页表格封装约定（`composables/usePagination.ts`）

```ts
export interface UsePaginationOptions {
  defaultSize?: number;
  immediate?: boolean;
} // defaultSize 默认 20（契约默认值；设计拟稿），immediate 默认 false
export function usePagination<T>(
  fetcher: (params: { page: number; size: number }) => Promise<PageResult<T>>,
  options?: UsePaginationOptions,
) {
  const page = ref(1);
  const size = ref(options?.defaultSize ?? 20);
  const total = ref(0);
  const list = ref<T[]>([]) as Ref<T[]>;
  const loading = ref(false);
  const loaded = ref(false);
  let seq = 0; // 请求序号：仅采纳最后一次请求的响应，避免筛选快速切换时旧响应覆盖新响应
  async function load() {
    /* loading=true; const my=++seq; try { const r = await fetcher({ page: page.value, size: size.value }); if (my===seq) { list.value=r.list; total.value=r.total; loaded.value=true } } finally { if (my===seq) loading.value=false } */
  }
  async function search() {
    page.value = 1;
    await load();
  } // 筛选条件变化调用
  async function reload() {
    await load();
  } // 当前页刷新（操作成功后）；若当前页已空且 page>1 可回退一页（设计拟稿）
  function onSizeChange(s: number) {
    size.value = s;
    search();
  } // 每页条数变化回到第 1 页
  function onPageChange(p: number) {
    page.value = p;
    load();
  }
  return {
    page,
    size,
    total,
    list,
    loading,
    loaded,
    load,
    search,
    reload,
    onSizeChange,
    onPageChange,
  };
}
```

- 模板约定（对齐原型）：

```html
<div class="panel">
  <div class="panel-head br"><!-- .filters 筛选区 … 右侧操作按钮 --></div>
  <el-table :data="list" v-loading="loading" empty-text="暂无数据"
    ><!-- 列 --></el-table
  >
  <div class="panel-foot">
    <el-pagination
      background
      small
      layout="total, sizes, prev, pager, next"
      :total="total"
      :page-sizes="[10, 20, 50]"
      v-model:current-page="page"
      v-model:page-size="size"
      @current-change="onPageChange"
      @size-change="onSizeChange"
    />
  </div>
</div>
```

- 筛选条件变化统一调用 `search()`；操作成功后调用 `reload()`；筛选条件为空的参数通过 `cleanParams` 省略；表格 `row-key="id"`（展开行必需）。
- 加载态：列表 `v-loading`，按钮提交 `:loading`；空态：`el-table` 的 `empty-text` 或 `.empty-line`；数据请求失败由请求层提示，页面保留上次数据或空态。

### 3.7 账号组件

#### 3.7.1 `ChangePasswordDialog.vue`

- Props `modelValue: boolean`；emits `update:modelValue`。表单：`oldPassword`（必填，maxlength 20）、`newPassword`（必填，8–20，且 ≠ oldPassword）、`confirmPassword`（必填，须 === newPassword）；提交 `changePassword({ oldPassword, newPassword })`（`POST /api/teachers/me/password`）。
- 成功：`ElMessage.success('密码已修改，下次登录请用新密码')`，关闭并清空（不强制登出，契约：已签发令牌不失效）。失败：`40103` → 请求层弹错并额外 `serverErrors.oldPassword = '原密码错误'`；`40001` → `toFieldErrorMap` 回填。

#### 3.7.2 `AccountMenu.vue` / 退出登录

见 §2.5。

#### 3.7.3 `ProfileGuideDialog.vue`（首次登录画像引导）

- 位置：`App.vue` 常驻；`visible = computed(() => auth.isLoggedIn && auth.teacher !== null && !auth.profileCompleted)`；`el-dialog title="完善个人信息" width="440px" :close-on-click-modal="false" :close-on-press-escape="false" :show-close="false"`（不可取消，只能保存）。
- 内容：提示 `.task-tip`「首次登录请完善姓名 / 称呼与所在城市，保存后即可开始使用。」；账号展示 `auth.teacher?.phone`（只读）；表单 `name`（姓名 / 称呼，必填 1–20，maxlength 20，placeholder「如 李老师」）、`city`（所在城市，必填 1–20，maxlength 20，placeholder「如 北京」）。
- 提交：`auth.updateProfile({ name: name.trim(), city: city.trim() })`（`POST /api/teachers/me/profile`）→ 成功 `ElMessage.success('画像已保存')`；store 更新后 `profileCompleted=true` 自动关闭；`40001` 回填字段错误；提交中 `loading` 禁用按钮。

### 3.8 工具函数（`utils/`）

| 文件             | 导出函数（签名）                                                                                                                                                    | 行为 / 示例                                                                                                        |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| `money.ts`       | `yuanToCents(v: number \| string): number`                                                                                                                          | `Math.round(Number(v) * 100)`（契约 §16.3）                                                                        |
|                  | `centsToYuan(cents: number): number`                                                                                                                                | `cents / 100`（用于输入框回填）                                                                                    |
|                  | `formatYuan(cents: number): string`                                                                                                                                 | `¥` + 千分位 + 最多 2 位小数去尾零：`20000→'¥200'`、`15050→'¥150.50'`、`1860000→'¥18,600'`、负数 `−¥100`（U+2212） |
|                  | `formatPriceRange(min: number \| null, max: number \| null): string`                                                                                                | 均空 `'—'`；相等 `¥x`；否则 `¥min – ¥max`（元/节）                                                                 |
| `duration.ts`    | `minutesToHours(minutes: number): number`                                                                                                                           | `90→1.5`（保留 2 位 `Math.round(m/60*100)/100`）                                                                   |
|                  | `hoursToMinutes(hours: number): number`                                                                                                                             | `Math.round(hours * 60)`（契约 §16.3）                                                                             |
|                  | `formatMinutes(minutes: number): string`                                                                                                                            | `个位数/整数 → '2 小时'`，非整数 `'1.5 小时'`；`null/undefined → '—'`                                              |
| `time.ts`        | `timeToMinutes(hhmm: string): number`                                                                                                                               | `'09:30'→570`                                                                                                      |
|                  | `diffMinutes(start: string, end: string): number`                                                                                                                   | `end - start`，可负（用于校验提示）                                                                                |
|                  | `formatSlotRange(start: string, end: string): string`                                                                                                               | `'09:00-10:30'`                                                                                                    |
|                  | `isTimeOverlap(aStart: string, aEnd: string, bStart: string, bEnd: string): boolean`                                                                                | 半开区间 `aStart < bEnd && bStart < aEnd`（与契约 §8.2 一致；`HH:mm` 字符串可直接比较）                            |
| `date.ts`        | `todayStr(): string` / `currentMonth(): string`                                                                                                                     | 本地时区（使用者处于东八区）`YYYY-MM-DD` / `YYYY-MM`                                                               |
|                  | `formatDate(d: Date): string`、`formatMonth(d: Date): string`                                                                                                       | 补零                                                                                                               |
|                  | `monthLabel('2027-01'): string`                                                                                                                                     | `'2027年1月'`；空 → `'—'`                                                                                          |
|                  | `shortDate('2027-01-05'): string`                                                                                                                                   | `'1月5日'`；空 → `'—'`                                                                                             |
|                  | `addMonths(month: string, delta: number): string`                                                                                                                   | 纯整数运算（`y*12+m-1+delta`），不经过 `Date`                                                                      |
|                  | `prevMonth(m)` / `nextMonth(m)`                                                                                                                                     | `addMonths(m, ∓1)`                                                                                                 |
|                  | `weekdayLabel(dateStr: string): string`                                                                                                                             | `'周一'…'周日'`（用 `new Date(y, m-1, d)` 本地构造，避免 UTC 偏移）                                                |
|                  | `todayCnLabel(): string`                                                                                                                                            | `'2027年1月5日 周二'`（顶栏展示）                                                                                  |
|                  | `isAfterDate(a: string, b: string): boolean`                                                                                                                        | 字符串比较，用于「不得晚于今天」                                                                                   |
| `form.ts`        | `required(message?)`、`phoneRule`（`/^1\d{10}$/`，「请输入 11 位手机号」）、`passwordRule`（8–20 位，与契约一致）、`maxLenRule(n)`、`optionalPhoneRule`（空串放行） | Element Plus `FormItemRule[]` 工厂                                                                                 |
|                  | `applyServerErrors(target: Ref<Record<string, string>>, err: unknown): boolean`                                                                                     | `toFieldErrorMap(err)` 命中时写入并返回 `true`                                                                     |
|                  | `clearServerError(target, field)`                                                                                                                                   | 字段输入时清除对应服务器错误                                                                                       |
| `debounce.ts`    | `debounce<F extends (...args: any[]) => any>(fn: F, wait = 300): F & { cancel(): void }`                                                                            | 搜索防抖（§3.9.3）                                                                                                 |
| `oplog.ts`       | `formatOperationExtra(log: OperationLogVO): string`                                                                                                                 | 见 §3.6.4                                                                                                          |
| `billingText.ts` | `billSummaryText(b: BillListItemVO): string`                                                                                                                        | 收费单明细摘要（§4.8.1 定义；收费单列表列与 `StudentDetailDrawer` 收费单 tab 复用）                                |

- 日期只做字符串运算（`YYYY-MM-DD` / `YYYY-MM`），禁止 `new Date('2027-01-05')`（会被按 UTC 解析导致跨日）。
- 表单里的单价一律以「元」输入、`el-input-number` 精度 2、提交前 `yuanToCents`；展示一律 `formatYuan(cents)`；时长以小时输入时 `hoursToMinutes` 提交，展示用 `formatMinutes(minutes)`。

### 3.9 表单校验与输入约定

#### 3.9.1 通用规则

- 所有输入提交前 `trim()`（密码不 trim）；可选字段空串时按契约可传空串或省略（`gender` 空 → 不传）。
- 必填：姓名、年级、时段名称/起止时间、密码及改密、复课单价、实上时长、收款日期、到账日期、课后记录至少一项、画像的 name/city。
- 手机号：`^1\d{10}$`（登录/注册/画像账号 11 位；家长电话选填，非空时校验 11 位）。输入框 `maxlength="11"`。
- 密码：**8–20 位**（契约 §2.1/§2.5）；改密新密码不得与原密码相同、两次输入一致。
- 弹窗表单统一在提交成功后关闭并重置；`40001` 由 `applyServerErrors` 回填字段错误（`:error="serverErrors.xxx"`），输入时清除；其他错误码由请求层提示，弹窗保持打开。
- 状态变更操作一律走 `OpConfirmDialog`（备注 + 图片），确认类（删除时段、退出登录、放弃草稿）走 `ElMessageBox.confirm`；提示一律 `ElMessage`。

#### 3.9.2 输入框最大长度上限表（**整表为设计拟稿**；「依据」列标出与契约/原型一致的取值来源）

| 页面 / 字段                                    | `maxlength` / 上限                                    | 依据                                      |
| ---------------------------------------------- | ----------------------------------------------------- | ----------------------------------------- |
| 登录 · 手机号                                  | 11                                                    | 契约 `^1\d{10}$`                          |
| 登录 · 密码                                    | 20                                                    | 契约 8–20                                 |
| 注册 · 手机号 / 密码                           | 11 / 20                                               | 契约                                      |
| 注册 · 姓名（选填） / 城市（选填）             | 20 / 20                                               | 契约                                      |
| 画像引导 · 姓名 / 城市                         | 20 / 20                                               | 契约 1–20                                 |
| 修改密码 · 原密码 / 新密码 / 确认密码          | 20 / 20 / 20                                          | 契约（下限 8 为设计拟稿）                 |
| 学生表单 · 姓名                                | 20                                                    | 契约 1–20                                 |
| 学生表单 · 年级                                | 10                                                    | 契约 1–10                                 |
| 学生表单 · 家庭住址                            | 60                                                    | 契约 ≤60                                  |
| 学生表单 · 家长联系人                          | 20                                                    | 契约 ≤20                                  |
| 学生表单 · 家长电话                            | 11                                                    | 契约 `^1\d{10}$`                          |
| 学生表单 · 就读学校                            | 30                                                    | 契约 ≤30                                  |
| 学生表单 · 备注                                | 100                                                   | 契约 ≤100                                 |
| 学生表单 · 单价（元/节）                       | `el-input-number` 0.01–99999，小数 2 位               | 契约 1–9999900 分（换算）                 |
| 学生列表 · 姓名搜索 `keyword`                  | 20                                                    | 设计拟稿（契约未限）                      |
| 学生列表 · 年级筛选 `grade`                    | 10                                                    | 设计拟稿（同档案上限）                    |
| 改单价 · 单价（元/节）                         | 0.01–99999，小数 2 位                                 | 契约 1–9999900 分                         |
| 学生状态操作 · 备注                            | 500                                                   | 契约 ≤500                                 |
| 复课单价表 · 单价                              | 0.01–99999，小数 2 位                                 | 契约 1–9999900 分                         |
| 时段弹窗 · 时段名称                            | 10                                                    | 契约 1–10                                 |
| 时段弹窗 · 开始 / 结束时间                     | `HH:mm` 下拉选择                                      | 契约 `HH:mm`                              |
| 完成课次 / 部分上课 / 纠错 / 各确认弹窗 · 备注 | 500                                                   | 契约 ≤500                                 |
| 课后记录 · 内容 `content`                      | 500                                                   | 契约 ≤500                                 |
| 课后记录 · 作业 `homework`                     | 200                                                   | 契约 ≤200                                 |
| 课后记录 · 反馈 `feedback`                     | 300                                                   | 契约 ≤300                                 |
| 部分上课 / 纠错 · 实上时长（小时）             | >0 且 换算分钟 < 计划时长                             | 契约 `1 ≤ actualMinutes < plannedMinutes` |
| 排课页 · 学生池搜索 `poolKw`                   | 20                                                    | 设计拟稿（本地过滤，不请求）              |
| 收费单 · 搜索学生姓名 `keyword`（若启用）      | 20                                                    | 设计拟稿                                  |
| 收费单 / 退费单 / 未挂账退款 · 确认备注        | 500                                                   | 契约 ≤500                                 |
| 收费单 · 收款日期、退费单 · 到账日期           | 日期选择，≤ 今天                                      | 契约                                      |
| 图片上传（全部弹窗与上传组件）                 | 每次提交最多 3 张；单张 ≤ 5 MB；jpg/jpeg/png/webp/gif | 契约 §12.1、附件 ≤3                       |
| 排课保存 · `clientId`                          | 1–64（`c-{base36时间}-{自增}` 实际 ≤20）              | 契约 1–64                                 |

#### 3.9.3 搜索防抖（设计拟稿：300ms）

| 位置                                           | 触发字段                               | 行为                                                                             |
| ---------------------------------------------- | -------------------------------------- | -------------------------------------------------------------------------------- |
| 学生管理列表                                   | `keyword`（姓名）、`grade`（年级）输入 | `debounce(→ search(), 300)`；`clear` 立即查询；状态下拉 `change` 立即 `search()` |
| 课次管理 · 学生远程下拉（`StudentSelect`）     | `remote-method` 关键字                 | `debounce(→ listStudents({ keyword, page: 1, size: 20 }), 300)`                  |
| 收费单 / 退费单 / 未挂账退款 · `StudentSelect` | 同上                                   | 同上                                                                             |
| 排课页学生池、学生池搜索                       | `poolKw`                               | 本地 `computed` 过滤，**不发请求**、不防抖                                       |
| 其他筛选（下拉、日期、月份、重置）             | `change`                               | 立即 `search()`                                                                  |

---

## 4. 页面设计

> 每页统一约定：路由 meta 提供 `title/desc`；列表用 `usePagination`（§3.6.6）；错误提示由 `request.ts` 统一弹出；页面只处理 `loading` 复位、`40001` 回填与分支码；日期/金额/时长展示一律走 `utils/`（§3.8）。下文「接口」列只写 `api/` 函数名（对应 §3.5 端点）。

### 4.1 登录 / 注册页（`views/auth/LoginView.vue`）

- **路由 / 布局**：`/login`（name `login`，`meta.public = true`），无布局壳；整页 `.login-page`（背景 `#f2f3f5`）居中 `.login-box`（宽 388px，白底 1px 边框圆角 8px）。
- **区块结构**：
  1. `.login-brand`：蓝底 logo「课」+「课时管理」/「独立教师课程经营工具」。
  2. `mode: 'login' | 'register'`（`ref`，初值取 `route.query.mode === 'register' ? 'register' : 'login'`；切换时 `router.replace({ query: next === 'register' ? { mode: 'register' } : {} })`），两套表单互斥渲染：
     - 登录：`phone`（maxlength 11，placeholder 手机号）、`password`（`type="password" show-password` maxlength 20，placeholder 密码）、`登录` 主按钮（size large，整宽，`:loading="submitting"`，回车提交）、底部 `.login-foot`「还没有账号？立即注册」。
     - 注册：`phone`（placeholder 手机号（主账号））、`password`（placeholder 密码（8–20 位））、`name`（选填，placeholder 姓名 / 称呼，如 李老师）、`city`（选填，placeholder 所在城市，如 北京）、`注册并进入` 主按钮、底部「已有账号？返回登录」。
- **校验**（`el-form` `label-position="top"`）：登录 phone 必填 + `phoneRule`，password 必填；注册 phone 必填 + `phoneRule`，password 必填 + `passwordRule`（8–20），name/city 选填 ≤20（契约 §2.1）。
- **交互与状态流转**：
  - `submitLogin()`：`formRef.validate()` → `auth.login({ phone: phone.trim(), password })`（`POST /api/auth/login`）→ `ElMessage.success('登录成功，欢迎回来')` → `router.replace(safeRedirect(route.query.redirect))`（默认 `/admin/analytics`）。`profileCompleted=false` 时无需额外跳转：`App.vue` 的 `ProfileGuideDialog` 依据 store 自动弹出。
  - `submitRegister()`：校验 → `auth.register({ phone: phone.trim(), password, name: name.trim() || undefined, city: city.trim() || undefined })`（`POST /api/auth/register`）→ `ElMessage.success('注册成功')` → 同上去向（画像未填则自动进入画像引导）。
  - 错误：`40001` → `applyServerErrors(serverErrors, err)` 回填字段（`phone/password/name/city`）；`40102` 手机号或密码错误 → 请求层 `ElMessage.error`；`40901` 手机号已注册 → 请求层提示，同时 `serverErrors.phone = '该手机号已注册'`（设计拟稿）。
  - 已登录访问 `/login`：守卫（§2.2）直接重定向。
- **加载 / 空态**：按钮 `loading` 防重复提交；无列表空态。
- **接口**：`auth.login`（#2）、`auth.register`（#1）。

### 4.2 统计看板（`views/admin/DashboardView.vue`）

- **路由 / 布局**：`/admin/analytics`（name `admin-dashboard`），AdminLayout；标题「统计看板」，副标题「按月汇总课次进度与实收」。
- **状态**：`month = ref(currentMonth())`（默认当月，设计拟稿）、`stats = ref<DashboardStatsVO | null>(null)`、`loading = ref(false)`；`watch(month, fetchStats, { immediate: true })`。
- **区块结构**：
  1. 顶部工具条（`.sched-bar`）：`<MonthSwitcher v-model="month" />` + 文案「统计月份：{monthLabel(month)} · 实收按已收收费单的收款日期统计」。
  2. 四张 `<StatCard>`（`.stats` 四列网格，≤1100px 自动两列）：
     | 卡片 | 值 | 单位 | 说明 foot |
     |---|---|---|---|
     | 本月排课节数 | `stats.scheduledLessonCount` | 节 | 待上 / 已完成 / 部分上课 / 顺延待排 |
     | 本月已完成节数 | `stats.completedLessonCount` | 节 | 已完成 + 部分上课（部分上课计 1 节） |
     | 本月实际收入 | `formatYuan(stats.actualIncome)` | — | 已收收费单合计（收款日期在本月），`accent="success"` |
     | 在读学生数 | `stats.activeStudentCount` | 人 | 当前在读学生（与月份无关） |
  3. 不渲染原型中的「课时完成率 / 进度表 / 状态分布」等区块（spec dashboard-stats 与契约 §13.1 只提供四项指标，无对应接口）。
- **交互**：`MonthSwitcher` 切换 → `fetchStats()` → `getDashboardStats(month)`；快速切换用请求序号丢弃过期响应（设计拟稿）。
- **加载 / 空态**：卡片容器 `v-loading="loading"`；未加载时数值显示 `—`；空月份接口返回四项 0 → 显示 `0 / ¥0 / 0 人`；失败保留上次数据并显示 `—`（错误已由请求层提示）。
- **接口**：`dashboard.getDashboardStats`（#44）。

### 4.3 学生管理（`views/admin/StudentsView.vue` + `views/admin/students/*`）

#### 4.3.1 列表页 `StudentsView.vue`

- **路由 / 布局**：`/admin/students`（name `admin-students`），AdminLayout。
- **状态**：
  - `query = reactive({ keyword: '', grade: '', status: '' as string })`；
  - `usePagination<StudentListItemVO>((p) => listStudents(cleanParams({ keyword: query.keyword.trim() || undefined, grade: query.grade.trim() || undefined, status: query.status || undefined, page: p.page, size: p.size })))`；
  - 弹窗/抽屉开关：`formState { visible, studentId: number | null }`、`priceState { visible, student: StudentListItemVO | null }`、`actionState { visible, student: StudentListItemVO | null, action: StudentAction | null }`、`drawerState { visible, studentId: number | null }`、`withdrawResult { visible, studentName, result }`。
- **区块结构**：
  1. 筛选栏（`.panel-head.br`）：`keyword` 输入框（placeholder 搜索学生姓名，clearable，maxlength 20，前缀 `Search`，防抖 300ms → `search()`）；`grade` 输入框（placeholder 年级（精确），clearable，maxlength 10，防抖 300ms → `search()`；契约仅支持年级精确匹配，年级为自由文本，故用输入框）；`status` 下拉（`enums.options('studentStatus')`，placeholder 全部状态，clearable，change → `search()`）；`重置` 按钮（清空三项 → `search()`）；右侧 `新增学生` 主按钮（`Plus` 图标 → `formState = { visible: true, studentId: null }`）。
  2. 表格列：`姓名`（`el-button link type="primary"` → 打开详情抽屉）、`性别`（`genderLabel || '—'`，设计拟稿增加列）、`年级`、`收费标准`（`prices.map(p => \`${p.subjectName} ¥${formatYuan(p.unitPrice)}/节\`).join('，') || '—'`）、`家长联系人`（`parentName || '—'`+`.cell-sub` `parentPhone || '—'`）、`就读学校`（`school || '—'`）、`状态`（`<StatusTag kind="student" :code="row.status" :label="row.statusLabel" />`）、`操作`（fixed right）：`详情`|`编辑`|`更多` 下拉（`ArrowDown`）。
  3. 分页（`.panel-foot`，§3.6.6）。
- **「更多」下拉项**（`studentMenuItems(row)`，按状态码，契约 §5.6 合法流转）：
  - 恒有（当 `row.prices.length > 0`）：`修改单价` → `priceState = { visible: true, student: row }`；
  - `ACTIVE` → `暂停`、`结课`、`退课`；
  - `PAUSED` → `恢复`、`退课`；
  - `WITHDRAWN` → `复课`；
  - `CLOSED` → 无状态项（不渲染下拉）。
    点击 → `actionState = { visible: true, student: row, action }`。
- **交互与刷新**：
  - `StudentFormDialog @saved`：新增 → `search()`（`id DESC` 排序，回第 1 页）；编辑 → `reload()`；若抽屉打开的是该生 → `drawerRef.reloadDetail()`。
  - `StudentPriceDialog @saved`：`reload()`；抽屉打开时同步 `reloadDetail()`。
  - `StudentActionDialog @success(result)`：关闭；`reload()`；若 `action === 'withdraw'` 且 `result.settlement` 非空 → 打开 `WithdrawResultDialog`；抽屉打开时 `reloadDetail()`。
  - `StudentDetailDrawer @edit(row)` → 关闭抽屉并打开编辑弹窗（`formState = { visible: true, studentId: row.id }`）；`@edit-price(row)` → 打开改单价弹窗。
- **加载 / 空态**：表格 `v-loading`，默认 `empty-text="暂无学生"`；无数据时筛选区仍可用。
- **接口**：`student.listStudents`（#8）。

#### 4.3.2 `StudentFormDialog.vue`（新增 / 编辑档案，含新建时的分学科收费标准）

- Props `{ modelValue: boolean; studentId: number | null }`（`null` = 新增）；emits `update:modelValue`、`saved(detail: StudentDetailVO)`。`el-dialog width="580px"` `:close-on-click-modal="false"`，标题 `studentId ? '编辑学生' : '新增学生'`。
- 打开时（`watch(modelValue)`）：`subjectsStore.loadEnabled()`；新增 → 重置模型并生成 `priceRows = enabled.map(s => ({ subjectId: s.id, subjectName: s.name, unitPriceYuan: null as number | null }))`（**每个启用学科一行**，不提供「添加学科」行——避开 spec「第一版不为既有学生新增第二门课入口」）；编辑 → `getStudent(studentId)` 回填档案字段（不加载 `priceRows`，编辑态不维护单价，仅提示「修改单价请使用列表「更多 → 修改单价」」）。
- 表单（`label-width="88px"`，`el-row :gutter="12"` 两列布局）：
  | 字段 | 控件 | 校验 / 长度 | 说明 |
  |---|---|---|---|
  | `name` | `el-input` maxlength 20 | 必填，1–20 | 学生姓名 |
  | `gender` | `el-select`（`enums.options('gender')`，clearable） | 选填 | 空 → 请求不传 |
  | `grade` | `el-input` maxlength 10 | 必填，1–10 | placeholder「如 高一」 |
  | `parentName` | `el-input` maxlength 20 | 选填 | 家长联系人 |
  | `parentPhone` | `el-input` maxlength 11 | 选填，非空 `phoneRule` | 家长电话 |
  | `school` | `el-input` maxlength 30 | 选填 | 就读学校 |
  | `address` | `el-input` maxlength 60 | 选填 | 家庭住址 |
  | `remark` | `el-input type="textarea"` maxlength 100 show-word-limit | 选填 | 备注 |
  | 收费标准（仅新增） | 每个启用学科一行：学科名（只读）+ `el-input-number`（元/节，`:min="0.01" :max="99999" :step="10" :precision="2" controls-position="right"`） | 必填，0.01–99999 | 底部 `.cell-sub`「收费标准按「学生 + 学科」记录；保存后自动为该生开设对应课程。」 |
- 提交：
  - 新增：`validate()` + 校验 `priceRows.length ≥ 1` 且每行 `unitPriceYuan` 合法 → `createStudent({ name, gender: gender || undefined, grade, address, parentName, parentPhone, school, remark, prices: priceRows.map(r => ({ subjectId: r.subjectId, unitPrice: yuanToCents(r.unitPriceYuan!) })) })`（`POST /api/students/create`）→ `ElMessage.success('已新增学生，已自动开设课程')`；
  - 编辑：`updateStudent(studentId, { name, gender: gender || undefined, grade, address, parentName, parentPhone, school, remark })`（`POST /api/students/{id}/update`）→ `ElMessage.success('已保存学生资料')`；
  - 成功 emit `saved(student)` 并关闭。错误：`40001` → `applyServerErrors`（字段名同契约：`name/gender/grade/address/parentName/parentPhone/school/remark/prices`）；`40902`、`42201`（学科已停用）由请求层提示；提交中 `loading`。
- 空态：启用学科为空 → 收费行区显示提示「暂无启用学科，无法建档」并禁用提交（设计拟稿）。

#### 4.3.3 `StudentPriceDialog.vue`（改单价）

- Props `{ modelValue: boolean; studentId: number; studentName: string; prices: StudentPriceVO[] }`；emits `update:modelValue`、`saved(price: StudentPriceVO)`。`el-dialog title="修改单价" width="440px"`。
- 字段：`subjectId`（`el-select`，选项 = `prices`，默认第一项；仅一项时禁用）、`unitPriceYuan`（`el-input-number` 0.01–99999，precision 2，step 10，初值 `centsToYuan(当前选中单价)`）。提示 `.hint-box`：「当前单价 ¥x/节。改价只影响之后新生成的收费单，不修改已生成收费单上的单价快照。」（spec student-profile）。
- 提交：`updateStudentPrice(studentId, subjectId, { unitPrice: yuanToCents(unitPriceYuan) })`（`POST /api/students/{id}/prices/{subjectId}`）→ `ElMessage.success('单价已更新')` → emit `saved` → 关闭。错误：`40001` → 回填 `unitPrice`；`40401` 请求层提示。

#### 4.3.4 `StudentActionDialog.vue`（状态操作：结课 / 暂停 / 恢复 / 退课 / 复课）

- Props `{ modelValue: boolean; student: StudentListItemVO; action: 'close' | 'pause' | 'resume' | 'withdraw' | 'reopen' }`；emits `update:modelValue`、`success(result: StudentStateResultVO)`。
- 基于 `<OpConfirmDialog>` 封装（统一备注 + 图片）：
  | action | title | okText | danger | hint（对齐原型） | 接口 |
  |---|---|---|---|---|---|
  | `close` | 学生 · 结课 | 确认结课 | 否 | `{name} · 名下课程同步结课，后续不再排课` | `closeStudent`（#13） |
  | `pause` | 学生 · 暂停 | 确认暂停 | 否 | `{name} · 未上课次标记暂停待排，费用不退；恢复后作为顺延补上` | `pauseStudent`（#14） |
  | `resume` | 学生 · 恢复 | 确认恢复 | 否 | `{name} · 暂停期间未上的课次转入顺延待补，下月排课时补上；原收费单不重复收` | `resumeStudent`（#15） |
  | `withdraw` | 学生 · 退课 | 确认退课 | **是** | `{name} · 整退结算：已收收费单按未上节数生成退费单；未收收费单已上为 0 置已取消、已上 > 0 按已上节数重算仍为未收；未上活记录作废` | `withdrawStudent`（#16） |
  | `reopen` | 学生 · 复课 | 确认复课 | 否 | `{name} · 按当天单价新建一轮课程，旧课程保持结课留档；已退费单不追溯` | `reopenStudent`（#17） |
- 复课扩展字段（`OpConfirmDialog` 默认插槽）：`priceRows = student.prices.map(p => ({ subjectId, subjectName, unitPriceYuan: centsToYuan(p.unitPrice) }))`，每行 `el-input-number`（0.01–99999，precision 2，必填）；提交前校验每行合法后组成 `prices: [{ subjectId, unitPrice: yuanToCents(v) }]`。
- `@confirm(payload)`：`loading = true` → 调用对应接口：普通四类传 `{ remark: payload.remark, attachmentIds: payload.attachmentIds }`；`reopen` 传 `{ prices, remark, attachmentIds }`。
  - 成功：关闭对话框 → `ElMessage.success(...)`：close「{name} · 结课成功」/ pause「{name} · 暂停成功，未上课次已标记暂停待排」/ resume「{name} · 恢复成功，暂停待排课次已转入顺延待补」/ withdraw「{name} 已退课，已完成整退结算」/ reopen「{name} · 复课成功，已按当天单价新建课程」→ emit `success(result)`。
  - 失败：`42206`（当前状态不允许）、`42210`（数据异常）由请求层提示，弹窗保持打开；父组件可在失败后 `reload()` 同步最新状态（设计拟稿）。

#### 4.3.5 `WithdrawResultDialog.vue`（退课结算结果）

- Props `{ modelValue: boolean; studentName: string; result: StudentStateResultVO | null }`；`el-dialog title="退课结算结果" width="560px"`（`append-to-body`）。数据取 `result.settlement`：
  1. 摘要 `.hint-box`：`状态：{fromStatusLabel} → {toStatusLabel} · 受影响课次 {affectedLessonCount} 节（作废 {voidedLessonCount} 节）`。
  2. **退费单**（`refunds` 非空）：逐行 `${billMonth} 收费单 · ¥${formatYuan(totalAmount)}（待退，退费单 #${refundId}）`。
  3. **已取消收费单**（`cancelledBillIds` 非空）：`收费单 #${id}（已取消）`。
  4. **重算收费单**（`recalculatedBills` 非空）：逐行 `${month} 收费单：原 ¥${formatYuan(oldTotalAmount)} → 新 ¥${formatYuan(newTotalAmount)}` + 明细行 `${subjectName} ${lessonCount} 节 × ¥${formatYuan(unitPrice)}`。
  5. **未挂账退款**（`refundPendingIds` 非空）：`已生成未挂账退款 ${n} 笔（#${ids.join('、#')}），可在工作台待办或「退费单」页处理`。
  6. **线下收取提示**（`offlineCollectLessons` 非空，橙色警示 `.hint-box`）：标题「以下已上课次未绑定收费单，请按当前单价线下向家长收取，不进系统账务：」+ 逐行 `${lessonDate} ${subjectName} · ¥${formatYuan(unitPrice)}/节`。
  7. `settlement === null` 时只显示摘要。底部按钮「知道了」。空列表区块不渲染。

#### 4.3.6 `StudentDetailDrawer.vue`（学生详情抽屉）

- Props `{ modelValue: boolean; studentId: number | null }`；emits `update:modelValue`、`edit(student: StudentDetailVO)`、`edit-price(student: StudentDetailVO)`；`el-drawer size="680px" :with-header="false"`（原型 640px，时间线/表格略加宽为设计拟稿），`defineExpose({ reload, reloadDetail })`。
- 打开时（`watch(() => [props.modelValue, props.studentId])`）：`reloadDetail()` → `getStudent(id)`；`tab = 'lessons'`；4 个 tab 各自 `usePagination`（首次激活时加载，之后由 `reload()` 统一刷新）：
  | Tab（label） | fetcher（接口） | 列 / 内容 |
  |---|---|---|
  | 课次 `lessons` | `listLessons({ studentId, includeDead: true, page, size })`（#24） | 日期（`lessonDate ?? '—'`）、时段（`slotName slotStart-slotEnd`，下方 `isMakeup` 显示「顺延」tag）、学科、状态 `StatusTag`、时长（PARTIAL 显示 `实上 x / 少 y`，其余 `formatMinutes(plannedMinutes)`）、计费归属（`billId ? billMonth + ' 收费单' : '未计费'`）、课后记录（`hasNote ? '已有记录' : '—'`）；空态「暂无课次」 |
  | 收费单 `bills` | `listBills({ studentId, page, size })`（#34） | 月份、明细摘要（同 §4.8.1 `billSummaryText`）、金额（`formatYuan(totalAmount)`）、状态 `StatusTag kind="bill"`、收款日期（`paidDate ?? '—'`）；空态「暂无收费单」 |
  | 退费单 `refunds` | `listRefunds({ studentId, page, size })`（#38） | 退费日期（`refundDate ?? '—'`）、原收费单 `billMonth`、明细（`items.map(i => \`${i.subjectName} ${i.lessonCount} 节 × ¥${formatYuan(i.unitPrice)}\`).join('，')`）、金额、状态 `StatusTag kind="refund"`；空态「暂无退费单」 |
| 操作记录 `logs`|`listStudentOperationLogs(id, { page, size })`（#18） | `<OperationTimeline :logs="logs.list" :loading="logs.loading" />` + 分页（size 20）；空态由时间线组件展示「暂无操作记录」 |
- 区块结构：
  1. 头部 `.drawer-title`：`{detail.name}` + `<StatusTag kind="student" />` + `编辑资料`（link → emit `edit(detail)`）+ `关闭`（link → `update:modelValue(false)`）。
  2. `el-descriptions :column="2" size="small" border`：年级、在读状态（`statusLabel`）、性别（`genderLabel || '—'`）、家长联系人、家长电话、就读学校、家庭住址、备注（span 2）；**收费标准**（span 2）：逐行 `${subjectName} ¥${formatYuan(unitPrice)}/节` + 每行 `改价` link（emit `edit-price(detail)`）；**课程**（span 2）：逐行 `${subjectName} · ${statusLabel} · 第 ${round} 轮`（无课程显示 `—`）。
  3. 汇总条 `.hint-box`（来自 `detail.summary`）：`已上 {taughtCount} 节（完成 {completedCount} · 部分 {partialCount}）· 待上 {pendingCount} 节（暂停待排 {pausedPendingCount}）· 顺延待排 {deferredPendingCount} 节 · 有效课次 {liveLessonCount} 节`。
  4. `el-tabs v-model="tab"`，每个 tab-pane 内为 `el-table size="small" max-height="300"` + 紧凑分页（`layout="total, prev, pager, next"`，size 20，`small`）。
- 加载 / 空态：抽屉主体 `v-loading="detailLoading"`；各 tab 表格 `v-loading` + `empty-text`。
- 接口：`student.getStudent`（#10）、`student.listStudentOperationLogs`（#18）、`lesson.listLessons`（#24）、`billing.listBills`（#34）、`billing.listRefunds`（#38）。

### 4.4 学科管理（`views/admin/SubjectsView.vue`，只读）

- **路由 / 布局**：`/admin/subjects`（name `admin-subjects`），AdminLayout。
- **状态**：`rows = computed(() => subjectsStore.all)`、`loading`；`onMounted(() => subjectsStore.loadAll(true))`（`POST /api/subjects` 不带 `enabledOnly`）。
- **区块结构**：单个 `.panel`：`.panel-head.br`（title「学科列表」，sub「当前仅开设语文；学科由系统统一开通，暂不支持在此增删改」）；`el-table` 列：`学科`（`name`，`.cell-strong`）、`启用状态`（`el-tag :type="enabled ? 'success' : 'info'"`，文案 启用/停用）、`排序`（`sortOrder`）、`开课学生`（`${studentCount} 人`）、`收费区间（元/节）`（`formatPriceRange(priceMin, priceMax)`）。**无操作列、无任何新增/编辑/删除/停用按钮**（spec subject-catalog）。
- **加载 / 空态**：`v-loading`，`empty-text="暂无学科"`。
- **接口**：`subject.listSubjects`（#7，经 `subjectsStore.loadAll`）。

### 4.5 时段模板（`views/admin/SlotsView.vue` + `views/admin/slots/SlotFormDialog.vue`）

#### 4.5.1 列表页 `SlotsView.vue`

- **路由 / 布局**：`/admin/slots`（name `admin-slots`），AdminLayout。
- **状态**：`slots = ref<SlotVO[]>([])`、`loading`、`sorting = ref(false)`、`formState = { visible: false, slot: null as SlotVO | null }`。
- **区块结构**：
  1. `.panel-head.br`：title「时段模板」，sub「月历列头使用的时段；修改只影响以后排课，已排课次保留当时的时间快照」；右侧 `新增时段` 主按钮（`Plus`）。
  2. `el-table` 列：`时段名称`（`.cell-strong`）、`开始时间`（`startTime`，`.num`）、`结束时间`（`endTime`，`.num`）、`计划时长`（`formatMinutes(row.plannedMinutes)`，来自服务端推导字段）、`排序`（`sortOrder`）、`操作`：`上移`（首行禁用）、`下移`（末行禁用）、`编辑`、`删除`（`type="danger"` link，设计拟稿）。
  3. `.panel-foot`：左侧 `.muted`「共 {slots.length} 个时段」。
- **交互**：
  - 加载：`load()` → `listSlots()`（#19）。
  - 排序 `move(index, delta)`：`sorting` 防并发 → 本地生成新顺序数组并乐观更新 → `sortSlots({ slotIds: next.map(s => s.id) })`（#23，必须为全部 ID 的一个排列）→ 成功 `slots.value = res`（后端返回排序后的 `SlotVO[]`）+ `ElMessage.success('排序已更新')`；失败 → `load()` 回滚（错误由请求层提示）。
  - 删除 `onDelete(row)`：`ElMessageBox.confirm(\`删除时段「${row.name}」后将不再出现在排课网格；已排课次保留原时段快照，不受影响。是否继续？\`, '删除时段', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })`→`deleteSlot(row.id)`（#22）→ `ElMessage.success('已删除时段')`→`load()`。
  - 新增/编辑：打开 `SlotFormDialog`；`@saved` → `load()`。
- **加载 / 空态**：`v-loading`，`empty-text="暂无时段模板，请点击「新增时段」"`。
- **接口**：`slot.listSlots`（#19）、`slot.deleteSlot`（#22）、`slot.sortSlots`（#23）。

#### 4.5.2 `SlotFormDialog.vue`

- Props `{ modelValue: boolean; slot: SlotVO | null }`；emits `update:modelValue`、`saved(slot: SlotVO)`。`el-dialog :title="slot ? '编辑时段' : '新增时段'" width="440px" :close-on-click-modal="false"`。
- 字段：`name`（必填 1–10，maxlength 10，placeholder「如 上午」）；`startTime`（`el-time-select` `start="07:00" step="00:30" end="22:00"`，placeholder 开始时间，设计拟稿时间范围）；`endTime`（`el-time-select` `start="07:30" step="00:30" end="22:30"`）；自定义校验 `endTime > startTime`，否则「结束时间需晚于开始时间」。
- 预览（`.hint-box`，两时间均有效时）：`计划时长：${diffMinutes(startTime, endTime)} 分钟（${formatMinutes(diffMinutes)}）`（计划时长由服务端推导，前端仅预览）。
- 底部说明 `.cell-sub`：「只改名称与时间，不设停用；已排课次保留排课时的时间快照。」
- 提交：`createSlot({ name, startTime, endTime })`（#20）或 `updateSlot(slot.id, { name, startTime, endTime })`（#21，全量覆盖）→ 成功 `ElMessage.success(slot ? '已保存时段，已排课次保留原时间快照' : '已新增时段')` → emit `saved(res)` → 关闭。错误：`40001` → `applyServerErrors`（name/startTime/endTime）；`40401` 请求层提示。

### 4.6 排课管理（`views/admin/ScheduleView.vue` + `views/admin/schedule/*` + `composables/useScheduleDraft.ts`）

> 依赖决策：D6（保存编排）、D11（拆分 `StudentPool / ScheduleGrid / useScheduleDraft`，原生 HTML5 拖拽）。契约口径：§8.1 网格数据、§8.2 批量保存、§1.7.15 冲突原因、§1.7.16 `billGenerateAction`。

#### 4.6.1 路由与文件分工

| 文件                                             | 职责                                                                                                                                                                                                       |
| ------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `views/admin/ScheduleView.vue`                   | 页面壳：工具栏、banner、三栏布局；持有 `subjectId / month / grid / loading / saving / staleWarning` 与草稿、棋盘两个 composable；编排加载、保存、放弃草稿                                                  |
| `views/admin/schedule/useScheduleBoard.ts`       | 视图模型与拖拽编排：`BoardChip / BoardCellView / BoardDayView` 构建、投影棋盘（base + 草稿叠加）、`checkDrop` 即时校验、`DragPayload` 状态机、所有 `onXxxDragStart / onXxxDrop / onDragEnd / onRemoveChip` |
| `views/admin/schedule/StudentPool.vue`           | 左侧「学生」面板（搜索、可拖拽学生 chip、取消区 drop 目标）                                                                                                                                                |
| `views/admin/schedule/ScheduleGrid.vue`          | 月历网格（行=整月每天，列=时段模板），chip 渲染/拖拽源/落点/冲突高亮/× 按钮                                                                                                                                |
| `views/admin/schedule/DeferredPool.vue`          | 左侧下方「顺延待补」面板（卡片状态：待补 / 已排入 / 冲突 / 其他学科；拖拽源 + 取消区 drop 目标）                                                                                                           |
| `views/admin/schedule/DeferredConfirmDialog.vue` | 保存前顺延清单确认弹窗（只列清单与数量，无表单）                                                                                                                                                           |
| `views/admin/schedule/ScheduleResultDialog.vue`  | 保存结果弹窗（成功/冲突/收费单结果/顺延汇总）                                                                                                                                                              |
| `composables/useScheduleDraft.ts`                | 草稿队列、localStorage 持久化、恢复/校验/合并（§4.6.8）；纯函数可单测                                                                                                                                      |
| `views/admin/schedule/scheduleSelection.ts`      | 按教师维度持久化排课页上次选择的月份 / 学科（localStorage key `schedule.selection:{teacherId}`）；读取时校验月份格式与学科 id，损坏或非法字段忽略                                                          |

#### 4.6.2 页面状态与加载流程（`ScheduleView.vue`）

- 状态：`subjectId = ref<number | null>(null)`、`selectionTeacherId = auth.teacher?.id ?? 0`、`storedSelection = selectionTeacherId > 0 ? loadScheduleSelection(selectionTeacherId) : null`（`scheduleSelection.ts`，key `schedule.selection:{teacherId}`）、`month = ref<string>(storedSelection?.month ?? nextMonth(currentMonth()))`（优先恢复上次选择；无记录时**默认打开下月**，对齐「月末排下月」）、`grid = ref<ScheduleGridVO | null>(null)`、`loading = ref(false)`、`saving = ref(false)`、`staleWarning = ref<string | null>(null)`、`deferredDialogVisible`、`resultVisible`、`saveResult = ref<ScheduleSaveResultVO | null>(null)`、`loadSeq`（请求序号丢弃过期响应）。
- `const draft = useScheduleDraft()`；`const board = useScheduleBoard({ draft, grid, subjectId, loading })`（`useScheduleBoard` 入参见 §4.6.7）。
- 初始化 `onMounted`：
  1. `void enums.ensureLoaded()`、`const subjects = await subjectsStore.loadEnabled(true)`；
  2. 无启用学科 → `subjectId = null`、`grid = null`，页面显示空态「暂无启用学科，无法排课」；
  3. 否则优先使用 `storedSelection.subjectId`（该学科仍存在于启用列表时），否则取 `subjects[0].id`；`month` 已在初始化时由上次选择 / 下月确定；
  4. `watch([subjectId, month], onSubjectOrMonthChange)`：清空拖拽与 `staleWarning` → `persistSelection()` → `loadGrid()`（首次挂载设好 `subjectId` 后触发）。
- `loadGrid()`：
  ```ts
  loading.value = true;
  staleWarning.value = null;
  const my = ++loadSeq;
  try {
    const g = await getScheduleGrid({
      subjectId: subjectId.value!,
      month: month.value,
    }); // #32
    if (my !== loadSeq) return;
    grid.value = g;
    const r = draft.init(g, {
      teacherId: auth.teacher!.id,
      month: month.value,
      subjectId: subjectId.value!,
    });
    if (r.restored)
      ElMessage.info(`已恢复未保存草稿（${r.restoredCount} 项变更）`);
    if (r.warning) staleWarning.value = r.warning;
  } catch {
    /* 请求层已提示；保留空态/上次数据 */
  } finally {
    if (my === loadSeq) loading.value = false;
  }
  ```
- 选择持久化：`persistSelection()` 在学科 / 月份变化时写入 `schedule.selection:{teacherId}`（`{ month, subjectId }`）；无记录时默认下月 + 首个启用学科。刷新后按恢复的月份 / 学科加载网格，`loadGrid` 内 `draft.init` 以同一 `(teacherId, month, subjectId)` 恢复对应草稿并 `ElMessage.info` 提示。
- 切换学科 / 月份：草稿按 `draft:{teacherId}:{month}:{subjectId}` 隔离持久化（§4.6.8），切换**不丢**当前草稿；切回时 `init` 自动恢复并 `ElMessage.info` 提示。每次切换清空 `board.dragPayload` 与 `staleWarning`。
- `discardDraft()`（工具栏「放弃草稿」，设计拟稿）：`ElMessageBox.confirm('确定放弃当前未保存的排课改动吗？','放弃草稿',{ type:'warning', confirmButtonText:'放弃', cancelButtonText:'取消' })` → `draft.clear()` → `board.clearDrag()`。

#### 4.6.3 顶部工具栏与 banner

- 工具栏（`.sched-bar`）：
  1. 学科选择器 `el-select v-model="subjectId"`（选项来自 `subjectsStore.enabled`，宽 110px）；
  2. `<MonthSwitcher v-model="month" />`（‹ › 任意月份；只读月份由后端 `editable=false` 标识，页面显示只读 banner）；
  3. 草稿标记：`draft.dirty` 时 `<el-tag type="warning" size="small" effect="light">有未保存的改动 · {draft.changes.length} 项</el-tag>`；
  4. 提示文案（`.muted`）：`按「{学科名}」排整月 · 一格一人 · 冲突按当前时段模板起止时间计算`；
  5. `.push` 右侧：`放弃草稿`（仅 `draft.dirty` 显示，link/danger）→ `discardDraft()`；`保存排课` 主按钮（`:loading="saving"`，`:disabled="!canSave"`，`canSave = computed(() => !!grid.value && grid.value.editable && draft.dirty.value && !loading.value && !saving.value)`）。
- 提示条（位于工具栏下方，依次渲染）：
  | 条件 | 组件 / 文案 |
  |---|---|
  | `staleWarning` 非空 | `<el-alert type="warning" show-icon :title="staleWarning" @close="staleWarning = null" />` |
  | `grid && !grid.editable` | `<el-alert type="info" :closable="false" title="当前月份只读：仅当月（今天及之后）与下月可排课" />` |
  | `grid && grid.editable && grid.editableFromDate` | 文案（设计拟稿）：`可编辑范围：{editableFromDate} 至 {editableToDate}（当月仅今天及之后可编辑）` |
  | `conflictCount > 0` | `<el-alert type="warning" :closable="false" :title="\`有 ${conflictCount} 项变更保存时冲突未生效，已在对应格子标红；请调整后重新保存\`" />`|
|`grid && grid.slots.length === 0` | 空态块：`尚未配置时段模板，无法排课`+ 按钮「去配置时段模板」→`router.push('/admin/slots')`（不渲染网格/保存按钮） |
- 布局：`.sched-wrap`（flex，gap 12px）= `.sched-side`（宽 220px，纵向 `StudentPool` + `DeferredPool`）+ `.grid-wrap`（`ScheduleGrid`，`v-loading="loading"`，`max-height: calc(100vh - 168px)` 滚动）。由 `board.dragPayload` 为 `lesson`（服务端或草稿虚拟）时 `.sched-side` 两块面板与页面根 `.page` 均可作为「取消区」（`drop` → `board.onCancelZoneDrop()`），格子与面板的 `drop` 均 `.stop.prevent` 阻止冒泡到根。

#### 4.6.4 `StudentPool.vue`

- Props：`students: ScheduleGridVO['students']`（契约 §8.1：在读且该学科有在读课程，`unitPrice` 分）。
- Emits：`student-drag-start(e: DragEvent, student)`、`drag-end()`、`cancel-drop()`。
- 内部：`poolKw = ref('')` → `filtered = computed(() => students.filter(s => !kw || s.name.includes(kw)))`（本地过滤，不发请求）；`poolKw` 输入 `maxlength 20`（设计拟稿）。
- 结构（对齐原型 `.side-panel`）：`.side-head`「学生」+ `.cnt`「{filtered.length} 人」；`.side-search` `el-input size="small" placeholder="搜索学生" clearable`；`.side-body`：每个学生 `.pool-chip`（`draggable="true"`，`@dragstart="emit('student-drag-start', $event, s)"`，`@dragend`）显示 `name` + `.sub` `grade`；空态「没有符合条件的在读学生」；`.side-tip`「拖入右侧格子排课；把课次拖回左侧取消」。
- 面板根 `@dragover.prevent @drop.stop.prevent="emit('cancel-drop')"`（取消区）。

#### 4.6.5 `DeferredPool.vue`

- Props：`cards: DeferredCardVO[]`（`grid.deferred`，教师**全部**学科顺延待排）、`currentSubjectId: number`、`placements: Record<number, DeferredPlacement>`、`dragging: boolean`。
  - `DeferredPlacement = { clientId: string; date: string; slotId: number; slotName: string; slotStart: string; slotEnd: string; conflict?: ScheduleConflictVO }`（由 `useScheduleBoard` 从草稿 `DEFER_MAKEUP` 派生）。
- Emits：`deferred-drag-start(e, card)`、`drag-end()`、`cancel-drop()`、`cancel-placement(originLessonId: number)`。
- 展示：`.side-head`「顺延待补」+ `.cnt`「{unplacedCount} 节待补」（`unplacedCount = cards.filter(c => !placements[c.originLessonId]).length`）；
  - 每张卡片 `.pool-chip.mk`（`:class="{ placed: !!placement }"`）：
    - 第一行：`{studentName}` + `.sub`「原 {card.sourceMonth}」；
    - 第二行 `.sub`：未排入 → `{subjectName} · {slotName} · 待补`；已排入 → `已排入 {shortDate(placement.date)} {placement.slotName}`（冲突时加 `<el-tag type="danger" size="small">冲突</el-tag>` + `el-tooltip` 原因）；其他学科（`card.subjectId !== currentSubjectId`）→ `其他学科，请在「{card.subjectName}」排课中补课`；
  - 可拖拽条件：`card.subjectId === currentSubjectId`（已排入的卡片仍可拖拽改落点）；其他学科卡片 `draggable="false"`、`@dragstart.prevent`、置灰样式 `.placed` + tooltip。
  - 已排入卡片右侧显示 `×` 按钮（`title="取消排入"`）→ `emit('cancel-placement', card.originLessonId)`。
  - 空态「暂无顺延待补」；`.side-tip`「拖入格子即补课，保存时确认；继承原收费单，不重复收费」；面板根为取消区（拖已排入/虚拟顺延课到此 → `cancel-drop`）。

#### 4.6.6 `ScheduleGrid.vue`

- Props：`days: BoardDayView[]`、`slots: SlotVO[]`、`dragging: boolean`、`dragOverKey: string`、`editable: boolean`、`currentSubjectId: number`。
- Emits：`cell-drag-over(date, slotId)`、`cell-drag-leave(date, slotId)`、`cell-drop(date, slotId)`、`chip-drag-start(e, chip, day, cell)`、`chip-drag-end()`、`chip-remove(chip)`。
- 视图模型（`useScheduleBoard.ts` 导出）：

```ts
export interface BoardChip {
  key: string; // 唯一 key：`s-${lessonId}` / `c-${clientId}`
  kind: "server" | "moved" | "added" | "makeup"; // server=原位课次；moved=草稿 MOVE 落点；added=草稿 ADD；makeup=草稿 DEFER_MAKEUP
  lessonId?: number;
  clientId?: string; // 草稿变更 clientId（server 原位课次挂 REMOVE 冲突时亦有）
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  status: string; // PENDING/COMPLETED/PARTIAL（草稿虚拟一律 PENDING）
  statusLabel: string;
  pausedPending: boolean;
  isMakeup: boolean;
  billId: number | null;
  movable: boolean; // 可拖拽
  reason?: string; // 不可拖拽时的 tooltip 原因
  conflict?: ScheduleConflictVO; // 保存响应回填的冲突
}
export interface BoardCellView {
  slotId: number;
  key: string /* `${date}#${slotId}` */;
  editable: boolean;
  chips: BoardChip[];
}
export interface BoardDayView {
  date: string;
  day: number;
  weekdayLabel: string;
  weekend: boolean;
  editable: boolean;
  cells: BoardCellView[];
}
```

- 网格渲染（对齐原型 `table.tgrid`）：
  - 表头：`日期`（sticky 左列）+ 每个时段 `{slot.name}` + `.th-time` `{slot.startTime}-{slot.endTime}`；
  - 行：`day.day`（大号数字）+ `weekdayLabel`（周末 `.we` 红色）；`!day.editable` 时行头/格子加 `.ro`（底色 `#fafbfc`）；
  - 格子 `td.cell`（`:class="{ ro: !cell.editable, over: dragging && dragOverKey === cell.key }"`），事件：`@dragover.prevent="emit('cell-drag-over', day.date, cell.slotId)"`、`@dragleave="emit('cell-drag-leave', day.date, cell.slotId)"`、`@drop.prevent.stop="emit('cell-drop', day.date, cell.slotId)"`；
  - 格内逐个 `BoardChip` 渲染 `div.chip`（`.cell.chips` 允许纵向堆叠，冲突 ghost 可叠加在占用者下方）：
    - 样式类：`kind==='server'` 且 `status==='COMPLETED'` → `.done`；`status==='PARTIAL'` → `.part`；`isMakeup || kind==='makeup'` → `.mk`；`kind==='added' || kind==='moved'` → 草稿态 `.draft`（虚线边框 `#2b62e6`）；`chip.conflict` → `.conflict`（红框 `#d03050`、底 `#fff1f0`、字 `#d03050`）；`movable` → `.draggable`；
    - 内容：`studentName`；`isMakeup` → `<span class="mktag">顺延</span>`；其他学科（`subjectId !== currentSubjectId`）→ `.sub` 显示 `subjectName`（置灰）；
    - `draggable="${chip.movable}"`，`@dragstart="emit('chip-drag-start', $event, chip, day, cell)"`、`@dragend="emit('chip-drag-end')"`；
    - 可取消（`movable` 或冲突项）时 hover 显示 `×` 按钮 `.cx`（`@click.stop="emit('chip-remove', chip)"`）；`server` 且 `billId != null` 的 chip：`movable` 为 true（允许调课），点 `×` 由 board 拦截并提示（§4.6.7）；
    - `el-tooltip`：`chip.conflict` → `conflictTooltip(chip.conflict)`（§4.6.10）；否则 `chip.reason` 非空时显示原因；均无则不包 tooltip。
- 空格且 `!day.editable`：不渲染任何可交互元素；`dragging` 时不可编辑格不显示 `.over` 高亮。

#### 4.6.7 拖拽载荷、事件矩阵与即时校验（`useScheduleBoard.ts`）

**入参**：`{ draft: ReturnType<typeof useScheduleDraft>; grid: Ref<ScheduleGridVO | null>; subjectId: Ref<number | null>; loading: Ref<boolean> }`。

**状态**：`dragPayload = ref<DragPayload | null>(null)`、`dragOverKey = ref('')`、`dragOverCell = ...`。

```ts
export type DragPayload =
  | { kind: "student"; studentId: number }
  | { kind: "deferred"; originLessonId: number }
  | {
      kind: "lesson";
      source: "server";
      lessonId: number;
      originDate: string;
      originSlotId: number;
    }
  | {
      kind: "lesson";
      source: "draft";
      clientId: string;
      changeType: "ADD" | "DEFER_MAKEUP";
    };

export interface DropResult {
  ok: boolean;
  status?: "applied" | "reset" | "noop";
  message?: string;
}
```

**DataTransfer 约定**：`dragstart` 里设置内存态 `dragPayload`（唯一事实源），并 `e.dataTransfer.setData('text/plain', 标识串)` 兼容 Firefox，`effectAllowed = 'copy'`（student/deferred）或 `'move'`（lesson）；`dragend/onDragEnd` 清空 `dragPayload`、`dragOverKey`。`dragover` 时若 `dragPayload` 为空或目标格 `!day.editable` 则不设置高亮（`dropEffect = 'none'`），否则 `dragOverKey = \`${date}#${slotId}\``。

**事件矩阵**：

| #   | 拖拽源                                                                      | 落点 / 触发                                    | 前置条件（不满足则阻止 dragstart）                               | 前端即时校验（`checkDrop`）                                                                                                                                   | 结果 / 草稿变更                                                                                                                   | 提示（ElMessage，已通过校验的落地提示）                                                                                   |
| --- | --------------------------------------------------------------------------- | ---------------------------------------------- | ---------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| 1   | `StudentPool` 学生 chip                                                     | 网格格 `(date, slotId)`                        | 学生在池内（`grid.students`）                                    | 目标天 `editable`；该格占用（投影棋盘，任意学科有日期活课次）→ 拦截并提示**占用者姓名**；同学生同日时间重叠（投影棋盘含跨学科与草稿，当前时段模板起止）→ 拦截 | `draft.addFromPool(studentId, date, slotId)` → `ADD`                                                                              | `已排入：{name} · {M月D日} {slotName}（待保存）`                                                                          |
| 2   | 网格 `server` chip（`PENDING && !pausedPending && subjectId === 当前学科`） | 另一可编辑格 `(toDate, toSlotId)`              | `day.editable && chip.movable`                                   | 与源格相同 → `noop`；占用（排除自身）→ 拦截；同学生同日重叠（排除自身）→ 拦截；目标在当月且日期早于今天由 `day.editable` 兜底拦截                             | `draft.moveLesson({ id, lessonDate, slotId }, toDate, toSlotId)` → 新增或更新 `MOVE`；回到原格 → 删除 `MOVE`（`status: 'reset'`） | `已调课：{name} → {M月D日} {slotName}（待保存）`；`reset` 时 `已恢复原位`（设计拟稿）                                     |
| 3   | 网格草稿虚拟 chip（`added` / `makeup`）                                     | 另一可编辑格                                   | `day.editable`                                                   | 同上（排除自身 `clientId`）                                                                                                                                   | `draft.moveVirtual(clientId, toDate, toSlotId)`（原位更新 `date/slotId`，清冲突标记）                                             | 同 #2 文案                                                                                                                |
| 4   | 网格 `server` chip                                                          | 拖出到取消区（左侧面板 / 页面根）或点 chip `×` | `chip.movable`                                                   | `billId != null` → 拦截：`已计费课次不可取消，请改调课或顺延`（契约冲突码 `BILLED_CANNOT_REMOVE` 的前端预检）                                                 | `draft.removeLesson(lessonId)` → 若有 `MOVE` 则删 `MOVE` 再新增 `REMOVE`；若有冲突 `REMOVE` 则保持                                | `已取消排课：{name} · {M月D日}`                                                                                           |
| 5   | 网格草稿虚拟 chip（`added` / `makeup`）                                     | 取消区或点 `×`                                 | —                                                                | 无                                                                                                                                                            | `draft.removeVirtual(clientId)`                                                                                                   | `added`：`已取消排课：{name} · {M月D日}`；`makeup`：`已取消排入，顺延课仍挂在待补区`                                      |
| 6   | `DeferredPool` 待补卡片                                                     | 网格格 `(date, slotId)`                        | `card.subjectId === 当前学科`（否则 dragstart `preventDefault`） | 目标天 `editable`；已排入同一格 → `noop`；占用 → 拦截；该学生同日重叠（用 `card.studentId`）→ 拦截                                                            | `draft.makeupDeferred(originLessonId, date, slotId)` → 新增或更新 `DEFER_MAKEUP`                                                  | `已排入顺延课：{name}，保存时确认`                                                                                        |
| 7   | `DeferredPool` 已排入卡片 / 网格 `makeup` chip                              | 另一可编辑格                                   | 同上                                                             | 同上（排除自身变更）                                                                                                                                          | `draft.makeupDeferred(...)` 原位更新 / `draft.moveVirtual(...)`                                                                   | 同 #6 / #5                                                                                                                |
| 8   | `DeferredPool` 已排入卡片 或 `DeferredPool` / 网格 `makeup` chip            | 取消区 / 卡片 `×` / chip `×`                   | —                                                                | 无                                                                                                                                                            | `draft.removeVirtual(clientId)`（或按 `originLessonId` 找到 `DEFER_MAKEUP` 移除）                                                 | `已取消排入，顺延课仍挂在待补区`                                                                                          |
| 9   | 任意载荷                                                                    | 只读格（`!grid.editable` 或 `!day.editable`）  | —                                                                | 统一拦截                                                                                                                                                      | 不修改草稿                                                                                                                        | `当前月份只读，不可编辑` / `已过去的日期不可排课，仅当月今天及之后可编辑`                                                 |
| 10  | `COMPLETED` / `PARTIAL` / `pausedPending` / 其他学科 chip                   | —                                              | `movable=false`，`@dragstart.prevent`                            | 不可拖拽                                                                                                                                                      | —                                                                                                                                 | tooltip 原因：`已完成/部分上课课次不可拖拽` / `暂停待排课次不可操作` / `其他学科课次，请在对应学科排课中调整`（设计拟稿） |

**不能拖拽的 server chip 判定**（`buildBoard` 内）：`movable = day.editable && grid.editable && lesson.status === 'PENDING' && !lesson.pausedPending && lesson.subjectId === currentSubjectId`。已计费（`billId != null`）的 `PENDING` 课次**可以**调课（`MOVE` 继承 `billId`，契约 §8.2），只是不可取消。

**投影棋盘与即时校验算法**（`buildBoard` + `checkDrop`，均为纯计算，可在 `useScheduleBoard.ts` 中导出为纯函数便于复用）：

1. 索引：`slotMap = Map<slotId, SlotVO>`（当前时段模板，起止时间用于重叠计算）；`studentMap = Map<studentId, poolStudent>`；`deferredMap = Map<originLessonId, DeferredCardVO>`。
2. 收集 `baseLessons`：遍历 `grid.days[].cells[]`，记录 `lessonId → { date, slotId, lesson }`（`cells[].lesson` 已含任意学科的有日期活课次）。
3. 草稿索引：`moveByLessonId: Map<lessonId, ScheduleMoveChange>`、`removeByLessonId: Map<lessonId, ScheduleRemoveChange>`、`changesByCell: Map<'date#slotId', DraftChange[]>`（`ADD` / `DEFER_MAKEUP` / `MOVE` 按**目标**格归集）、`conflicts = draft.conflicts`。
4. 生成 `BoardDayView[]`：对 `grid.days` 逐日、逐 `cells`（与 `slots` 一一对应）：
   - `server` 原位：`cell.lesson` 存在，且未被 `REMOVE` 隐藏、未被 `MOVE` 移走 → 生成 `server` chip（`conflict` = 该 `lessonId` 的 `REMOVE` 冲突；`clientId` = 对应 `REMOVE` 变更的 clientId）；`movable` 按上式；`reason` 按不可拖原因。
   - 目标格附加 chip：遍历 `changesByCell[cellKey]`：
     - `ADD` → `kind:'added'`（学生取 `studentMap`；`init` 的 `reconcileDraft` 已剔除学生不在池的项，此处缺失则跳过）；`movable = cell.editable && grid.editable`；
     - `DEFER_MAKEUP` → `kind:'makeup'`（学生取 `deferredMap`，缺失则跳过）；`isMakeup = true`；`movable` 同上；
     - `MOVE` → `kind:'moved'`（学生/学科/状态取 `baseLessons.get(lessonId)`，缺失则跳过）；`movable` 同上；
     - 三者 `conflict = conflicts[change.clientId]`；`clientId = change.clientId`；`reason` 冲突时另由 `conflictTooltip` 展示。
   - 冲突 chip 与占位者同格时两者都渲染（`chips` 数组按 `server` 在前、草稿在后），`td.cell` 高度自适应。
5. **`checkCellOccupied(date, slotId, exclude?: { lessonId?: number; clientId?: string })`**：取投影棋盘该格 `chips`，过滤掉 `exclude` 指向的 chip（`chip.lessonId === exclude.lessonId` 或 `chip.clientId === exclude.clientId`——注意 `moved` chip 的 `lessonId` 同样用于排除自身）；仍有 chip → 返回 `{ studentName, subjectName, slotStart, slotEnd }`（**一格一人，跨学科同样占用**，含 `pausedPending` 的 `PENDING` 课次，与契约 §8.2 / 后端 §4.2 一致）。
6. **`checkStudentOverlap(studentId, date, slot, exclude?)`**：遍历投影棋盘 `date` 当天全部格子的 `chips`（含其他学科与草稿变更；过滤 `exclude` 指向的 chip 及 `studentId` 不同的 chip）；每个已有 chip 的区间取其所在格的 `slotMap` 起止时间；与目标时段 `[startTime, endTime)` 用 `isTimeOverlap` 判定（半开区间：`09:00-10:30` 与 `10:30-12:00` 不算重叠）；命中返回第一个冲突 `{ studentName, subjectName, slotStart, slotEnd }`。
7. **拦截提示文案**（设计拟稿，含占用者姓名/时间）：
   - 占用：`该格已有排课：{占用者姓名}（{占用者学科} · {slotStart}-{slotEnd}），请先调整`；
   - 重叠：`时间冲突：{学生姓名} 当日 {已有时段起止} 已有{已有学科}课，请调整时段`；
   - `drop` 返回 `{ ok:false, message }` → `ElMessage.warning(message)`，草稿不变。
8. 说明：前端只对**当前时段模板覆盖的网格内课次**做即时校验；模板被删除的跨学科课次、其他端并发修改等由服务端保存时二次校验并通过 `conflicts[]` 返回（契约 §8.2），前端以服务端结果为准（D11）。

**`useScheduleBoard` 返回**：`{ dragPayload, dragOverKey, days, placements, conflictCount, dragging, onStudentDragStart, onDeferredDragStart, onChipDragStart, onDragEnd, onCellDragOver, onCellDragLeave, onCellDrop, onCancelZoneDrop, onRemoveChip, clearDrag }`。

- `onChipDragStart(e, chip, day, cell)`：`!chip.movable` → `e.preventDefault()`；否则按 `chip.kind === 'server'` 生成 `{ kind:'lesson', source:'server', lessonId, originDate: day.date, originSlotId: cell.slotId }`，`added` → `{ kind:'lesson', source:'draft', clientId, changeType:'ADD' }`，`makeup` → `{ kind:'lesson', source:'draft', clientId, changeType:'DEFER_MAKEUP' }`；`moved` chip 视为 `server`（携带 `lessonId` 与当前投影位置 `originDate=day.date`）。
- `onCellDrop(date, slotId)`：取 `dragPayload` → 清高亮 → `const day = grid.days.find(d => d.date === date)` → 不可编辑拦截 → 按 `kind` 分支执行矩阵 #1–#8。
- `onCancelZoneDrop()`：仅 `kind==='lesson'` 时处理（矩阵 #4/#5/#8）；student/deferred 拖到取消区无动作。`onRemoveChip(chip)` 与取消区 drop 共用同一 `cancelChip(chip)` 逻辑。
- `onCellDragOver(date, slotId)`：`dragPayload` 非空且 `day.editable` → `dragOverKey = \`${date}#${slotId}\``；`onCellDragLeave` 仅当 key 相同才清空。

#### 4.6.8 草稿 `composables/useScheduleDraft.ts`（D11）

**localStorage key**：`draft:{teacherId}:{month}:{subjectId}`（D11；如 `draft:1:2027-02:1`）。排课页上次选择另存于 `schedule.selection:{teacherId}`（§4.6.2）；刷新时先按该选择确定月份 / 学科，再按本 key 恢复对应草稿。

**存储结构**：

```ts
export const DRAFT_SCHEMA_VERSION = 1;
export interface DraftBaseSnapshot {
  lessons: Array<
    [
      id: number,
      status: string,
      lessonDate: string | null,
      slotId: number | null,
      billId: number | null,
    ]
  >; // grid.days 中全部 cells[].lesson，按 id 升序
  deferredIds: number[]; // grid.deferred[].originLessonId 升序
}
export interface ScheduleDraft {
  schemaVersion: 1;
  teacherId: number;
  month: string; // YYYY-MM
  subjectId: number;
  changes: DraftChange[]; // 变更队列，按操作顺序；仅 ADD / MOVE / REMOVE / DEFER_MAKEUP
  baseSnapshot: DraftBaseSnapshot; // 最近一次与服务端对齐时的基线指纹（用于版本一致性判断）
  updatedAt: string; // ISO 8601（new Date().toISOString()）
}
```

- 变更队列语义（每个 `(lessonId)` / `(originLessonId)` 在队列中最多出现一条相关变更；同一 `clientId` 不重复提交，契约 `clientId` 1–64 且请求内唯一）：
  - `ADD { clientId, type:'ADD', studentId, date, slotId }`；二次移动 → 原位改 `date/slotId`；取消 → 删除。
  - `MOVE { clientId, type:'MOVE', lessonId, toDate, toSlotId }`；再次移动 → 原位改 `toDate/toSlotId`；移回原位 → 删除；对已有 `REMOVE` 的课次执行移动 → 删 `REMOVE` 再生成/更新 `MOVE`；对已有 `MOVE` 的课次执行取消 → 删 `MOVE` 再新增 `REMOVE`。
  - `REMOVE { clientId, type:'REMOVE', lessonId }`。
  - `DEFER_MAKEUP { clientId, type:'DEFER_MAKEUP', originLessonId, date, slotId }`；二次移动 → 原位改 `date/slotId`；取消 → 删除。
  - 每条变更的 `clientId = \`c-${Date.now().toString(36)}-${(++seq).toString(36)}\``（模块内自增，长度 ≤20，满足契约 1–64）。

**导出纯函数**：

| 函数                                                                                   | 行为                                                                                                                                            |
| -------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `draftStorageKey(ctx: DraftContext): string`                                           | `draft:${teacherId}:${month}:${subjectId}`                                                                                                      |
| `computeGridSnapshot(grid: ScheduleGridVO): DraftBaseSnapshot`                         | 收集 `cells[].lesson` 五元组（按 id 升序）+ `deferred[].originLessonId`（升序）；与顺序无关、对 status/lessonDate/slotId/billId 及新增/删除敏感 |
| `isSameSnapshot(a, b): boolean`                                                        | 结构深比较（JSON 序列化比较即可）                                                                                                               |
| `parseStoredDraft(raw: string \| null, ctx: DraftContext): ScheduleDraft \| null`      | JSON 解析失败、`schemaVersion !== 1`、`teacherId/month/subjectId` 与 ctx 不符、`changes` 非数组 → 返回 `null`（调用方清除该 key）               |
| `reconcileDraft(draft, grid, ctx): { changes: DraftChange[]; dropped: DraftChange[] }` | 逐条校验草稿可重放性，丢弃失效项（见下）                                                                                                        |

**`reconcileDraft` 失效判定**（丢弃项计入 `dropped`）：

- `grid.editable === false` → 全部丢弃；
- 目标日期（`ADD.date` / `MOVE.toDate` / `DEFER_MAKEUP.date`）在 `grid.days` 中找不到或 `day.editable !== true` → 丢弃；
- `ADD`：`studentId` 不在 `grid.students` → 丢弃；
- `MOVE` / `REMOVE`：`lessonId` 不在 `grid.days[].cells[].lesson`（`baseLessons`）中，或对应课次 `status !== 'PENDING' || pausedPending`，或源课次日期所在天 `!editable`（仅 `MOVE`/`REMOVE` 的源日期不可编辑时丢弃） → 丢弃；
- `DEFER_MAKEUP`：`originLessonId` 不在 `grid.deferred` → 丢弃；
- 同 `lessonId` 同时存在 `MOVE` 与 `REMOVE` 的异常数据（理论上不会产生）→ 保留队列中最后一条；
- 其余保留原顺序。

**Composable API**：

```ts
export function useScheduleDraft() {
  const ctx = ref<DraftContext | null>(null);
  const changes = ref<DraftChange[]>([]);
  const conflicts = ref<Record<string, ScheduleConflictVO>>({}); // clientId → 冲突
  const restored = ref(false);
  const staleWarning = ref<string | null>(null);
  const key = computed(() => (ctx.value ? draftStorageKey(ctx.value) : ""));
  const dirty = computed(() => changes.value.length > 0);
  const conflictCount = computed(() => Object.keys(conflicts.value).length);

  function init(
    grid: ScheduleGridVO,
    nextCtx: DraftContext,
  ): DraftRestoreResult;
  function rebase(grid: ScheduleGridVO): void;
  function addFromPool(
    studentId: number,
    date: string,
    slotId: number,
  ): ScheduleAddChange;
  function moveLesson(
    lesson: { id: number; lessonDate: string; slotId: number | null },
    toDate: string,
    toSlotId: number,
  ): "moved" | "reset";
  function moveVirtual(
    clientId: string,
    toDate: string,
    toSlotId: number,
  ): void;
  function removeLesson(lessonId: number): void;
  function removeVirtual(clientId: string): void;
  function makeupDeferred(
    originLessonId: number,
    date: string,
    slotId: number,
  ): ScheduleDeferMakeupChange;
  function applySaveResult(
    result: Pick<ScheduleSaveResultVO, "saved" | "conflicts">,
  ): void;
  function clear(): void;
  return {
    ctx,
    changes,
    conflicts,
    restored,
    staleWarning,
    key,
    dirty,
    conflictCount,
    init,
    rebase,
    addFromPool,
    moveLesson,
    moveVirtual,
    removeLesson,
    removeVirtual,
    makeupDeferred,
    applySaveResult,
    clear,
  };
}
```

- `DraftRestoreResult = { restored: boolean; restoredCount: number; dropped: DraftChange[]; stale: boolean; warning: string | null }`（导出类型）。
- `init(grid, nextCtx)`：
  1. `ctx.value = nextCtx`；读取 `localStorage.getItem(key)`；无 → 重置 `changes=[]、conflicts={}、restored=false、staleWarning=null`，返回空结果。
  2. `parseStoredDraft` 返回 `null` → `localStorage.removeItem(key)`，按无草稿处理。
  3. `stale = !isSameSnapshot(draft.baseSnapshot, computeGridSnapshot(grid))`；`{ changes: kept, dropped } = reconcileDraft(draft, grid, nextCtx)`。
  4. `changes.value = kept`；`conflicts.value = {}`（冲突标记仅当次保存响应有效，刷新后不恢复）；`restored.value = kept.length > 0`；`baseSnapshot = computeGridSnapshot(grid)`。
  5. `warning`：`stale` → `'排课数据在你上次编辑后已发生变化，已恢复未保存草稿，请核对后保存。'`；否则 `dropped.length > 0` → `` `草稿中 ${dropped.length} 项变更已失效并被忽略。` ``；否则 `null`。
  6. `kept.length > 0` → `persist()`（写入新 `baseSnapshot` 与 `updatedAt`）；否则 `localStorage.removeItem(key)`。
- `persist()`（内部）：`changes.length === 0` → `removeItem(key)`；否则 `localStorage.setItem(key, JSON.stringify({ schemaVersion: 1, ...ctx.value, changes: changes.value, baseSnapshot, updatedAt: new Date().toISOString() }))`。每次变更方法结束都调用。
- `rebase(grid)`：`baseSnapshot = computeGridSnapshot(grid)`；`changes`、`conflicts` 保持不变；`changes.length ? persist() : removeItem(key)`（保存后刷新网格时调用，不触发 `staleWarning`）。
- `applySaveResult(result)`：`savedIds = new Set(result.saved.map(s => s.clientId))`；`changes = changes.filter(c => !savedIds.has(c.clientId))`；`conflicts = 仅保留 result.conflicts 中 clientId 仍存在于 changes 的项`（`Object.fromEntries`）；`changes.length === 0` → `clear()`（清空 `conflicts` 并 `removeItem(key)`，D11：保存成功后清除草稿）；否则 `persist()`。
- 冲突清理：`moveLesson / moveVirtual / removeLesson / removeVirtual / makeupDeferred / addFromPool` 修改或删除某 `clientId` 时 `delete conflicts.value[clientId]`；新建变更使用新 `clientId`。
- `clear()`：`changes=[]、conflicts={}、restored=false、staleWarning=null`，`localStorage.removeItem(key)`。

#### 4.6.9 保存流程（D6，契约 §8.2）

1. 点击「保存排课」→ `handleSave()`：
   - 守卫：`saving` / `!grid` / `!grid.editable` → `ElMessage.warning('当前月份只读，不可保存')`；`!draft.dirty` → `ElMessage.info('没有需要保存的改动')`；
   - **若 `grid.deferred.length > 0`**（存在顺延待排记录）→ 打开 `DeferredConfirmDialog`（不提交，等确认）；否则直接 `submitSave()`。
2. `DeferredConfirmDialog.vue`（保存前顺延清单确认，spec schedule / D6；**无表单输入**）：
   - Props：`modelValue`、`cards: DeferredCardVO[]`、`placements: Record<number, DeferredPlacement>`、`loading: boolean`；emits `update:modelValue`、`confirm`。`el-dialog title="保存排课 · 顺延待补确认" width="520px" :close-on-click-modal="false"`。
   - 计算：`placedCount = Object.keys(placements).filter(id => cards.some(c => c.originLessonId === Number(id))).length`；`leftCount = cards.length - placedCount`。
   - 文案（契约 §8.2 固定口径）：`本次补 {placedCount} 节，还剩 {leftCount} 节未补`；副文案「未排入的继续挂在顺延待补，下次保存时仍会提示。」
   - 清单：每条卡片一行：
     - 已排入：`<el-tag type="warning" size="small" effect="light">顺延</el-tag>` + `{studentName}` + `.muted` `原 {sourceMonth} → {shortDate(placement.date)} {placement.slotName} {slotStart}-{slotEnd}`；
     - 未排入：`<el-tag type="info" size="small" effect="light">未排入</el-tag>` + `{studentName}` + `.muted` `原 {sourceMonth} · 继续挂账，可留到下月`。
   - Footer：`取消`（关闭，不保存）→ `确认并保存`（`:loading="loading"`，emit `confirm` → 父组件 `submitSave()`）。
3. `submitSave()`：
   ```ts
   saving.value = true;
   try {
     const payload: ScheduleSaveReq = {
       subjectId: subjectId.value!,
       month: month.value,
       changes: draft.changes.value.map(toApiChange),
     }; // clientId/type 及各自字段原样提交
     const res = await saveSchedule(payload); // #33 POST /api/schedule/save
     draft.applySaveResult(res); // 移除 saved，保留 conflicts，必要清草稿
     saveResult.value = res;
     deferredDialogVisible.value = false;
     if (res.conflicts.length > 0) {
       ElMessage.warning(
         `已保存 ${res.saved.length} 项，${res.conflicts.length} 项冲突未保存，请修正后重新保存`,
       );
     } else if (res.saved.length > 0) {
       ElMessage.success("保存成功，收费单已同步更新");
     }
     const skipped = res.bills.filter((b) => b.action === "SKIPPED_PAID");
     if (skipped.length)
       ElMessage.warning(
         `${skipped.map((b) => b.studentName).join("、")} 当月收费单已收，新加课次保持未计费，将并入下一张收费单「往月补计」`,
       );
     resultVisible.value = true;
     await refreshGridAfterSave(); // 重新 POST /api/schedule → grid.value = g; draft.rebase(g)
   } catch {
     /* 42203 等整单错误由请求层提示；草稿保持不变 */
   } finally {
     saving.value = false;
   }
   ```

   - `refreshGridAfterSave()`：不调用 `draft.init`（避免触发恢复/失效逻辑）；更新 `grid` 后 `draft.rebase(grid)`；`conflicts` 保留，冲突 chip 在新基线上继续高亮；`loading` 复用局部 flag（设计拟稿）。
   - 保存成功后：全部成功 → 草稿 key 已从 localStorage 移除（D11）；部分冲突 → 剩余冲突变更已持久化（刷新可恢复），冲突格子标红并悬浮原因（§4.6.10）。
4. `ScheduleResultDialog.vue`（保存结果）：
   - Props `{ modelValue: boolean; result: ScheduleSaveResultVO | null }`；`el-dialog title="保存排课结果" width="560px"`。区块：
     - 摘要：`成功保存 {saved.length} 项 · 冲突未保存 {conflicts.length} 项`；
     - **冲突清单**（`conflicts[]`）：逐条 `{type 中文（enums.labelOf('scheduleChangeType', type)）} · {reasonLabel}` + 位置/学生描述（`date/slotId`、`occupant`：`占用：{studentName} {slotName} {slotStart}-{slotEnd}`）；
     - **收费单**（`bills[]`）：逐行 `{studentName} · {month} · {actionLabel} · {formatYuan(totalAmount)}`；`action === 'SKIPPED_PAID'` 追加橙色提示「该收费单已收，新加课次保持未计费，将并入下一张收费单往月补计」；
     - **顺延汇总**（`deferredSummary.totalCount > 0`）：`本次补 {placedCount} 节，还剩 {leftCount} 节未补`；`items` 中 `CONFLICT` 的注明 `{studentName}：{reasonLabel}`；`NOT_PLACED` 的注明「继续挂账」；
     - Footer：「知道了」。

#### 4.6.10 冲突高亮与悬浮原因

- 来源：`draft.conflicts`（`clientId → ScheduleConflictVO`），由 `applySaveResult` 写入；`useScheduleBoard.buildBoard` 将冲突挂到对应 chip：`ADD`/`MOVE`/`DEFER_MAKEUP` 挂到其目标格 chip；`REMOVE` 冲突挂到原位 `server` chip（`clientId` 为 REMOVE 变更的 clientId）。
- 视觉：chip 加 `.conflict`（红框、浅红底），若与占用者同格则与占用者 chip 上下堆叠；对应 `DeferredPool` 卡片显示"已排入 + 冲突"标签。
- 悬浮原因 `conflictTooltip(c: ScheduleConflictVO): string`（`useScheduleBoard.ts` 导出）：
  - 基础：`c.reasonLabel`；
  - `c.occupant` 非空追加：`` `\n占用：${c.occupant.studentName} · ${c.occupant.slotName} ${c.occupant.slotStart}-${c.occupant.slotEnd}` ``（`el-tooltip raw-content`，`white-space: pre-line` 支持换行；或用两行 `div`）。
- 修正即消：对冲突项执行移动、取消、重新落位或 `addFromPool` 重建后，`draft` 清除该 `clientId` 的冲突记录，红色高亮消失；再次保存以服务端结果为准。

#### 4.6.11 加载 / 空态 / 错误态与接口

- 加载：首次与切换学科/月份时 `.grid-wrap` `v-loading="loading"`；保存中按钮 loading + 弹窗按钮 loading；无全屏遮罩。
- 空态：无启用学科 → 页面空态「暂无启用学科，无法排课」；无时段模板 → 空态「尚未配置时段模板，无法排课」+ 跳转按钮；学生池/顺延待补各自空文案；`!grid.editable` → 只读 banner + 全灰网格（仍可查看）。
- 错误：`POST /api/schedule` 失败（40001/40002/40401/42201）→ 请求层提示，`grid` 保持 `null` 并显示「加载失败，点击重试」占位（点击 `loadGrid`，设计拟稿）；`POST /api/schedule/save` 整单错误（`42203` 超出可编辑范围、`40401` 学科不存在、`42201` 学科已停用）→ 请求层提示，草稿与弹窗状态不变，`saving` 复位。
- 接口：`subject.listSubjects({ enabledOnly:true })`（#7，经 `subjectsStore.loadEnabled`）、`schedule.getScheduleGrid`（#32）、`schedule.saveSchedule`（#33）。

### 4.7 课次管理（`views/admin/LessonsView.vue` + `views/admin/lessons/LessonDetailDrawer.vue` + `components/lesson/CorrectLessonDialog.vue`、`LessonNoteDialog.vue`）

> 口径：契约 §7（列表/详情/纠错/课后记录）。管理后台**不提供**待上课次的完成/部分上课/请假入口（这些入口只在工作台，PRD §13.4、后端 §4.3）；后台只做查询、纠错（仅 `已完成/部分上课 ↔ 请假`）与课后记录补录/修改。

#### 4.7.1 列表页 `LessonsView.vue`

- **路由 / 布局**：`/admin/lessons`（name `admin-lessons`），AdminLayout。
- **筛选状态**：`query = reactive({ month: currentMonth() as string, studentId: null as number | null, subjectId: null as number | null, status: '' as string, includeDead: false })`（月份默认当月为设计拟稿，可清空为全部月份）。
- **筛选栏**（`.panel-head.br`）：
  | 控件 | 绑定 | 选项 / 行为 |
  |---|---|---|
  | 月份 | `el-date-picker type="month" value-format="YYYY-MM" placeholder="全部月份" clearable` | change → `refreshAll()` |
  | 学生 | `<StudentSelect v-model="query.studentId" />`（远程搜索，300ms 防抖） | change → `refreshAll()` |
  | 学科 | `el-select`（`subjectsStore.loadAll()`，clearable，placeholder 全部学科） | change → `refreshAll()`（用全量学科，历史停用学科也能筛） |
  | 状态 | `el-select`（`enums.options('lessonStatus', { includeDerived: true })`，clearable，placeholder 全部状态） | 含派生码 `PAUSED_PENDING`（暂停待排，仅筛选用）；change → `refreshAll()` |
  | 含留痕记录 | `el-checkbox v-model="query.includeDead"` label「含留痕记录（调课/请假/顺延已补/已作废）」 | change → `refreshAll()`；契约：指定 `status` 时以 `status` 为准 |
  | 重置 | `el-button` | 恢复默认值 → `refreshAll()` |
- **数据**：
  - 主列表：`usePagination<LessonListItemVO>((p) => listLessons(cleanParams({ month: query.month || undefined, studentId: query.studentId ?? undefined, subjectId: query.subjectId ?? undefined, status: query.status || undefined, includeDead: query.includeDead || undefined, page: p.page, size: p.size })))`（#24）。
  - **顺延待排虚拟行**（`lessonDate=null`，契约 `month` 过滤不命中）：`deferredRows = ref<LessonListItemVO[]>([])`、`deferredTotal = ref(0)`；`loadDeferredRows()` 仅在 `query.status === ''` 时执行：`listLessons({ status: 'DEFERRED_PENDING', page: 1, size: 100 })`（契约 size 上限 100）→ 写入 `deferredRows/deferredTotal`；`query.status !== ''` 时清空（避免与状态筛选结果重复）。`refreshAll()` = `Promise.all([deferredRows 加载, 主列表 search()])`。
  - `rows = computed<LessonRow[]>`：`query.status === '' && page === 1` 时把 `deferredRows` 标记 `__virtual: true` 置顶，后接 `page.list`；其余情况 `page.list`。`type LessonRow = LessonListItemVO & { __virtual?: boolean }`。行 `row-key="id"`。
  - 分页 footer 附加提示（`deferredTotal > 0` 时，设计拟稿）：`共 {total} 条 · 另有顺延待排 {deferredTotal} 条（置顶展示，不计入分页）`。
- **表格列**：
  | 列 | 渲染 |
  |---|---|
  | 日期（120） | `row.lessonDate ?? '—'`；`row.isMakeup` → `<el-tag size="small" type="warning" effect="plain">顺延</el-tag>`；`row.__virtual` → `.cell-sub` `无日期 · 原 {row.originLessonDate ?? '—'}` |
  | 时段（140） | `row.slotName` + `.cell-sub` `{slotStart}-{slotEnd}` |
  | 学生（90） | `row.studentName`（`.cell-strong`） |
  | 学科（70） | `row.subjectName` |
  | 状态（100） | `<StatusTag kind="lesson" :code="row.status" :label="row.statusLabel" :paused="row.pausedPending" />`（留痕状态标签：调课 / 请假 / 顺延已补 / 已作废 / 暂停待排由 `statusLabel` 展示） |
  | 时长（160） | `PARTIAL` → `实上 {formatMinutes(actualMinutes)} · 少上 {formatMinutes(shortMinutes)}` +（`deductionAmount > 0` ? ` · 折价 {formatYuan(deductionAmount)}（{deductionStateLabel}）` : ''），橙色 `.warn-text`；其余 → `计划 {formatMinutes(plannedMinutes)}` |
  | 计费归属（150） | `row.billId != null ? \`${row.billMonth} 收费单${row.isMakeup ? ' · 顺延继承' : ''}\` : '未计费'`|
| 课后记录（110） |`row.hasNote ? '已有记录' : '—'`|
| 操作（190，fixed right） |`详情`（全部行，含虚拟行与留痕行）；`修正` 下拉（`correctionOptions(row)` 非空时）；`补录`（`!row.\_\_virtual && (status === 'COMPLETED' \|\| status === 'PARTIAL')`） |
- **可修正项** `correctionOptions(row)`（契约 §7.4 合法流转，与原型一致）：
  | 当前 `status` | 下拉项（`act` → label） |
  |---|---|
  | `COMPLETED` / `PARTIAL` | `leave` → `改判为「请假」` |
  | `LEAVE` | `completed` → `改判为「已完成」`；`partial` → `改判为「部分上课」` |
  | 其他（`PENDING` / `DEFERRED_*` / `RESCHEDULED` / `CANCELLED`） | 无下拉 |
- **操作与状态流转**：
  1. `详情` → `drawer = { visible: true, lessonId: row.id }` → `LessonDetailDrawer` 打开并 `getLesson(id)`（#25）。
  2. `修正 → leave` / `completed` → 打开本页内 `<OpConfirmDialog>`（`correctState = { visible, lesson: row, targetStatus: 'LEAVE' | 'COMPLETED', loading }`）：
     - `leave`：title「改判为「请假」」，`danger`，okText「确认改判」，hint：`{studentName} · {lessonDate} {slotName} {slotStart}-{slotEnd}：原课次置「请假」留痕，并挂一条顺延待补（继承原收费单，不重复收费）；部分上课未入账的折价将同时清除。`（`PARTIAL → LEAVE` 时若额外带折价提示；`42208` 由请求层提示）。
     - `completed`：title「改判为「已完成」」，okText「确认改判」，hint：`{studentName} · {lessonDate} {slotName} {slotStart}-{slotEnd}：由「请假」改回已完成，该课次对应的顺延待排（若尚未补课）一并撤销。`
     - `@confirm(payload)` → `correctLesson(lesson.id, { targetStatus, remark: payload.remark, attachmentIds: payload.attachmentIds })`（#29；`COMPLETED` 不传 `actualMinutes`）→ 成功：`ElMessage.success(targetStatus === 'LEAVE' ? \`${studentName} 已改判为请假，已生成顺延待排\` : \`${studentName} 已改回已完成，对应顺延待排已撤销\`)`→ 关闭 →`refreshAll()`；若详情抽屉打开且同一课次 → `drawerRef.reload()`。错误 `42207/42208/42209/42210` 由请求层提示，弹窗保持。
  3. `修正 → partial` → 打开 `<CorrectLessonDialog :lesson="row" />`（§4.7.2）；`@success` → `refreshAll()` + 刷新抽屉。
  4. `补录` → 打开 `<LessonNoteDialog :lesson-id="row.id" />`（§4.7.3）；`@saved` → `refreshAll()` + 刷新抽屉。
- **加载 / 空态**：表格 `v-loading`，`empty-text="暂无课次"`（`__virtual` 行存在时表格不为空）；错误由请求层提示；`40002`/`40001` 仅可能来自非法参数，界面已由控件约束。
- **接口**：`lesson.listLessons`（#24）、`lesson.getLesson`（#25，抽屉/补录/纠错弹窗）、`lesson.correctLesson`（#29）、`lesson.createLessonNote` / `updateLessonNote`（#30/#31）。

#### 4.7.2 `CorrectLessonDialog.vue`（改判为「部分上课」）

- Props `{ modelValue: boolean; lesson: LessonListItemVO | null }`；emits `update:modelValue`、`success(action: LessonActionVO)`。`el-dialog title="改判为「部分上课」" width="520px" :close-on-click-modal="false"`。
- 打开时：`getLesson(lesson.id)`（#25）获取 `plannedMinutes`、`note`（回填课后记录）、时段快照，`loading` 期间禁用提交。
- 顶部 `.task-tip`：`{studentName} · {lessonDate} {slotName} {slotStart}-{slotEnd} · 计划 {formatMinutes(plannedMinutes)}`。
- 字段：
  - `actualHours`（实上时长（小时），`el-input-number` `:min="0.01" :step="0.5" :precision="2" controls-position="right"`，默认 `Math.max(0.5, minutesToHours(plannedMinutes) - 0.5)`，设计拟稿）；校验 `actualMinutes = hoursToMinutes(actualHours)` 满足 `1 ≤ actualMinutes < plannedMinutes`，否则提示「实上时长需大于 0 且小于计划时长 {x} 小时」；
  - 预览 `.hint-box`：`少上 {formatMinutes(plannedMinutes - actualMinutes)}（{minutesToHours(...)} 小时）；折价按收费单单价快照计算并置为待入账，在次月收费单扣减或转未挂账退款；对应顺延待排将一并撤销。`（设计拟稿文案）；
  - **课后记录（选填）**：`content`（textarea rows 3，maxlength 500，show-word-limit）、`homework`（input maxlength 200）、`feedback`（textarea rows 2，maxlength 300，show-word-limit），初值取 `detail.note`；提交时仅保留非空 trim 字段组成 `note`（三项全空则**不传** `note`；契约 §7.4：已有记录时非空字段覆盖，无记录时非全空则创建）；
  - **备注（选填）**：textarea rows 2，maxlength 500；
  - **图片（选填）**：`<ImageUpload v-model="attachments" :limit="3" />`。
- 提交：`correctLesson(lesson.id, { targetStatus: 'PARTIAL', actualMinutes, note?, remark: remark.trim(), attachmentIds })` → 成功：`ElMessage.success(\`${studentName} 已改判为部分上课，顺延待排已撤销\`)`→ emit`success(res)` → 关闭。错误：`40001`→`applyServerErrors`（`actualMinutes/content/homework/feedback/remark`）；`42207/42209/42210` 请求层提示。

#### 4.7.3 `LessonNoteDialog.vue`（课后记录补录 / 修改）

- Props `{ modelValue: boolean; lessonId: number }`；emits `update:modelValue`、`saved(note: LessonNoteVO)`。`el-dialog :title="mode === 'edit' ? '修改课后记录' : '补录课后记录'" width="520px" :close-on-click-modal="false"`。
- 打开时：`getLesson(lessonId)` → `mode = detail.note ? 'edit' : 'create'`；`edit` 时回填 `content/homework/feedback`。顶部提示：`{studentName} · {lessonDate} {slotName} {slotStart}-{slotEnd}`。
- 字段：`content`（textarea rows 3，maxlength 500，show-word-limit，placeholder「这节课讲了什么」）、`homework`（input，maxlength 200，placeholder「布置的作业」）、`feedback`（textarea rows 2，maxlength 300，show-word-limit，placeholder「学生课堂表现」）。校验：三项 trim 后至少一项非空，否则 `ElMessage.warning('请至少填写一项课后记录')`（契约 §7.5.1 `40001`）。
- 提交：`mode === 'create'` → `createLessonNote(lessonId, { content, homework, feedback })`（#30，POST）；`mode === 'edit'` → `updateLessonNote(lessonId, { content, homework, feedback })`（#31，PUT，全量覆盖，空串照传）。成功：`ElMessage.success('课后记录已保存')` → emit `saved` → 关闭。错误：`40903`（已有记录）→ 请求层提示后自动切换到 `edit` 模式并重新加载（设计拟稿）；`42201`（状态非已完成/部分上课）请求层提示。

#### 4.7.4 `LessonDetailDrawer.vue`（课次详情抽屉）

- Props `{ modelValue: boolean; lessonId: number | null }`；emits `update:modelValue`、`edit-note(detail: LessonDetailVO)`；`el-drawer size="560px" :with-header="false"`；`defineExpose({ reload })`。
- 打开时 `reload()` → `getLesson(id)`（#25）→ `detail = LessonDetailVO`。头部 `.drawer-title`：`{studentName} · {subjectName}` + `<StatusTag kind="lesson" />` + 右侧 `补录/修改课后记录` link（仅 `COMPLETED`/`PARTIAL` 且非虚拟行展示，emit `edit-note(detail)`）+ `关闭`。
- `el-descriptions :column="2" size="small" border`：
  | 项 | 值 |
  |---|---|
  | 日期 | `lessonDate ?? '—（无日期）'`；`isMakeup` 时追加「顺延课次」 |
  | 时段（快照） | `{slotName} {slotStart}-{slotEnd}`（快照，不随模板修改变化） |
  | 状态 | `statusLabel`（暂停待排时显示「暂停待排」） |
  | 来源 | `originTypeLabel`；`originLessonDate` 非空 → `原记录日期 {originLessonDate}` |
  | 计划时长 | `formatMinutes(plannedMinutes)` |
  | 实上 / 少上 | `actualMinutes != null ? formatMinutes(actualMinutes) : '—'` / `formatMinutes(shortMinutes)` |
  | 少上折价（span 2） | `deductionAmount > 0 ? \`${formatYuan(deductionAmount)}（${deductionStateLabel ?? '—'}）\` : '—'`|
| 计费归属（span 2） |`billId != null ? \`${billMonth} 收费单${isMakeup ? '（顺延继承，不重复计费）' : ''}\` : '未计费'`|
| 留痕说明（span 2） |`remark || '—'`|
| 课后记录（span 2） |`note`非空：分行`内容：{content}`/`作业：{homework}`/`反馈：{feedback}`（空字段不显示；`updatedAt`小字）；无 →`暂无课后记录` |
- 下方「操作记录」`.drawer-sec`：`<OperationTimeline :logs="detail.operationLogs" />`（对象维度倒序，内嵌于详情，契约 §1.6）。
- 加载 / 空态：抽屉体 `v-loading="loading"`；`40401` 提示后关闭抽屉（设计拟稿）。
- 接口：`lesson.getLesson`（#25）。

### 4.8 账务页面（`views/admin/BillsView.vue`、`views/admin/RefundsView.vue` + `views/admin/billing/BillDetailDialog.vue`、`RefundDetailDialog.vue`）

> **未挂账退款的位置**：管理后台「退费单」页上半部分为「未挂账退款」面板（与原型 `refunds` 页一致），支持状态/学生筛选、分页与「已转账」；工作台待办区同步展示 `PENDING` 记录并提供同一「已转账」操作（§4.9）。两处共用 `POST /api/refund-pendings/{id}/transfer`（#42）。

#### 4.8.1 收费单 `BillsView.vue`

- **路由 / 布局**：`/admin/bills`（name `admin-bills`），AdminLayout。
- **说明**：原型顶部「应收 / 已收 / 未收」三张汇总卡需要全量聚合，契约 §9.1 未提供汇总接口，**本设计不渲染汇总卡**（避免按当前页数据计算造成口径错误；见 §8-Q5），只保留筛选、列表、展开明细与操作。
- **状态**：`query = reactive({ month: currentMonth() as string, studentId: null as number | null, status: '' as string })`（默认当月，设计拟稿）；`expandedKeys = ref<number[]>([])`（或不使用，展开行由 `el-table-column type="expand"` 原生控制）；`paidState = { visible, bill, loading }`、`revokeState = { visible, bill, loading }`、`detailState = { visible, billId }`。
- **筛选栏**：`月份`（`el-date-picker type="month" value-format="YYYY-MM"` clearable，change → `search()`）；`学生`（`<StudentSelect v-model="query.studentId" />`，change → `search()`）；`状态`（`el-radio-group` + `el-radio-button`：`全部('')` + `enums.options('billStatus')`，change → `search()`）；`重置`。右侧 `.muted` 提示「每生每月一张，内部分学科明细；金额 = 学科节数 × 单价快照 − 上月少上折价」。
- **列表**：`usePagination<BillListItemVO>((p) => listBills(cleanParams({ month: query.month || undefined, studentId: query.studentId ?? undefined, status: query.status || undefined, page: p.page, size: p.size })))`（#34）；`el-table row-key="id"` 列：
  | 列 | 渲染 |
  |---|---|
  | 展开（`type="expand"`） | `.expand` 区块（见下） |
  | 月份（100） | `month` |
  | 学生（92） | `studentName`（`.cell-strong`） |
  | 学科明细（min-width 230） | `billSummaryText(row)`（下） |
  | 金额（110，右对齐） | `formatYuan(row.totalAmount)`（`.cell-strong.num`） |
  | 状态（90） | `<StatusTag kind="bill" :code="row.status" :label="row.statusLabel" />` |
  | 收款日期（110） | `paidDate ?? '—'`（`.num.muted`） |
  | 操作（130） | `标记已收`（`UNPAID`）/ `撤销收款`（`PAID`）/ `—`（`CANCELLED`）；`详情`（全部行，打开 `BillDetailDialog`） |
- **展开明细行**（数据已含于列表项 `items / deductions / totalAmount / deductionTotal`）：
  1. `items[]` 正常计费 / 往月补计明细行：`{subjectName} · {itemTypeLabel}{itemType === 'PRIOR_MONTH' ? \`（来源 {sourceMonth}）\` : ''} · {lessonCount} 节 × {formatYuan(unitPrice)}（单价快照）`，右侧 `formatYuan(subtotal)`；`PRIOR_MONTH` 行文字用橙色突出「往月补计」；
  2. `deductions[]` **负向行**（`deductionTotal > 0`）：`少上折价扣减 · {subjectName} · 来源 {sourceLessonDate ?? sourceMonth} · 少上 {formatMinutes(shortMinutes)} / 计划 {formatMinutes(plannedMinutes)}`，右侧 `−{formatYuan(deductionAmount)}`（橙色）；
  3. 合计行 `.exp-row.total`：`合计` + `formatYuan(totalAmount)`；
  4. 无明细（不应出现）显示 `.empty-line`「暂无明细」。
  - `billSummaryText(b: BillListItemVO): string`（`utils/billingText.ts`，两处复用：本页与 §4.3.6）：`b.items.map(i => \`${i.subjectName} ${i.lessonCount} 节 × ${formatYuan(i.unitPrice)}${i.itemType === 'PRIOR_MONTH' ? \`（往月补计 ${i.sourceMonth}）\` : ''}\`).join('，')` +（`b.deductionTotal > 0` ? `，少上扣减 −${formatYuan(b.deductionTotal)}` : ''）。
- **标记已收弹窗**（`<OpConfirmDialog>`）：
  - title「标记已收」，okText「确认已收」，hint：`{studentName} · {monthLabel(bill.month)} 收费单 · {formatYuan(bill.totalAmount)}；确认后记录收款日期，收费单置为已收。`；
  - 扩展字段（默认插槽）：`paidDate`（`el-date-picker type="date" value-format="YYYY-MM-DD" placeholder="收款日期"`，必填，默认 `todayStr()`，`disabled-date` 禁止晚于今天：`(d: Date) => formatDate(d) > todayStr()`）；下方 `.muted`「收款日期不得晚于今天」；
  - 备注 + 图片由弹窗内置；
  - `@confirm`：`paidDate` 为空 → `ElMessage.warning('请选择收款日期')`；否则 `markBillPaid(bill.id, { paidDate, remark, attachmentIds })`（#36）→ 成功 `ElMessage.success(\`已标记已收：${studentName} ${formatYuan(bill.totalAmount)}\`)`→ 关闭 →`reload()`；`40001`回填`paidDate/remark`；`42205`请求层提示后`reload()`。
- **撤销收款弹窗**（`<OpConfirmDialog danger>`）：
  - title「撤销收款」，okText「确认撤销」，hint：`{studentName} · {monthLabel(bill.month)} 收费单，原收款日期 {bill.paidDate}；撤销后改回未收并清空收款日期，操作留痕。`；
  - `@confirm` → `revokeBillPaid(bill.id, { remark, attachmentIds })`（#37）→ 成功 `ElMessage.success('已撤销收款，改回未收')` → 关闭 → `reload()`；`42205` 提示后 `reload()`。
- **`BillDetailDialog.vue`**（props `{ modelValue, billId: number | null }`）：打开时 `getBill(billId)`（#35）；`el-dialog title="收费单详情" width="600px"`：`el-descriptions`（月份、学生、状态 `StatusTag`、收款日期、金额、备注）+ 明细/少上扣减/合计（`BillDetailBlock.vue`：props `{ bill: BillListItemVO }`，与列表展开行同一渲染片段）+ `<OperationTimeline :logs="detail.operationLogs" />`。
- **加载 / 空态**：表格 `v-loading`，`empty-text="暂无收费单"`；弹窗按钮 `loading`。
- **接口**：`billing.listBills`（#34）、`billing.getBill`（#35）、`billing.markBillPaid`（#36）、`billing.revokeBillPaid`（#37）。

#### 4.8.2 退费单页 + 未挂账退款 `RefundsView.vue`

页面自上而下两个 `.panel`：

**面板 A：未挂账退款**

- 状态：`pendingQuery = reactive({ status: '', studentId: null as number | null })`；`usePagination<RefundPendingVO>(p => listRefundPendings(cleanParams({ status: pendingQuery.status || undefined, studentId: pendingQuery.studentId ?? undefined, page: p.page, size: p.size })))`（#41）；`transferState = { visible, row, loading }`。
- 头部：title「未挂账退款」，sub「少上课次因次月停课 / 退课无收费单可挂的折价；线下转账给家长后点「已转账」」。筛选：状态 `el-radio-group`（`全部('')` + `enums.options('refundPendingStatus')`：待处理 `PENDING` / 已处理 `PROCESSED`）；学生 `<StudentSelect />`；`重置`。
- 表格列：`学生`（`studentName`）、`学科`（`subjectName`）、`来源`（`{sourceLessonDate ?? '—'} · 少上 {formatMinutes(shortMinutes)} / 计划 {formatMinutes(plannedMinutes)}`，`.cell-sub` `来源月份 {sourceMonth}`）、`金额`（`formatYuan(amount)`，右对齐）、`状态`（`<StatusTag kind="refundPending" />`）、`处理时间`（`processedAt ?? '—'`）、`备注`（`remark || '—'`，超出省略）、`操作`（`已转账`（`PENDING`）/ `—`）。
- 「已转账」→ `<OpConfirmDialog>`：title「确认已转账」，okText「确认已转账」，hint：`{studentName} · {subjectName} · 来源 {monthLabel(sourceMonth)} 部分上课少上折价 {formatYuan(amount)}；请确认已线下转账给家长，标记后本笔从待办清除。`；`@confirm` → `transferRefundPending(row.id, { remark, attachmentIds })`（#42）→ 成功 `ElMessage.success(\`已标记转账：${studentName} ${formatYuan(amount)}\`)`→ 关闭 →`reload()`；`42205`提示后`reload()`。
- 分页（size 20）；空态 `暂无未挂账退款`。

**面板 B：退费单**

- 状态：`refundQuery = reactive({ status: '', studentId: null as number | null })`；`usePagination<RefundListItemVO>(p => listRefunds(cleanParams({ status: refundQuery.status || undefined, studentId: refundQuery.studentId ?? undefined, page: p.page, size: p.size })))`（#38）；`refundedState = { visible, row, loading }`；`detailState = { visible, refundId }`。
- 头部：title「退费单」，sub「退课整退结算生成：各科未上节数 × 原收费单单价快照；线下转账后标记已退」。筛选：状态 `el-radio-group`（`全部('')` + `enums.options('refundStatus')`：待退 `PENDING_REFUND` / 已退 `REFUNDED`）；学生 `<StudentSelect />`；`重置`。
- 表格列：`学生`（`studentName`）、`原收费单`（`monthLabel(billMonth)`）、`退费明细`（`items.map(i => \`${i.subjectName} ${i.lessonCount} 节 × ${formatYuan(i.unitPrice)}\`).join('，')`）、`金额`（`formatYuan(totalAmount)`，红色 `#d03050`，右对齐）、`状态`（`<StatusTag kind="refund" />`）、`退费日期`（`refundDate ?? '—'`）、`备注`（`remark || '—'`，省略）、`操作`（`标记已退`（`PENDING_REFUND`）/ `—`；`详情`→`RefundDetailDialog`）。
- 「标记已退」→ `<OpConfirmDialog>`：title「标记已退」，okText「确认已退」，hint：`{studentName} · 退费单 {formatYuan(totalAmount)}（原 {monthLabel(billMonth)} 收费单）；请确认已线下转账给家长，标记后不可撤销。`；扩展字段：`refundDate`（`el-date-picker type="date" value-format="YYYY-MM-DD"`，必填，默认 `todayStr()`，`disabled-date` 不得晚于今天）；`@confirm`：`refundDate` 必填校验 → `markRefundRefunded(row.id, { refundDate, remark, attachmentIds })`（#40）→ 成功 `ElMessage.success(\`已标记已退：${studentName} ${formatYuan(totalAmount)}\`)`→ 关闭 →`reload()`；`40001`回填`refundDate/remark`；`42205`提示后`reload()`。
- **`RefundDetailDialog.vue`**（props `{ modelValue, refundId: number | null }`）：打开时 `getRefund(refundId)`（#39）；`el-dialog title="退费单详情" width="560px"`：descriptions（学生、原收费单、状态、退费日期、金额、备注）+ 退费明细行（学科、退课节数、单价快照、小计）+ `<OperationTimeline :logs="detail.operationLogs" />`。
- 分页（size 20）；空态 `暂无退费单`。
- **接口**：`billing.listRefundPendings`（#41）、`billing.transferRefundPending`（#42）、`billing.listRefunds`（#38）、`billing.getRefund`（#39）、`billing.markRefundRefunded`（#40）。

### 4.9 工作台（`views/workbench/WorkbenchView.vue` + `views/workbench/components/*` + 共享课次弹窗）

- **路由 / 布局**：`/workbench`（name `workbench-home`），`WorkbenchLayout`；标题「今日工作台」，副标题「今天要上的课与本月待办」。所有写请求经 `X-Source-Client: web-workbench`（由当前路由区自动判定，§3.1），操作记录来源端为工作台（契约 §14、spec teacher-account）。

#### 4.9.1 页面状态与数据加载（`WorkbenchView.vue`）

- 视图状态：`type ViewKey = 'today' | 'month' | 'missed'`；`activeView = ref<ViewKey>('today')`（默认「今日」）；`loadedViews = ref<Set<ViewKey>>(new Set())` 记录已加载视图；`todayPanelRef` 用于今日课表滚动定位。
- 数据状态：`overview = ref<WorkbenchOverviewVO | null>(null)` + `overviewLoading` / `overviewError`；`monthData = ref<WorkbenchMonthLessonsVO | null>(null)` + `monthLoading` / `monthError`；`missedData = ref<WorkbenchMissedLessonsVO | null>(null)` + `missedLoading` / `missedError`；`monthSubjectId = ref(0)`（`0` = 全部学科）。
- 派生量：`todayLessons = overview.todayLessons ?? []`；`todayDone` / `todayProgress`（`COMPLETED` 或 `PARTIAL` 计完成，进度百分比四舍五入）；`todayOperableCount`（今日 `operable` 课次数，作为「今日」标签角标）；`monthTotalBadge = monthData?.total ?? '—'`；`missedTotalBadge = missedData?.total ?? stats?.missedCount ?? 0`；`todoCountNumber` / `missedCount`；`greeting`、`heroDate`、`heroSub`（今日问候与进度摘要）。
- 弹窗状态：`completeState`、`partialState`、`leaveState`（均 `{ visible, target: LessonActionTarget | null }`）；`transferState`（`{ visible, todo: RefundPendingVO | null, loading }`）。
- 加载函数：
  - `loadOverview()` → `getWorkbenchOverview()`（#45，不传 `date/month`，由服务端按东八区今天默认）→ `overview`；
  - `loadMonthLessons()` → `getWorkbenchMonthLessons(cleanParams({ month: overview.value?.month, subjectId: monthSubjectId.value || undefined, includeDead: false }))`（#46）→ `monthData`；
  - `loadMissedLessons()` → `getWorkbenchMissedLessons()`（#47，默认服务端当前月上一自然月）→ `missedData`；
  - `refreshAll()` = `Promise.allSettled([loadOverview(), loadMonthLessons(), loadMissedLessons()])`。
- `onMounted`：`await subjectsStore.loadEnabled()`（学科切换选项来自学科字典，不写死）；`await loadOverview()` → `await Promise.all([loadMonthLessons(), loadMissedLessons()])`。
- 任何课次操作成功或待办处理后 → `refreshAll()`（先 `await loadOverview()`，再并行刷新月度与漏点，避免读取旧月份）。
- 当前实现口径（工作台一屏布局重构）：`.wb-page` 外壳固定一屏不滚，今日课表 / 待办 / 月度列表各自内滚；月度与漏点由后端分页（`page` 默认 1、`size` 默认 20），`month-lessons` 附整月 `weeklyCounts`（5 周桶）驱动节奏柱图；漏点入口仅保留指标区按钮与下部 Tab；助手 `daily` 引导通过 `findLessonPage` 自动翻页后高亮定位。

#### 4.9.2 区块结构（`WorkbenchView.vue` 模板）

- 根 `.wb-page` 内 `<el-tabs v-model="activeView" class="wb-view-tabs" lazy>` 三视图（Element Plus 标签页语义，同一时刻仅渲染当前视图内容）：
  1. `today`「今日」：标签 `#label` 角标 `todayOperableCount`；内容含指标区、今日课表时间轴与待办侧栏：
     - 指标区 `.wb-metrics > .wb-metric-card`（`el-card shadow="never"`，仅归「今日」，不跨视图固定显示）：`.wb-metric-head` 显示 `{greeting}，{auth.displayName || '老师'}`、副文案 `{heroDate} · {heroSub}` 与快捷按钮「处理今日课程」（`type="primary"`，`scrollToToday` 切回今日并滚到 `todayPanelRef`）、「排课」（`router.push('/admin/schedule')`）；`overviewError` 时展示 `.wb-view-error`「工作台数据加载失败，今日进度与待办暂不可用」+「重试」；否则 `.wb-metric-row`（`v-loading="overviewLoading"`）用 `el-statistic`「今日已点 / 总数」`todayDone / ${todayLessons.length}`、`el-statistic`「待办」`todoCountNumber` 笔与 `el-progress`（`todayProgress`，`:show-text="false"`）+ 百分比文本呈现今日进度；不使用渐变 Hero、网格底纹、eyebrow 或手写 SVG 进度环。
     - 主网格 `.wb-grid.wb-main-grid`：`ref="todayPanelRef"`；左 `<TodayLessonsPanel :lessons="todayLessons" :date="overview?.date" :loading="overviewLoading" :guided-lesson-id="guidedLessonId" @complete/@partial/@leave>`；右 `.wb-side-stack` 内 `<TodoPanel :todos="overview?.todos ?? []" :missed-count="missedCount" :missed-month="missedData?.month" :loading="overviewLoading" @open-missed="goMissed" @transfer="openTransfer" />`。
  2. `month`「本月排课」：标签角标 `monthTotalBadge`；`monthError` 时 `.wb-view-error`「本月排课加载失败，请稍后重试」+「重试」，否则 `<MonthLessonsPanel :data="monthData" :subjects="subjectsStore.enabled" :subject-id="monthSubjectId" :loading="monthLoading" :guided-lesson-id="guidedLessonId" @update:subject-id="onSubjectChange" @complete/@partial/@leave>`。
  3. `missed`「上月漏点」：标签角标 `missedTotalBadge`；`missedError` 时 `.wb-view-error`「上月漏点加载失败，请稍后重试」+「重试」，否则 `<MissedLessonsPanel :data="missedData" :loading="missedLoading" :guided-lesson-id="guidedLessonId" @complete/@partial/@leave>`。
- 页面不含 `.focus-card` 双磁贴、`.rhythm` 柱状图、`activeTab` / `tabsPanelRef` 与月度下部页签；「上月漏点」入口由视图菜单承担，`goMissed()` 仅 `activeView.value = 'missed'`（不做 `scrollIntoView`）。
- 共享弹窗（挂在页面根部，不随视图切换卸载）：
  - `<CompleteLessonDialog v-model="completeState.visible" :lesson="completeState.target" @success="onActionChanged" @invalidated="onActionChanged" />`；
  - `<PartialLessonDialog v-model="partialState.visible" :lesson="partialState.target" @success="onActionChanged" @invalidated="onActionChanged" />`；
  - `<LeaveLessonDialog v-model="leaveState.visible" :lesson="leaveState.target" @success="onActionChanged" @invalidated="onActionChanged" />`；
  - `<OpConfirmDialog v-model="transferState.visible" title="未挂账退款 · 已转账" ok-text="确认已转账" :hint="transferHint" :loading="transferState.loading" @confirm="onTransferConfirm" />`；`transferHint` 为 `{studentName} · {subjectName} · {monthLabel(sourceMonth)} 折价 {formatYuan(amount)}`；`@confirm` → `transferRefundPending(todo.id, { remark, attachmentIds })`（#42）→ 成功 `ElMessage.success(\`已标记转账：${studentName} ${formatYuan(amount)}\`)`→ 关闭 →`refreshAll()`；`42205`关闭并`refreshAll()`。
- 事件处理器：`openComplete / openPartial / openLeave` 均先经 `toActionTarget(l: WorkbenchLessonVO): LessonActionTarget` 转换再置对应弹窗状态；`openTransfer(todo)` 置 `transferState`；`onSubjectChange(id)` 更新 `monthSubjectId` 并 `loadMonthLessons()`；`onActionChanged()` 调用 `refreshAll()`。

#### 4.9.3 `TodayLessonsPanel.vue`（今日课表时间轴）

- Props `{ lessons: WorkbenchLessonVO[]; date?: string; loading: boolean; guidedLessonId?: number | null }`；emits `complete(lesson)`、`partial(lesson)`、`leave(lesson)`。
- 头部 `.panel-head.br.timeline-head`：title「今日课表」，sub `{shortDate(date)} {weekdayLabel(date)} · 逐节点完成`（无 `date` 时「今天 · 逐节点完成」）；右上角 `.timeline-progress` 显示 `{doneCount}/{lessons.length} 已完成` 与 `donePct` 迷你进度条（`.mini-track`），`doneCount` 统计 `COMPLETED` / `PARTIAL`。
- 时间轴列表 `.timeline-body`：每节 `.tl-item`（`dotClass` 按 `COMPLETED`→`done`、`PARTIAL`→`partial`、`LEAVE`/`pausedPending`→`muted`、其余→`pending` 着色；`guidedLessonId === l.lessonId` 时加 `.agent-guided-lesson` 高亮，附 `data-lesson-id`），含 `.tl-rail`（`.tl-dot` + `.tl-line`）、`.tl-time`（`slotStart` 上 + `slotEnd` 小字）、`.tl-main`（`.tl-title` 学生 / 学科 + `isMakeup` 时「顺延」`el-tag`、`.tl-meta` 计划时长且仅 `pausedPending` 时追加 `· 暂停待排`）、`<StatusTag kind="lesson" :code="l.status" :label="l.statusLabel" :paused="l.pausedPending" />`、`.tl-ops`：
  - `l.operable` → `完成` | `部分上课` | `请假`（link 按钮 + `.op-divider`），分别 emit 对应事件；
  - 否则 `.muted` 只读文案 `readOnlyText(l)`：`pausedPending` →「暂停待排」，其余 `PENDING` →「未到操作范围」，其他状态 →「已处理」。
- 空态「今天没有课，可以安排备课或排课」；`v-loading="loading"`；无 `el-collapse` 折叠。
- 数据来源：`overview.todayLessons`（契约 §14.1：今日全部学科有日期活课次，含暂停待排，按 `slotStart ASC, id ASC`）；仅依据服务端 `operable` 控制按钮，**不自行计算日期范围**（未来日期/上月/暂停待排由服务端判定为 `false` → 只读）。

#### 4.9.4 `TodoPanel.vue`（待办清单）

- Props `{ todos: RefundPendingVO[]; missedCount: number; missedMonth?: string; loading: boolean }`；emits `open-missed()`、`transfer(todo)`。
- 头部 `.panel-head.br`：title「待办清单」，sub「漏点补点与未挂账退款」，右侧 `.todo-total` 总数 `{todos.length + missedCount}`。
- 区块 1「上月漏点」入口 `.missed-banner`（整块按钮，点击 emit `open-missed` → `goMissed` 切到 `missed` 视图）：左侧 `{monthLabel(missedMonth ?? prevMonth(currentMonth()))} · 上月漏点` + `{missedCount} 节待补点`，右侧 `去补点`（`missedCount === 0` 时「查看」）+ `ArrowRight` 图标。
- 区块 2「未挂账退款」：`.todo-sec-title`「未挂账退款」+ `{todos.length} 笔`；`VISIBLE_LIMIT = 3`、`expanded = ref(false)`、`visibleTodos = expanded ? todos : todos.slice(0, 3)`、`hiddenCount = Math.max(0, todos.length - 3)`；默认展示前 3 条，`.todo-row`：
  - `.todo-row-top`：左 `{studentName} · {subjectName}`，右 `.todo-amount` `{formatYuan(amount)}`；
  - `.todo-meta`：`{monthLabel(sourceMonth)} · {sourceLessonDate ?? '—'} · 少上 {formatMinutes(shortMinutes)}`；
  - `已转账`（link `type="primary"`，emit `transfer(todo)`）。
  - `hiddenCount > 0` 时 `.todo-more` 提供「还有 {hiddenCount} 项」/「收起」按钮切换 `expanded`；空态「暂无待处理的未挂账退款」。
- 待处理条目跨月一直显示（契约 §11.1 `status=PENDING` 不过滤月份），处理后由 `refreshAll()` 从 `overview.todos` 消失并刷新角标（spec workbench）；`v-loading="loading"`。

#### 4.9.5 `MonthLessonsPanel.vue`（本月排课，查看 + 本月已过日期补点）

- Props `{ data: WorkbenchMonthLessonsVO | null; subjects: SubjectVO[]; subjectId: number; loading: boolean }`；emits `update:subjectId(id: number)`、`complete`、`partial`、`leave`。
- 头部：title「本月排课」+ sub `{monthLabel(data?.month)} · 共 {data?.total ?? 0} 节`；右侧学科切换（来自学科字典）：`<el-radio-group :model-value="subjectId" size="small" @update:model-value="emit('update:subjectId', Number($event))">`：`全部学科`（`0`）+ 每个启用学科（`subject.id`）；切换 → 父组件重新拉取 `POST /api/workbench/month-lessons?subjectId=`。
- 表格（`el-table :data="data?.lessons ?? []"` `v-loading="loading"` `empty-text="本月暂无排课"`）列：`日期`（`lessonDate`，`.num`）、`时段`（`{slotStart}-{slotEnd}`，`.num`）、`学生`（`studentName` + `isMakeup` 「顺延」tag）、`学科`（`subjectName`）、`状态`（`StatusTag`）。`操作` 列：
  - `l.operable` → `完成` | `部分上课` | `请假`（link 按钮，emit 对应事件）；
  - 否则：`l.status === 'PENDING'` → `.muted` `l.pausedPending ? '暂停待排' : '未到上课日'`；其他状态 → `—`。
- 说明：本视图为查看用途 + 本月内日期 ≤ 今天的待上课课次可补点（契约 §14.2：`operable=true` 的项复用课次操作接口）；未来日期服务端返回 `operable=false` → 只读（spec workbench）。
- 切换学科后由父组件更新 `data`；加载中保留旧数据 + `v-loading`（设计拟稿）。

#### 4.9.6 `MissedLessonsPanel.vue`（上月漏点）

- Props `{ data: WorkbenchMissedLessonsVO | null; loading: boolean }`；emits `complete`、`partial`、`leave`。
- 顶部提示 `.task-tip`：`{monthLabel(data?.month)} 待上课、未点状态的课次；可补点完成 / 部分上课 / 请假，补点后不再出现在此列表。`
- 表格列同本月排课（日期、时段、学生、学科、状态、操作）；操作列：`l.operable` → `完成` | `部分上课` | `请假`（补点，服务端对上月 `PENDING` 放行，契约 §7.3 / §14.3）；否则 `.muted` `—`。
- 空态：`上月没有漏点的课次`；`v-loading="loading"`。
- 数据来源：`overview.stats.missedCount` 仅做入口数量，列表以 `POST /api/workbench/missed-lessons` 返回为准（`total/lessons`）。

#### 4.9.7 `CompleteLessonDialog.vue`（完成课次）

- Props `{ modelValue: boolean; lesson: LessonActionTarget | null }`；emits `update:modelValue`、`success(action: LessonActionVO)`。`el-dialog title="完成课次" width="520px" :close-on-click-modal="false"`。
- 打开时重置表单；顶部 `.task-tip`：`{studentName} · {subjectName} · {lessonDate} {slotStart}-{slotEnd} · 计划 {formatMinutes(plannedMinutes)}`。
- 字段：
  - **课后记录（选填）**：`content`（textarea rows 3，maxlength 500，show-word-limit，placeholder「这节课讲了什么」）、`homework`（input，maxlength 200，placeholder「布置的作业」）、`feedback`（textarea rows 2，maxlength 300，show-word-limit，placeholder「学生课堂表现」）；旁注 `.muted`「课后记录可跳过，之后可在「课次管理」补录」；
  - **备注（选填）**：textarea rows 2，maxlength 500，placeholder「留一句说明，方便以后查」；
  - **图片（选填）**：`<ImageUpload v-model="attachments" :limit="3" />`。
- 提交（okText「确认完成」）：`note` = 三项 trim 后，全空 → 不传；否则 `{ content, homework, feedback }`；`completeLesson(lesson.lessonId, { remark: remark.trim(), attachmentIds, ...(note ? { note } : {}) })`（#26）→ 成功 `ElMessage.success(\`已完成：${studentName} · ${lessonDate}\`)`→ emit`success(res)` → 关闭。错误：`40001` 回填（`content/homework/feedback/remark`）；`42201/42202` 请求层提示（如已被他端操作），关闭并触发父组件刷新（设计拟稿）。

#### 4.9.8 `PartialLessonDialog.vue`（部分上课）

- Props `{ modelValue: boolean; lesson: LessonActionTarget | null }`；emits `update:modelValue`、`success(action: LessonActionVO)`。`el-dialog title="部分上课" width="480px" :close-on-click-modal="false"`。
- 打开时：重置表单；默认 `actualHours = Math.max(0.5, minutesToHours(plannedMinutes) - 0.5)`（如计划 1.5h → 1.0h，设计拟稿）；**估算单价**：`getStudent(lesson.studentId)`（#10）取 `prices.find(p => p.subjectId === lesson.subjectId)?.unitPrice` 缓存到 `unitPriceCents`（失败保持 `null`，不阻塞填写）。
- 顶部 `.task-tip`：`{studentName} · {subjectName} · {lessonDate} {slotStart}-{slotEnd} · 计划 {formatMinutes(plannedMinutes)}`。
- 字段与计算（computed）：
  - `actualHours`：`el-input-number`（小时，`:min="0.01" :step="0.5" :precision="2" controls-position="right"`，宽 160px）；
  - `actualMinutes = hoursToMinutes(actualHours)`；`valid = actualMinutes >= 1 && actualMinutes < plannedMinutes`；
  - `shortMinutes = plannedMinutes - actualMinutes`；
  - `estimateDeduction = unitPriceCents != null && valid ? Math.round((shortMinutes * unitPriceCents) / plannedMinutes) : null`（与契约 §7.3.2 折价公式同构的四舍五入到分估算）；
  - `.hint-box`（valid 时）：`少上 {formatMinutes(shortMinutes)} · 折价 ≈ {estimateDeduction != null ? formatYuan(estimateDeduction) : '以提交后收费单为准'}（{estimateDeduction != null ? \`${shortMinutes} ÷ ${plannedMinutes} × ${formatYuan(unitPriceCents!)}\` : '按收费单单价快照'}）；折价在次月收费单扣减，若次月停课或退课无账单可挂则转未挂账退款。`+`.muted`「（折价为按当前单价估算，实际以收费单单价快照为准）」；invalid 时橙色提示：`实上时长需大于 0 且小于计划时长 {x} 小时`。
  - **备注（选填）**：textarea rows 2，maxlength 500；
  - **图片（选填）**：`<ImageUpload v-model="attachments" :limit="3" />`。
- 提交（okText「确认部分上课」）：`!valid` → `ElMessage.warning(...)`；否则 `partialLesson(lesson.lessonId, { actualMinutes, remark: remark.trim(), attachmentIds })`（#27；不传 `note`，课后记录可后续在课次管理补录）→ 成功 `ElMessage.success(\`已记部分上课：实上 ${minutesToHours(actualMinutes)} 小时，少上 ${minutesToHours(shortMinutes)} 小时（折价将在次月收费单扣减）\`)`→ emit`success(res)` → 关闭。错误：`40001`回填`actualMinutes/remark`；`42201/42202/42210` 请求层提示。
- 加载态：单价估算请求中显示轻量 `.muted`「折价估算中…」；提交中按钮 `loading`。

#### 4.9.9 工作台加载 / 空态 / 错误态与接口

- 首次进入与按需加载：`onMounted` 仅 `subjectsStore.loadEnabled()` + `loadOverview()`，`overviewLoading` 覆盖指标行 + 今日课表 + 待办（`v-loading`），`overview === null` 时指标待办笔数显示 `—`；`month-lessons` / `missed-lessons` 首次切到对应视图时按需加载，`loadedViews` 记录已加载视图防重复请求，`monthLoading` / `missedLoading` 仅覆盖各自视图；`refreshAll()` 仅重载 overview + 已加载视图并同步角标。
- 空态：今日课表「今天没有课，可以安排备课或排课」；待办「暂无待处理的未挂账退款」；本月排课「本月暂无排课」；上月漏点「上月没有漏点的课次」。
- 错误：`POST /api/workbench/*` 失败由请求层提示，并在对应视图内展示错误说明与「重试」按钮：`overviewError` → 指标区「工作台数据加载失败，今日进度与待办暂不可用」；`monthError` →「本月排课加载失败，请稍后重试」；`missedError` →「上月漏点加载失败，请稍后重试」；catch 分支置错误态并保留错误说明，不以 0 或空态冒充失败结果，点击「重试」重新拉取。
- 接口汇总：`workbench.getWorkbenchOverview`（#45）、`workbench.getWorkbenchMonthLessons`（#46）、`workbench.getWorkbenchMissedLessons`（#47）、`lesson.completeLesson`（#26）、`lesson.partialLesson`（#27）、`lesson.leaveLesson`（#28）、`billing.transferRefundPending`（#42）、`student.getStudent`（#10，部分上课折价估算）、`subject.listSubjects({ enabledOnly:true })`（#7，经 `subjectsStore.loadEnabled`）。

---

### 4.10 操作记录（`views/admin/OperationLogsView.vue`）

- **路由 / 布局**：`/admin/operation-logs`（name `admin-operation-logs`），`AdminLayout` 侧栏「数据」组「操作记录」，位于「统计看板」之后、「学科管理」之前；标题「操作记录」，副标题「按时间、学生、对象与动作追溯全部业务操作留痕」。
- **筛选栏**：日期范围（`el-date-picker` daterange，`YYYY-MM-DD`）、学生（`StudentSelect`）、对象类型、动作、来源端（选项来自 `POST /api/meta/enums`）、操作人 ID（`el-input-number`）、备注关键字（`el-input`，`maxlength=100` + `clearable` + `show-word-limit`）；动作下拉按所选对象类型联动，切换对象类型时清空不匹配的动作；「查询」「重置」按钮。
- **列表与分页**：`.panel-fill` + `.table-scroll` + `el-table height="100%"` + 固定底部分页（`background`，`page-sizes=[10,20,50,100]`）；列含操作时间、学生、对象、动作、状态变化、备注 / `extra` 摘要 / 图片预览、操作人 · 来源端、档案操作。摘要统一走 `formatOperationExtra`（含改单价 `originalUnitPrice` / `newUnitPrice` → 「单价：¥x → ¥y」），不另写第二套文案。
- **交互与异常**：查询带请求序号防竞态；筛选变化与分页条数变化重置 `page=1`；查询失败清空列表与总数、显示 `el-alert` 与空态重试提示；点击学生姓名或「档案」打开 `StudentDetailDrawer`，点击课次 / 收费单 / 退费单对象打开对应详情抽屉或弹窗；未挂账退款对象无独立详情，仅可跳学生档案。
- **视觉**：颜色、字号、圆角、边框取 `--el-*` 或组件默认，不写裸 hex、`:deep()`、`!important`；组件尺寸全站 default。

## 5. composable / 工具单测（任务 6.10 验证要求）

### 5.1 测试文件与配置

- 测试文件：`course-scheduling-web/src/composables/__tests__/useScheduleDraft.spec.ts`（配套 fixture：`course-scheduling-web/src/composables/__tests__/fixtures.ts`，导出 `makeGrid(overrides?)` 构造最小 `ScheduleGridVO`：1 个学科、2 个时段（09:00-10:30 / 14:00-15:30）、2 天、1 名学生池、1 条顺延卡片，可按参数增删课次/顺延/可编辑标记）。
- 配置：`vite.config.ts` 的 `test.environment = 'jsdom'`（提供 `localStorage`）、`include: ['src/**/__tests__/**/*.spec.ts']`；命令 `pnpm test`（`vitest run`）。
- 测试方式：直接调用 `useScheduleDraft()`（Pinia 无关、纯 `ref/computed` + `localStorage`）；`beforeEach(() => localStorage.clear())`；每个用例模拟「刷新」= 重新调用 `useScheduleDraft()` + `init(grid, ctx)`（同一 jsdom `localStorage`）。可选补充 `src/utils/__tests__/money.spec.ts`、`time.spec.ts`（`isTimeOverlap` 相邻端点不重叠、`yuanToCents` 精度）。

### 5.2 `useScheduleDraft` 用例清单

| #   | 用例                         | 步骤                                                                                                                                                                   | 断言                                                                                                                                                                                              |
| --- | ---------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| T01 | 空存储初始化                 | `init(grid, ctx)`                                                                                                                                                      | `changes=[]`、`dirty=false`、`restored=false`、`staleWarning=null`、`localStorage` 无该 key                                                                                                       |
| T02 | key 生成与隔离               | 断言 `draftStorageKey({teacherId:1,month:'2027-02',subjectId:1})`；`addFromPool` 后检查存储                                                                            | key === `'draft:1:2027-02:1'`；换 `teacherId/month/subjectId` 的 `init` 不恢复该草稿且 `changes=[]`                                                                                               |
| T03 | 新增变更持久化               | `addFromPool(3,'2027-02-06',2)`                                                                                                                                        | 返回 `ADD` 且 `clientId` 非空、长度 1–64；`changes.length=1`、`dirty=true`；`localStorage[key]` JSON 含 `schemaVersion=1`、`teacherId/month/subjectId`、`changes[0]`、`baseSnapshot`、`updatedAt` |
| T04 | clientId 唯一                | 连续 `addFromPool` 3 次                                                                                                                                                | 3 个 `clientId` 互不相同、均匹配 `/^[A-Za-z0-9_-]{1,64}$/`                                                                                                                                        |
| T05 | 刷新恢复（恢复）             | 会话 1：`addFromPool` ×2、`moveLesson` ×1；会话 2：`useScheduleDraft().init(同 grid, 同 ctx)`                                                                          | `restored=true`、`restoredCount=3`、`changes` 深等于保存前队列、顺序保持、`staleWarning=null`、`dirty=true`                                                                                       |
| T06 | 版本一致不误报               | 同 T05，grid 的 `days[].cells` 顺序打乱但课次集合与字段不变                                                                                                            | `computeGridSnapshot` 结果一致；`init` 后 `staleWarning=null`                                                                                                                                     |
| T07 | 版本不一致提示（数据变化）   | 保存草稿后，服务端 grid 新增一个课次（或某课次 `billId` 变化）→ 会话 2 `init(newGrid, ctx)`                                                                            | `stale=true`、`staleWarning` 非空（含「已发生变化」）；可重放变更仍保留；存储的 `baseSnapshot` 已更新为 newGrid 快照                                                                              |
| T08 | 失效变更剔除                 | 草稿含：针对 `lessonId=101` 的 `MOVE`、针对 `studentId=9` 的 `ADD`、针对 `originLessonId=88` 的 `DEFER_MAKEUP`；新 grid 中 101 变为 `COMPLETED`、学生池无 9、顺延无 88 | `init` 后 3 条全部进入返回的 `dropped`、`changes=[]`、`restored=false`、`staleWarning` 提示有失效项（或仅失效提示）、`localStorage` 该 key 被移除                                                 |
| T09 | 目标日期变为不可编辑         | 草稿 `ADD(date=A)`，新 grid 中 A 日 `editable=false`                                                                                                                   | 该 `ADD` 被丢弃并进入 `dropped`；其余可编辑日期的变更保留                                                                                                                                         |
| T10 | 整月只读                     | 新 grid `editable=false`                                                                                                                                               | 全部草稿变更丢弃，存储被移除                                                                                                                                                                      |
| T11 | MOVE 二次移动原位更新        | `moveLesson(101 → 02-07/slot2)`，再 `moveLesson(101 → 02-08/slot1)`                                                                                                    | 队列中针对 101 仅 1 条 `MOVE`，`toDate/toSlotId` 为最新值，`clientId` 不变                                                                                                                        |
| T12 | MOVE 回原位抵消              | `moveLesson(101 → 02-07/slot2)` 后再 `moveLesson(101 → 原始日期/原始 slotId)`                                                                                          | 返回 `'reset'`；`changes` 不含 101；无其他变更时 `dirty=false`、`localStorage` key 被移除                                                                                                         |
| T13 | 草稿虚拟课次二次移动 / 取消  | `addFromPool` → `moveVirtual(clientId, …)` → `removeVirtual(clientId)`                                                                                                 | 移动后仍 1 条且 `date/slotId` 更新；`removeVirtual` 后 `changes=[]`、存储移除                                                                                                                     |
| T14 | 服务端课次带 MOVE 时取消     | `moveLesson(101 → X)` 后 `removeLesson(101)`                                                                                                                           | 队列中删 `MOVE`、新增 `REMOVE{lessonId:101}`（仅 1 条）；再对 101 `moveLesson(→ Y)` → 删 `REMOVE`、新增 `MOVE`                                                                                    |
| T15 | DEFER_MAKEUP 原位更新与取消  | `makeupDeferred(88, A, 1)` → 再次 `makeupDeferred(88, B, 2)` → `removeVirtual(clientId)`                                                                               | 始终 1 条 `DEFER_MAKEUP`，落点为 B/2；取消后为空                                                                                                                                                  |
| T16 | **保存部分成功：合并冲突项** | `changes=[c1,c2,c3]`；`applySaveResult({ saved:[{clientId:'c1',...}], conflicts:[conflict(c2), conflict(c3)] })`                                                       | `changes` 仅剩 `c2,c3`；`conflicts` 键为 `c2,c3` 且等于返回的冲突对象；`conflictCount=2`；`dirty=true`；`localStorage[key]` 仍存在且只含 `c2,c3`                                                  |
| T17 | **冲突项修正后清除标记**     | 接 T16：`moveVirtual('c2', 新格)` / `removeVirtual('c2')`                                                                                                              | `conflicts` 不再含 `c2`；`c3` 保留；修改后持久化                                                                                                                                                  |
| T18 | **全部成功：清除草稿**       | `applySaveResult({ saved:[c1,c2], conflicts:[] })`                                                                                                                     | `changes=[]`、`conflicts={}`、`dirty=false`、`conflictCount=0`；`localStorage.getItem(key) === null`（保存成功后清除草稿，D11）                                                                   |
| T19 | 再次部分成功直到清空         | 接 T16 再 `applySaveResult({ saved:[c2], conflicts:[conflict(c3)] })` → 修正 c3 → `applySaveResult({ saved:[c3], conflicts:[] })`                                      | 中间态仅剩 c3 且持久化；最终 `localStorage.getItem(key) === null`                                                                                                                                 |
| T20 | rebase 不改变更              | 有草稿时 `rebase(newGrid)`                                                                                                                                             | `changes` 原样保留、`staleWarning` 不产生、存储 `baseSnapshot` 等于 `computeGridSnapshot(newGrid)`；之后用 newGrid 重新 `init` 不报 stale                                                         |
| T21 | 手动清除 `clear()`           | `addFromPool` 后 `clear()`                                                                                                                                             | `changes=[]`、`conflicts={}`、`dirty=false`、`localStorage.getItem(key) === null`                                                                                                                 |
| T22 | 损坏 / 不兼容数据容错        | 分别写入：非 JSON 字符串、`schemaVersion=99`、`teacherId` 不匹配、`changes` 非数组 → `init`                                                                            | 视为无草稿（`restored=false`、无异常抛出）、对应 key 被移除                                                                                                                                       |
| T23 | 恢复后不恢复冲突标记         | 会话 1 设置过 `conflicts` 并保存；会话 2 `init`                                                                                                                        | `conflicts` 恒为 `{}`（冲突标记只对当次保存响应有效）                                                                                                                                             |
| T24 | 纯函数 `computeGridSnapshot` | 构造含课次与 deferred 的 grid                                                                                                                                          | 课次五元组按 id 升序、`deferredIds` 升序；对 `status / lessonDate / slotId / billId / 顺延增删` 敏感；对 `days` 原始顺序不敏感                                                                    |

（T16–T19 对应任务 6.10 的「恢复 / 清除 / 合并冲突项」验证要求；T05、T18、T19 为必测主干。）

---

## 6. tasks.md → 前端文件 / 组件对照（派活锚点）

| 任务            | 落点文件 / 组件 / 函数                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | 覆盖内容与验证                                                                                                                                                                                                                                                                                                                                                                                              |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1.4             | `course-scheduling-web/package.json`、`vite.config.ts`、`tsconfig.json`、`index.html`、`.env.*`、`src/main.ts`、`src/App.vue`、`src/router/{index,routes,guards}.ts`、`src/layouts/AdminLayout.vue`、`src/layouts/WorkbenchLayout.vue`、`src/api/request.ts`、`src/api/error.ts`、`src/utils/{tokenStorage,sourceClient}.ts`、`src/stores/{auth,enums,subjects}.ts`、`src/api/{auth,meta}.ts`、`src/styles/*`、`src/types/*`、`src/utils/{money,duration,time,date,form,debounce,oplog}.ts` | 单工程初始化；`/admin`、`/workbench` 两布局壳；Pinia；`Authorization` + `X-Source-Client` 注入；枚举拉取缓存；验证 `pnpm build` 通过且两路由壳可打开                                                                                                                                                                                                                                                        |
| 2.4             | `src/views/auth/LoginView.vue`、`src/components/ProfileGuideDialog.vue`、`src/components/AccountMenu.vue`、`src/components/ChangePasswordDialog.vue`、`src/api/auth.ts`、`src/stores/auth.ts`、`src/router/guards.ts`、`src/utils/tokenStorage.ts`                                                                                                                                                                                                                                          | 登录/注册页、首次登录画像引导、auth store（localStorage 存 token）、路由守卫；验证未登录访问 `/admin`、`/workbench` 跳登录（带 redirect），登录后回原路由                                                                                                                                                                                                                                                   |
| 3.5             | `src/views/admin/SubjectsView.vue`、`src/views/admin/StudentsView.vue`、`src/views/admin/students/StudentFormDialog.vue`、`StudentPriceDialog.vue`、`StudentActionDialog.vue`、`StudentDetailDrawer.vue`、`WithdrawResultDialog.vue`、`src/components/{OpConfirmDialog,ImageUpload,StatusTag,OperationTimeline,StudentSelect}.vue`、`src/api/{student,subject}.ts`、`src/composables/usePagination.ts`                                                                                      | 学科只读页；学生列表、新建/编辑弹窗（含新建分学科收费标准）、改单价、状态操作弹窗（备注+图片）、详情汇总档案/课程/收费标准/课次/收费单/退费单/操作记录时间线                                                                                                                                                                                                                                                |
| 5.5             | `src/views/admin/LessonsView.vue`、`src/views/admin/lessons/LessonDetailDrawer.vue`、`src/components/lesson/{CorrectLessonDialog,LessonNoteDialog}.vue`、`src/api/lesson.ts`、`src/types/lesson.ts`、`src/components/{StatusTag,OperationTimeline}.vue`、`src/composables/usePagination.ts`                                                                                                                                                                                                 | 课次列表筛选（月份/学生/学科/状态/含留痕/分页）、顺延待排虚拟行与留痕状态标签、详情抽屉、纠错弹窗（仅 已完成/部分上课 ↔ 请假）、课后记录补录/修改、操作记录                                                                                                                                                                                                                                                 |
| 6.10            | `src/views/admin/ScheduleView.vue`、`src/views/admin/schedule/{StudentPool,ScheduleGrid,DeferredPool,DeferredConfirmDialog,ScheduleResultDialog}.vue`、`src/views/admin/schedule/useScheduleBoard.ts`、`src/composables/useScheduleDraft.ts`、`src/composables/__tests__/{useScheduleDraft.spec.ts,fixtures.ts}`、`src/api/schedule.ts`、`src/types/schedule.ts`、`src/utils/time.ts`、`src/components/{MonthSwitcher,StatusTag}.vue`                                                       | 学科选择器、学生池、月历网格、原生 HTML5 拖拽（池→格 ADD、格→格 MOVE、拖出 REMOVE、顺延待补→格 DEFER_MAKEUP、待补排入取消）、即时校验（一格一人/同学生同日重叠含跨学科）、可编辑范围（`grid.editable/day.editable` + 只读态）、`useScheduleDraft`（localStorage 恢复/清除/合并冲突项 + vitest）、冲突高亮与悬浮原因、保存前顺延清单确认弹窗、保存响应处理（`conflicts`、`SKIPPED_PAID`、`deferredSummary`） |
| 7.1             | `src/views/admin/BillsView.vue`、`src/views/admin/RefundsView.vue`、`src/views/admin/billing/{BillDetailBlock,BillDetailDialog,RefundDetailDialog}.vue`、`src/api/billing.ts`、`src/types/billing.ts`、`src/utils/{money,billingText}.ts`、`src/components/{OpConfirmDialog,StudentSelect,StatusTag,OperationTimeline,ImageUpload}.vue`                                                                                                                                                     | 收费单列表（月份/学生/状态/分页）+ 展开明细（正常计费/往月补计/少上扣减负向行/合计）+ 标记已收（收款日期）/撤销收款弹窗；退费单列表 + 标记已退（到账日期）弹窗；未挂账退款面板（状态/学生筛选）+ 标记已转账弹窗；详情与操作记录                                                                                                                                                                             |
| 7.2（前端部分） | `src/views/admin/DashboardView.vue`、`src/components/{StatCard,MonthSwitcher}.vue`、`src/api/dashboard.ts`、`src/types/dashboard.ts`、`src/utils/money.ts`                                                                                                                                                                                                                                                                                                                                  | 四张指标卡 + 月份切换；数据来自 `POST /api/dashboard/stats`；空月全 0 展示                                                                                                                                                                                                                                                                                                                                   |
| 7.4             | `src/views/workbench/WorkbenchView.vue`、`src/views/workbench/components/{TodayLessonsPanel,TodoPanel,MonthLessonsPanel,MissedLessonsPanel}.vue`、`src/components/lesson/{CompleteLessonDialog,PartialLessonDialog}.vue`、`src/components/{OpConfirmDialog,StatusTag}.vue`、`src/api/workbench.ts`、`src/api/lesson.ts`、`src/api/billing.ts`、`src/types/workbench.ts`、`src/utils/duration.ts`                                                                                            | 顶部三项指标；今日课表与三个操作弹窗（完成：课后记录+备注+图片；部分上课：实上小时+少上自动计算+折价≈+备注+图片；请假确认）；本月排课按学科切换（来自字典）；上月漏点页签与补点（三种操作）；未挂账退款待办已转账弹窗；未来日期只读（`operable=false`）；刷新联动                                                                                                                                           |
| 8.3（前端部分） | `course-scheduling-web/vite.config.ts`（dev 代理）、`course-scheduling-web/nginx.conf`、`course-scheduling-web/package.json`（`pnpm build` → `course-scheduling-web/dist`）、`course-scheduling-web/.env.production`                                                                                                                                                                                                                                                                        | `pnpm build` 产物由 Nginx 静态托管，history 路由回退使 `/admin`、`/workbench` 可访问，`/api`、`/uploads` 反代到 `http://127.0.0.1:8080`                                                                                                                                                                                                                                                                     |

---

## 7. 波次建议（供编排参考）

| 波次                | 内容                                                                                                                                                                                                                                                                                                                | 覆盖任务                      | 依赖 / 说明                                                                                                                                                               |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- | --------------------------------------------- |
| W1 骨架与公共层     | 工程配置、`main/App/router/guards`、两布局壳、`request/error`、`tokenStorage/sourceClient`、`stores/auth                                                                                                                                                                                                            | enums                         | subjects`、`types/_`、`utils/_`、基础样式、`api/\*` 全部模块（可按端点先落签名）、`LoginView`、`ProfileGuideDialog`、`AccountMenu`、`ChangePasswordDialog`                | 1.4、2.4 | 所有页面的前置；`pnpm build` + 两路由壳可打开 |
| W2 通用组件与简单页 | `OpConfirmDialog`、`ImageUpload`、`StatusTag`、`OperationTimeline`、`StatCard`、`MonthSwitcher`、`StudentSelect`、`usePagination`；`SubjectsView`、`SlotsView(+SlotFormDialog)`、`DashboardView`                                                                                                                    | 7.2 前端、3.5 部分、6.10 前置 | 依赖 W1；不依赖业务页                                                                                                                                                     |
| W3 业务页并行       | ① `StudentsView` + `students/*`；② `LessonsView` + `lessons/*` + `components/lesson/{CorrectLessonDialog,LessonNoteDialog}`；③ `BillsView`、`RefundsView` + `billing/*`；④ `components/lesson/{CompleteLessonDialog,PartialLessonDialog}` + `workbench/*`；⑤ `useScheduleDraft` + 单测（纯逻辑，可与 ①–④ 并行先写） | 3.5、5.5、7.1、7.4、6.10 前半 | 依赖 W1/W2；`Workbench` 的操作弹窗与 `Lessons` 的课后记录弹窗互不依赖；`utils/billingText.ts`（`billSummaryText`）由 ③ 落盘，供 `BillsView` 与 `StudentDetailDrawer` 共用 |
| W4 排课页           | `useScheduleBoard` → `StudentPool / ScheduleGrid / DeferredPool` → `DeferredConfirmDialog / ScheduleResultDialog` → `ScheduleView` 装配；跑 `pnpm test`（useScheduleDraft 24 例）                                                                                                                                   | 6.10                          | 依赖 W1/W2 与 W3⑤；对 W3①（学生池数据由后端提供，不依赖前端学生页）无强依赖，可在 W3 期间并行                                                                             |
| W5 联调与交付       | 全页面 `pnpm typecheck` / `pnpm build` / `pnpm test`；按 §1.7 部署 Nginx；走通任务 6.10、7.1、7.4、8.3 手工验收路径                                                                                                                                                                                                 | 8.3 前端部分                  | 依赖 W1–W4 完成                                                                                                                                                           |

---

## 8. 待确认项

| 编号 | 问题                                                                                                                                                                  | 建议默认值（本文已按此设计）                                                                                                                                                                                        |
| ---- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Q1   | ~~密码最小长度：契约 6–20 位 vs 前端 ≥8 位~~                                                                                                                          | 已统一：契约 §2.1/§2.2/§2.5 与前端校验均为 **8–20 位**，后端按契约 8–20 实现                                                                                                                                        |
| Q2   | 登录成功默认落地页（无 `redirect` 时）与 `/` 重定向                                                                                                                   | `/` → `/admin/analytics`；登录/注册后无 `redirect` 也去 `/admin/analytics`；已登录访问 `/login` 同规则                                                                                                              |
| Q3   | 后台菜单分组：任务描述把「学科管理」放在「教务」，原型实际在「设置」组，且教务顺序为「学生管理、排课管理、课次管理、时段模板」；原型「工作台 / 今日工作台」为跨区入口 | 以原型为准：工作台（今日工作台→`/workbench`）/ 教务（学生管理、排课管理、课次管理、时段模板）/ 账务（收费单、退费单）/ 数据（统计看板）/ 设置（学科管理）；若需严格按任务描述，仅调整 `AdminLayout.vue#MENU_GROUPS` |
| Q4   | 新建学生的「分学科收费标准」表单形态；注册表单 name/city 是否必填（契约选填 + `profileCompleted` 引导，原型为必填）                                                   | 新建学生按启用学科逐行填写（不提供「添加学科」行，规避 spec「不为既有学生新增第二门课入口」）；注册表单 name/city 选填，未填由首次登录画像引导补全                                                                  |
| Q5   | 收费单页原型顶部「应收 / 已收 / 未收」汇总卡：契约无汇总接口，按当前分页数据计算会失真                                                                                | 第一版不渲染汇总卡；若必须保留，需后端新增汇总接口或在契约外扩展（不在本次范围）                                                                                                                                    |
| Q6   | 部分上课折价「≈」预览：`WorkbenchLessonVO` 不含单价字段，无法拿到折价公式所需的收费单单价快照                                                                         | 打开弹窗时调用 `getStudent(studentId)` 取当前单价估算并明确标注「≈ / 按当前单价估算，实际以收费单单价快照为准」；取不到时显示「以提交后收费单为准」                                                                 |
| Q7   | 工作台「本月排课」是否允许操作：spec workbench 写「该视图为查看用途」，契约 §14.2 与任务要求「本月已过日期可在本月列表补点」且返回 `operable`                         | 按契约/任务：`operable=true` 的行展示「完成 / 部分上课 / 请假」，未来日期与暂停待排由服务端 `operable=false` 只读；如需纯查看，仅隐藏 `MonthLessonsPanel.vue` 操作列                                                |

---

## 9. 教师助手（teacher-agent-assistant，W1 前端实现）

本节记录 `teacher-agent-assistant` 前端落点与实现口径，设计依据为 `openspec/changes/teacher-agent-assistant/design-detail.md` 第 6、10 章与 `design.md` D8–D10。

### 9.1 文件与职责

| 文件                                                                 | 职责                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| -------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------ |
| `src/types/agent.ts`                                                 | `AgentStatusVO` / `AgentRunVO` / `AgentConversationDetailVO` / `AgentActionVO` / `AgentActionPreviewVO` / `AgentGuideLinkVO` / `AgentSseEnvelope` 等契约类型，与后端 VO 字段一一对应                                                                                                                                                                                                                                                             |
| `src/utils/agent.ts`                                                 | 上下文白名单 `AGENT_CONTEXT_KEYS` 与 `normalizePageContext`、`positiveIdQuery` / `monthQuery` / `dateQuery`（真实日历校验）、`validatedGuideLink`（19 个引导意图的路由/query 白名单）、`stripGuideQuery`、`agentTimeMs`（按东八区解析）、`newClientRequestId`、`agentErrorCopy` / `agentErrorPolicy`、动作/运行状态中文文案                                                                                                                      |
| `src/api/agent.ts`                                                   | `/api/agent/**` 普通请求封装（全部 `silentError`）；`confirmAgentAction(actionId, expectedRevision)` 只构造 `{ expectedRevision }`；`streamAgentRunEvents(runId, { lastEventId, signal, onEvent, onBytes, onOpen })` 用 `fetch` + `ReadableStream` 解析 SSE；导出 `AgentSseUnavailableError`、`AgentStreamProtocolError`、`isValidEventPayload`；HTTP 401/`40101` 复用 `handleUnauthorizedResponse()`                                            |
| `src/stores/agentContext.ts`                                         | 页面上下文内存登记：owner 保护（旧页面卸载不会清掉新页面已登记的上下文）、`dismissKey` / `dismissAll`、`snapshot(area)`（过滤用户移除键、空值与非本区域 routeName；routeName 属于另一区域时整份返回 null），不落任何持久化                                                                                                                                                                                                                       |
| `src/stores/agent.ts`                                                | 助手主 store：按区域的 status/statusPhase、抽屉 `opened`、会话列表/分页加载、当前会话、消息、动作 map（按数字 id 字符串键）、run map、SSE/轮询传输状态、待发 `pendingSend`、确认/取消阶段、通知与错误                                                                                                                                                                                                                                            |
| `src/components/agent/AgentEntry.vue`                                | 两布局头部入口按钮；未配置/未启用时由 store 状态控制                                                                                                                                                                                                                                                                                                                                                                                             |
| `src/components/agent/AgentDrawer.vue`                               | 抽屉壳：历史会话侧列（可新开会话/切换/加载更多）、消息区、状态重试、输入区（Enter 发送 / Shift+Enter 换行、输入法组合态不触发；字数上限取 status.limits.maxMessageChars）、关闭按钮、引导跳转；空会话提供区域相关的安全示例按钮（只填入输入框，不自动发送，不触发确认/写操作；已有消息或运行中不显示）                                                                                                                                           |
| `src/components/agent/AgentMessageList.vue`                          | 消息列表、加载更早消息、把 `actionId` 映射到动作卡（执行型 → `AgentActionCard`，引导型 → `AgentGuideCard`）、动作按钮事件转发、加载失败重试                                                                                                                                                                                                                                                                                                      |
| `src/components/agent/AgentActionCard.vue`                           | 预览（标题、摘要、字段 before→after、影响、提醒、课次/账单/排课结构化预览）→ 确认/取消按钮 → 终态结果（摘要、字段、对象、排课结果、冲突、已跳过收费单、顺延摘要）；`confirmPhase` / `cancelPhase` 状态机；`retryable` 仅显示“重试同一动作”；`nowMs` 可注入用于过期判断；终态展示“刷新当前页”。排课冲突占用在预览中取 `AgentOccupantVO.date`，在保存结果中取 `ConflictOccupantVO.lessonDate`（结果卡展示 `lessonDate`/`slotName`，不混用两种 VO） |
| `src/components/agent/AgentGuideCard.vue`                            | 仅渲染引导摘要与白名单校验后的链接按钮，无确认/取消入口；不合法链接显示“引导链接无效”，不 emit                                                                                                                                                                                                                                                                                                                                                   |
| `src/components/agent/AgentRunProgress.vue`                          | 运行状态、工具步骤进度、取消运行按钮（进行中）、等待确认/失败/取消文案                                                                                                                                                                                                                                                                                                                                                                           |
| `src/components/agent/AgentContextBar.vue`                           | 已登记的页面上下文标签与移除/清空（移除仅影响本次快照，不改动原页面筛选）                                                                                                                                                                                                                                                                                                                                                                        |
| `src/layouts/AdminLayout.vue` / `WorkbenchLayout.vue`                | 挂载 `AgentEntry` + `AgentDrawer`；`onMounted` 调 `agent.enterArea('admin'                                                                                                                                                                                                                                                                                                                                                                       | 'workbench')`，卸载时 `leaveArea`并`agentContext.clearAll()` |
| `src/views/admin/*View.vue`、`src/views/workbench/WorkbenchView.vue` | 登记页面上下文（白名单、随筛选/弹窗状态更新，卸载时按 owner 清理）；监听并执行引导 `intent`/ID 参数，失败时给失效提示，消费后 `router.replace` 去掉引导 query                                                                                                                                                                                                                                                                                    |

### 9.2 交互与安全口径

1. **确认只能来自显式点击**：助手文本里的“确认”“执行”等字样只是消息正文，`sendMessage` 永远只创建 run，不解析自然语言指令直接调用确认。`AgentActionCard` 挂载不会 emit `confirm`。
2. **确认请求体唯一字段 `expectedRevision`**：API 层用字面量构造并 `satisfies { expectedRevision: string }`；不使用 `action`、预览或表单对象展开。再次确认由 store 重新读取当前 `actionMap` 中的 revision。
3. **阶段与互斥**：`confirmPhaseByAction` / `cancelPhaseByAction` 取值 `idle | submitting | uncertain | retryable`；确认/取消共享互斥守卫——任一处于 `submitting` 或 `uncertain` 时，两者均忽略再次触发。卡片另有本地锁（props 未变时的连续点击只 emit 一次）。
4. **结果未知不重放写请求**：确认请求网络异常/超时（`ApiError.code === -1`）、未知错误或 `42405/42406/42407` 等需核对场景，进入 `uncertain` 并 `GET action` 对账；核对仍 `PROPOSED` 时展示显式“重试同一动作”（`retryable`），由教师重启同一 actionId + 当前 revision；服务端终态优先，迟到的 `PROPOSED` 响应不能覆盖已有终态（`upsertAction` 守卫）。
5. **明确可重试与过期**：只有 `42408 AGENT_EXECUTION_RETRYABLE` 进入 `retryable` 并显示“重试同一动作”；`42406`/`STALE`/`EXPIRED`/`CANCELLED`/`SUPERSEDED`/`FAILED`/`SUCCEEDED`/`PARTIAL` 等终态一律不显示确认/取消入口。`expiresAt` 已过（按 `agentTimeMs` 东八区）时卡片隐藏按钮并显示“动作已过期，未写入，请重新发起预览”；store 的 `confirmAction` 同样拒绝过期提交。
6. **发送幂等**：`sendMessage` 先做可用性、去空、字数上限、进行中 run/发送阶段检查；`pendingSend` 保存整份请求快照（含当时 context 与 clientRequestId）。只有结果未知（`-1`/未知）保留待发，`retryPendingSend` 原样复用；`42412`、明确失败与成功都清待发；`42413` 还会丢弃当前会话与订阅。`sendMessage` 返回 `true` 才允许抽屉清空输入框。
7. **SSE 可靠性**：按连续 seq 应用；发现缺口缓存后续事件、立即 abort 当前流并按 `Last-Event-ID` 重连；无数据 45s（`AGENT_SSE_WATCHDOG_MS`，心跳的 3 倍）看门狗超时同样重连；`onBytes` 重置看门狗。非流式响应/HTTP 404/协议错误降级为 `GET run` 轮询（2s 起，最多 5s）；`PROPOSED` 动作轮询 `GET action`（2s 起，最多 4s），终态停止。任何主动停止（关闭抽屉、切区、离开页面、开始新会话）都只 abort 本地 fetch/timer，不调用服务端 cancel/confirm。
8. **run 与 action 状态不混写**：`run.waiting_confirmation` 停止 run 传输、GET 核对并按需轮询动作；动作成功不会把 run 改写为 `COMPLETED`。`runMap` 保留历史 run 快照。
9. **错误文案**：`agentErrorCopy(codeOrName, fallback)` 优先展示服务端 `errorMessage`/`message`，缺失时用固定中文文案；`422xx`/`40902` 业务拒绝统一附“未写入，请按最新页面状态重新发起预览”，不显示 STALE；未知码兜底“操作未确认，请稍后重试或刷新页面”。所有错误渲染为文本，不使用 `v-html`。日志只记录操作名/错误码，不记录 token、消息正文、context 原文或响应体。
10. **引导只导航**：`validatedGuideLink` 限定 `targetArea`、`route`、固定 `intent` 与 query 键集合（正整数 ID、`YYYY-MM`、真实日期）；未知 intent、跨站 URL、额外键、可执行脚本值一律拒绝。通过后由各原页面按 `guideFullPath`/`guideRunning` 守卫执行一次：定位/打开原弹窗后立即 `router.replace` 去掉引导 query。引导从不自动提交，不代填业务参数；`LESSON_DAILY` 只滚动定位课次行；`LESSON_CORRECT` 仅在唯一合法目标可确定时打开纠错弹窗，多个可选目标时只开详情，无可纠错目标时提示失效且不打开弹窗；未挂账退款按 `refundPendingId` 逐页（size≤100）找到并校验 `PENDING` 后才打开“已转账”弹窗。`SLOT_MANAGE` 只定位到时段模板页并消费 `intent=slots`，不自动打开 `SlotFormDialog`。
11. **隐私与降级**：页面上下文只保存在内存，不写 localStorage/sessionStorage；不采集筛选关键词/表单内容；不向 UI 暴露 baseUrl/apiKey。状态不存在、`enabled=false`、`modelConfigured=false` 或状态请求失败时抽屉不显示可用输入/确认入口，原页面所有查询与按钮不受影响；`disabledReason` 仅映射安全文案。助手在后台/工作台两个布局各自独立进入/离开区域，切换区域不跨区复用会话或动作。

### 9.3 测试落点

- `src/utils/__tests__/agent.spec.ts`：上下文白名单/查询参数边界/引导链接拒绝矩阵/错误码文案/时间解析。
- `src/api/__tests__/agentApi.spec.ts`：9 个普通接口的真实 URL/query/请求体；创建 run 只带 5 个契约字段，确认请求只带 `expectedRevision`，取消/查询请求不带请求体。
- `src/api/__tests__/agentStream.spec.ts`：SSE 请求头（Bearer、`X-Source-Client`、`Last-Event-ID`）、分块拆帧（中文字节拆分）、CRLF、多行 data、心跳、坏帧/信封失配协议错误、非 SSE 响应/网络失败/Abort 分类。
- `src/stores/__tests__/agentContext.spec.ts`：owner 保护、移除键、区域过滤、`dismissAll`、不持久化。
- `src/stores/__tests__/agent.spec.ts`：状态加载与不可用、发送上下文与幂等重试、`42412/42413`、SSE 序号缺口重连与缓冲回放、`waiting_confirmation` 与动作终态不串写、确认只带 revision、`submitting/uncertain/retryable` 互斥与核对、`42408/42405/42407` 处理。
- `src/components/agent/__tests__/AgentActionCard.spec.ts`：确认不自动触发、连点一次、互斥禁用、retryable、过期、终态结果、取消；排课预览 `occupant.date` 与保存结果 `occupant.lessonDate` 分别展示；`AgentGuideCard` 只 emit 合法 `open-guide`，额外 query/未知 intent 被拒绝。
- `src/components/agent/__tests__/AgentDrawer.examples.spec.ts`：空会话示例只填入输入框、不调用发送/确认/取消；已有消息或运行中隐藏示例。
- `src/views/admin/slots/__tests__/SlotsView.guide.spec.ts`：`SLOT_MANAGE` 的 `intent=slots` 被消费并 `router.replace` 清除，保留无关 query，不打开时段弹窗。
- 其余视图层引导（学生/排课/课次/账单/退费/工作台）与完整浏览器运行时验证仍未包含在单元测试内；受沙箱限制，标准 `pnpm test`/`pnpm build` 无法在此环境直接执行（esbuild 子进程被拒），验证时用本地 `.build-tmp` 预加载 shim 以进程内 TS 转译替代 esbuild；`pnpm typecheck` 为真实 `vue-tsc --noEmit`。请在可正常启动子进程的环境复跑 `pnpm test` 与 `pnpm build`，并手工走查各引导目标。

## 10. 增量：公共字典、原因采集与工作台「上课情况」

- 公共字典：`api/meta.ts#getDicts`、`stores/dicts.ts#useDictsStore`（items/options(启用)/labelOf(含停用)/ensureLoaded 并发复用/refresh），路由守卫与枚举并行预加载。`StudentFormDialog` 年级下拉、`StudentsView` 筛选、`StudentSelect`、学生详情/排课学生池/导出均消费 `gradeCode`/`gradeLabel`，不再提交自由文本 `grade`。导出文件用 `gradeLabel`。
- 原因采集：`LeaveLessonDialog` 和 `StudentActionDialog`（仅暂停）以及 `LessonsView` 改判请假确认使用 `useDictsStore.options('attendance_reason')`，`el-select` + 必填说明（trim 1–500）+ 可选图片；提交前校验，API `40001` 保留在弹窗显示字段错误；通用 `remark` 独立。`CorrectLessonDialog` 用于其它改判目标，不强制原因。
- 月度视图：`WorkbenchView` 增加第四个懒加载页签「上课情况」，首次激活挂载 `AttendancePanel` 并持续保活，不重复拉取已有页签；`api/workbench.ts#getWorkbenchAttendance({month,studentId})`，类型在 `types/workbench.ts`。
- `AttendancePanel.vue`：可清空月份（默认服务端当月）、学生筛选、刷新/重试/空态/加载态；请求序号只接受最新结果。月历行覆盖整月，列取 `slots[]` 快照；列头、日期列 sticky，周末弱化、今天高亮。同格活课次优先于调课/作废留痕，`MAKEUP` 叠加「顺延」角标；状态文案 COMPLETED 已上、PARTIAL 实上/计划、PENDING 待上/暂停待排、LEAVE 请假；请假/暂停格展示分类·说明、附件缩略图或未填写提示。顶部汇总 10 卡与 `summary` 一致。
- 只读详情：`AttendanceDetail.vue` 展示完整原因、历史未分类说明、图片预览、操作人/时间/动作、原日期、顺延与补课去向，并链接到既有 `/admin/lessons`、`/admin/schedule` 入口，不提供完成/请假/暂停/取消写操作。卡片支持鼠标 hover 延迟速览（可移入卡片保持）、点击/触摸/Enter/Space 打开固定 `el-drawer`，Esc 关闭后焦点回触发卡片。`Teleport` 仅改变挂载位置，详情保持只读。
- 顺延清单：顶部展示本月待排/已排/已补计数；未补「顺延待补」、无补课跳转按钮；已补展示补课日期时段，点击切换至补课月份并定位定位带顺延角标的补课格，之后可返回原月；原日期缺失显示「原日期未知」。`historyPendingCount>0` 时可展开 `historyPendingMonths[]`，按月份按钮载入更早待补月份。
- 测试落点：`stores/__tests__/dicts.spec.ts`、`views/workbench/__tests__/AttendancePanel.spec.ts`；既有 API 契约、排课导出、StudentSelect、路由守卫及工作台回归已同步，`npm run typecheck` 与 `npm run build` 通过。未完成真实两教师账号浏览器手工走查与截图。
