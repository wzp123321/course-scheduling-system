# Design

## Context

见 `proposal.md - Why`。规范偏差已按文件与行号定位；本变更只对齐已有硬约束，不新增能力，不改变接口契约。工作区存在大量未提交改动，实施只触碰盘点清单内的文件。

## Goals / Non-Goals

- Goals：解除 `common` 反向依赖；统一事务回滚注解；补齐 DTO / 请求体校验；把视觉值、组件外观覆写与输入上限收敛到规范允许的做法。
- Non-Goals：不重构业务服务、不调整 API 路径与响应体、不改成套页面布局、不做全站顺手清理、不改动 `size` / `vh` / 字号等已合规维度。

## Decisions

### D1 `common` 反向依赖解除：窄端口 + auth 实现（而非迁类）

- 现状：`SecurityConfig`、`TeacherWriteLock`、`JwtAuthenticationFilter` 共 4 处 import `com.css.auth.mapper.TeacherMapper` / `com.css.auth.entity.Teacher`，仅用于按 id 查教师与密码哈希。
- 决策：在 `common.security` 定义窄端口 `TeacherAuthLookup`（按 id 查询所需字段，返回 `common` 内 record），由 `auth` 包组件实现并注入 `TeacherMapper`；三个 common 类改为依赖该端口。
- 备选：把三个类迁入 `auth` 包。代价更小，但会把安全过滤链拆散到两个包，且 `common.security` 其余过滤器仍需 `common.config.SecurityConfig` 装配，长期边界更模糊。
- 理由：保持安全组件集中在 `common` 的同时满足 §1.3「`common` 不 import 任何业务包」，且不把业务实体泄漏进公共层。

### D2 写事务补齐 `rollbackFor = Exception.class`

- 仅对 agent 包 8 处非只读、非 `MANDATORY` 的 `@Transactional` 补齐属性；`@Transactional(readOnly = true)` 与 `OperationLogger` 的 `MANDATORY` 不改。
- 备选：全局统一事务模板。超出本次最小改动范围，不采用。

### D3 校验补齐采用「注解优先、service 兜底」

- 5 处 `@RequestBody(required = false)` 补 `@Valid`；同步补齐 DTO 上缺失的 `@Size`（反馈类别 ≤20、纠错原因字段、课后记录命令三字段）。
- `@RequestBody(required = false)` 且请求体为 null 时不触发 Bean Validation，保留现有 service 层空值与 `keyword ≤ 20` 校验，不重复实现。

### D4 前端视觉值收敛到主题文件

- `WorkbenchLayout.vue` 中浅/深两套 `--wbv-*` 定义（约 33 处裸 hex）迁至 `src/styles/variables.css`，改用 `--el-*` 主题变量表达，组件只引用变量；满足 `ui-theme-baseline` 的「派生变量随主题切换」。
- 其余 15 个文件中的散落裸 hex 按语义替换为对应 `--el-*` / 已定义派生变量；无法映射的状态色在主题文件中统一定义后引用。
- `CockpitDashboard.vue` 的蓝紫渐变按钮改为实色 `var(--el-color-primary)` + Element Plus 按钮外观；`styles/motion.css`、`styles/layout.css` 中的渐变逐处判定，装饰性渐变移除，主题必要渐变收敛到主题文件。

### D5 组件外观覆写处置

- 仅处理针对 Element Plus 内部类（`th.el-table__cell`、`td.el-table__cell`、`.el-icon` 等）的 `:deep()` 与 `!important`，改用组件 props、`row-class-name` 或主题变量。
- 自有作用域类的 `:deep()`（如 `.schedule-page :deep(.sched-wrap)`）与动画禁用类（如 `animation: none !important`）不属于改写 Element Plus 外观，保留以避免无依据的视觉回归。

### D6 输入上限对齐

- 7 处文本输入补 `maxlength`：搜索关键字按后端 `40001` 的 20 字符上限；表单字段按对应后端 `@Size` 上限。保留 `clearable` 与既有校验逻辑。

### D7 编码规范全量 Review（用户级 skills 权威规范）

依据 `~/.workbuddy/skills/openspec-apply-change/references/rules/coding-standard.md`、`vue-standard.md`、`verification-scheduling.md` 与项目 `docs/design/backend-design.md`，对前后端全量代码做静态 review 与语义等价整改。

- **函数声明默认 `const` 箭头函数**：用 TypeScript AST 精确判定提升依赖、`this`/`arguments`/`super`/`new.target`、生成器、`new Foo()`/`foo.prototype`、重载；1005 处可安全声明改写为 `const` 箭头函数（含泛型函数）。以备份文件做逆变换逐字节往返验证：207/207 文件除函数声明语法外零改动，保证业务行为等价。
- **41 处提升依赖例外**：`function` 声明保留（符合 §四「需要函数提升」例外），主要在 `stores/agent.ts`（25 处）与测试辅助函数，在评审记录中注明原因。
- **其余前端规范**：消除 `api/request.ts` 的 2 处 `Promise<any>`（改 `Promise<unknown>`）、`utils/debounce.ts` 的 2 处 `any`（改 `(...args: never[]) => unknown`）；`stores/agent.ts`、`DashboardView.vue`、`studentTabs.spec.ts` 的通配 `import *` 改具名导入。CSS 全量无裸色值/裸字号/缺分号/深层嵌套/驼峰属性。
- **后端规范**：全量扫描 `common` 反向依赖、Controller 注入 Mapper / 缺 `@Valid` / `@Autowired` / 业务 if、写事务缺 `rollbackFor`、调试输出、SQL `${}` 均为 0（4 处 `readOnly`/`MANDATORY` 事务无需 `rollbackFor`；12 处 Controller `if` 均为参数校验与响应包装，符合 §1.3）；keyword ≤20 覆盖各 service。
- **未改动的合规例外**：Canvas 图片导出色板（`scheduleImage.ts`、`compressImage.ts`）与测试断言中的色值/编号；`AgentDrawer.vue`、`ScheduleGrid.vue` 的 2 处非 `scoped` `<style>`（作用于 Element Plus teleport 弹层与 tooltip，加 scoped 会失效）；`vue-standard.md` 的目录骨架与本仓历史约定不一致，全量迁移属 §一禁止的 Breaking Change；`request.spec.ts:41` 的 `as any` 已有 `eslint-disable-next-line` 注明原因。
- **lint 规则落地（§十一）**：新增 `eslint.config.js`（flat config，`.ts` 用 `tsParser`、`.vue` 用 `vue-eslint-parser` + `tsParser`；规则含 `func-style` expression、`prefer-arrow-callback`、`prefer-template`、`no-new-object`、`@typescript-eslint/no-explicit-any`、`naming-convention`、`no-var`/`no-eval`/`no-console`（允许 `error`/`warn` 错误留痕）/`no-debugger`/`ForInStatement`/`no-restricted-imports`、`vue/no-v-html`）与 `stylelint.config.mjs`（颜色/阴影仅允许 `var(--*)` 与关键字；字号/圆角允许 `var(--*)` 与既有存量档位白名单，新增任意裸值阻断；`src/styles/**` 豁免，`.vue` 用 `customSyntax: 'postcss-html'`）；`package.json` 增 `lint` / `lint:css` 脚本与 devDependencies（含 `postcss-html`），同步双锁文件。9 处裸 rgba 装饰色收敛为 `variables.css` 等值 token；41 处提升依赖例外与 1 处测试 `as any` 加 `eslint-disable-next-line` 并注明原因；字符串拼接改模板字符串。
- **打包 / 集成验证（verification-scheduling §二）**：前端 `npm run lint`、`npm run lint:css`、`npm run build`（含 `vue-tsc --noEmit`）、`npm test` 均退出码 0（94 文件 / 658 测试通过）；后端 `mvn -q "-Dtest=SecurityAndMetaApiTest,AgentRuntimeApiTest,FeedbackApiTest" test` 与 `mvn -q -DskipTests package` 均退出码 0。打包阶段修复的 4 处 TS 错误：`api/request.ts` 响应拦截器解包类型桥接、`DashboardView.vue` 3 处 `echarts.init` 漏替换为具名 `initChart`。

### D8 Hooks 与组件拆分（A+B，行为等价）

按 `vue-standard.md` §三/§四/§五与 `coding-standard.md` §四落地：

- **分页统一**：`OperationLogsView.vue`、`StudentsDirectory.vue` 的手写 `seq`/`loading`/`total`/`list` 分页改为复用 `usePagination`（保留失败清空/越界回退到末页等特殊语义）；`WorkbenchView` 的三套按需分页收口到 hooks。
- **共享组件提升**：5 个文件物理迁至 `components/`（含私有依赖，避免反向依赖 views）：`billing/BillDetailBlock.vue`、`billing/BillDetailDialog.vue`、`student/StudentDetailDrawer.vue`、`student/studentText.ts`、`student/studentTabs.ts`；同步 9 个引用点（含 4 个测试）。跨 `views/` 私有组件引用从 2 → 0。
- **超长函数拆分**：`buildBoard`(161)、`streamAgentRunEvents`(156)、`drawPage`(150)、`applyEventPayload`(124) 拆为纯 helper / 事件处理 helper；全仓 >100 行函数 9 → 4（剩余均为 store/hook 聚合体）。
- **WorkbenchView 拆分**：新增 `views/workbench/hooks/{useWorkbenchView,useWorkbenchModel,useWorkbenchActions,useWorkbenchGuide}.ts`（985 行，全部函数 ≤100 行）；主文件 1947 → 1263 行，script 835 → 151 行，仅保留 hooks 编排与模板绑定。
- **打包验证**：前端 `lint`/`lint:css`/`build`/`test`（94 文件 658 用例）全部退出码 0；修复拆分过程中 `selectedDate` 双 ref、引导状态作用域与 6 处未使用符号/漏导入。

### D9 小程序与后端同口径规范整改（语义等价）

按 `coding-standard.md` §三/§四/§十一 与 `backend-design.md` §1.3，把 Web 端已落地的口径复制到小程序与后端：

- **小程序（原生 WXML/WXSS + TS）**：130 处 `function` 声明改 `const` 箭头（仅 `utils/request.ts` 的 `doRequest` 因 `request` 在声明前引用而保留，附 `eslint-disable-next-line` 说明）；抽出 `utils/constants.ts`（HTTP 状态、业务码、提示档位）与 `utils/format.ts`（`maskPhone`，消除页面反向引用），`utils/error.ts` 导出 `isTechnicalMessage`，`utils/request.ts` 导出 `createApiError` 与 `buildQueryString`，`pages/today` 抽 4 个复用的守卫/开单/取值助手；WXSS 以「等值 token + 白名单」方式把 80+ 处裸 hex/rgba 收敛到 `app.wxss` 的 `page{--*}`，视觉零变化。
- **小程序可执行门**：`eslint.config.mjs`（flat config，规则集与 Web 端一致，仅 `.ts`）× `stylelint.config.mjs`（颜色只允许 `var(--*)`/关键字，字号与圆角用存量档位白名单），`package.json` 增 `typecheck`/`lint`/`lint:css`；测试夹具补 `export {}` 修复 8 处 TS2451，`any` 夹具加文件级 disable 并注明理由。
- **后端**：清 53 处无用导入；补 `NeedBraces`/`MissingSwitchDefault`/`MultipleVariableDeclarations`；10 处 >100 行方法按职责拆为「校验/快照/分支处理」私有方法（`plan`→`validateChanges`，`planUpdate`→`applyStudentChanged`+`applyLessonUpdate`+`rejectUpdateConflicts`，`withdraw`→`settleBillsForWithdraw`/`settlePaidBill`/`settleUnpaidBill`/`collectOfflineCollectLessons`，`month`→`loadLessonGraph`+`buildDeferralItems`+`sortLessonRows`，`executeLocked`→`finishExecution`，`parseSse`→`buildSseResponse`+`collectToolCallDeltas`+`applyToolCallPiece`，`AgentRunLoop.execute`→`buildPromptMessages`/`checkRunGuard`/`checkRunAlive`/`callModelWithQuota`/`executeToolCalls`/`publishPreparedAction`+`ToolBatch`），全部语义等价（早返回替代嵌套 `if/else`、无输出重排）。
- **后端可执行门**：`config/checkstyle/checkstyle.xml` + `maven-checkstyle-plugin:3.6.0` 绑定 `verify`；`severity=error` 只保留可落地规则（导入、花括号、switch default、多变量声明、方法长度、命名等），构造器注入与既有宽参方法因属存量风格降级为 `warning`，`ConstantName` 放开 SLF4J 的 `log`。
- **验证**：小程序 `typecheck`/`lint`/`lint:css` 退出码 0、`jest` 15 套 157 用例通过；后端 `checkstyle:check` 0 违规、8 个相关测试类 61 用例通过。

## Risks / Trade-offs

- [D1 构造签名变化影响单测装配] → 同步更新直接相关的 Spring 测试与 Mock Bean 注入，只跑一次相关测试类验证。
- [D2 受检异常触发回滚导致行为收紧] → 仅限 agent 包写事务，运行一次 agent 相关测试类确认无回归。
- [D4 主题变量替换引发深浅色差] → 变量映射优先使用既有 `--el-*` 语义色；页面视觉验收由用户执行。
- [D5 表格单元格样式移除影响行高/对齐] → 优先用 `el-table` 的 `row-class-name` / `cell-style` 与主题变量替代；改到哪个视图按棘轮规则在该视图内落地。
- [D7 1005 处函数声明改写] → 已通过 AST 逆变换往返验证（207/207 文件零额外改动）、前端打包门（typecheck/build/test 658 通过）与 lint；41 处提升依赖例外保留 `function` 并已登记原因。剩余风险仅限页面视觉验收（由用户执行）。

## Migration Plan

无需数据迁移、无接口变更、无部署步骤。按 P0（D1/D2/D4/D5）→ P1（D3/D6）分批执行，每批独立验证；不回滚工作区既有未提交改动。

## Open Questions

无。
