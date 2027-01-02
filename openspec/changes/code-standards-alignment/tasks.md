# Tasks

## 1. 后端分层与事务（P0）

- [x] 1.1 在 `common.security` 定义 `TeacherAuthLookup` 端口及返回快照 record，由 `auth` 包实现并注入 `TeacherMapper`；将 `SecurityConfig`、`TeacherWriteLock`、`JwtAuthenticationFilter` 共 4 处 `com.css.auth.*` import 替换为端口依赖（D1）。验证：`common` 下无 `import com.css.auth.*`，且 `mvn -q "-Dtest=SecurityAndMetaApiTest" test` 通过。
- [x] 1.2 为 agent 包 8 处写事务补齐 `@Transactional(rollbackFor = Exception.class)`：`AgentRunFinisher.java:51,104,141,175`、`AgentRunTerminalizer.java:44`、`AgentQuotaService.java:100,128,143`；不改 `readOnly` 与 `MANDATORY` 事务（D2）。验证：`mvn -q "-Dtest=AgentRuntimeApiTest" test` 通过。

## 2. 后端校验补齐（P1）

- [x] 2.1 为 5 处 `@RequestBody(required = false)` 补 `@Valid`：`AgentController.java:116,144`、`FeedbackController.java:58`、`LessonLegacyController.java:34`、`StudentFilterController.java:26`；补齐 `FeedbackCreateRequest.category` 的 `@Size(max = 20)`、`LessonCorrectRequest.reasonType/reasonDetail` 与 `LessonNoteCommand` 三字段的长度约束（D3）。验证：运行一次直接相关的后端参数校验测试类通过，且保留 service 层 `keyword ≤ 20` 校验不变。

## 3. 前端主题与视觉值（P0）

- [x] 3.1 将 `WorkbenchLayout.vue:82-100` 与 `:117` 起的两套 `--wbv-*` 定义迁至 `src/styles/variables.css`，改用 `--el-*` 主题变量表达深浅两档，组件内只引用变量（D4）。验证：静态检查 `WorkbenchLayout.vue` 无裸十六进制色值，且深浅两套 `--wbv-*` 变量齐全。
- [x] 3.2 收敛其余 15 个文件中的 45 处散落裸十六进制色值到 `--el-*` 或主题文件统一定义的派生变量；移除 `CockpitDashboard.vue` 等处的蓝紫渐变与模板化视觉套路（D4）。验证：静态扫描页面/组件无裸十六进制色值与 `linear-gradient(..., #6366f1)` 类渐变（主题定义文件除外）。

## 4. 前端组件外观与输入上限（P0 / P1）

- [x] 4.1 将针对 Element Plus 内部类的 `:deep()` 与 `!important` 改为组件 props、`row-class-name` 或主题变量；保留自有作用域类的 `:deep()` 与动画禁用声明（D5）。验证：静态扫描无 `:deep(th.el-table__cell)` / `:deep(td.el-table__cell)` / `:deep(.el-icon)` 及组件覆写类 `!important`，页面视觉由用户验收。
- [x] 4.2 为 7 处文本输入补 `maxlength`：搜索关键字 `OperationLogsView.vue:238`、`StudentsDirectory.vue:166` 设 20；`OperationLogsView.vue:229`、`ScheduleView.vue:616`、`FeedbackInboxView.vue:130`、`CorrectLessonDialog.vue:170`、`PartialLessonDialog.vue:162` 按对应后端 `@Size` 上限设置（D6）。验证：静态检查关键字输入框 `maxlength=20` 且无遗漏，运行一次 `npm test -- src/utils/__tests__/validators.spec.ts` 通过。

## 5. 编码规范全量 Review（D7，语义等价）

- [x] 5.1 AST 精确改写前端 1005 处 `function` 声明为 `const` 箭头函数；41 处提升依赖例外保留并登记原因。验证：备份文件逆变换逐字节往返比对 207/207 一致；静态扫描 `SAFE 0 / BLOCKED 41`。
- [x] 5.2 消除生产代码 `any`（4 处）与通配 `import *`（3 处，含 1 个测试文件）；CSS 裸值/分号/嵌套/属性名扫描 0 命中。验证：静态扫描生产代码 `any` 0、`import *` 0。
- [x] 5.3 后端全量规范核查：分层依赖、Controller 校验与注入、事务 `rollbackFor`、调试输出、SQL `${}`、关键字长度设限。验证：明确违规 0（4 处只读/MANDATORY 事务、12 处参数校验/响应包装 if 属合规）。
- [x] 5.4 落地可执行 lint 规则（§十一）：新增 `eslint.config.js`（`.ts`/`.vue` 分设 parser，含 `prefer-template`、`no-new-object`、`no-console` 允许 error/warn）、`stylelint.config.mjs`（`.vue` 配 `postcss-html`，字号/圆角用存量档位白名单阻断新增裸值）、`package.json` 的 `lint`/`lint:css` 脚本与 devDependencies（含 `postcss-html`），同步双锁文件；9 处裸 rgba 收敛为 `variables.css` 等值 token；41 处提升依赖例外与 1 处测试 `as any` 加 `eslint-disable-next-line` 注明原因；字符串拼接改模板字符串。
- [x] 5.5 打包 / 集成验证（verification-scheduling §二）：修复 `api/request.ts` 响应拦截器类型桥接与 `DashboardView.vue` 3 处 `echarts.init` 漏替换；前端 `lint`/`lint:css`/`build`(`vue-tsc`)/`test`(94 文件 658 用例)、后端相关测试与 `mvn package` 全部退出码 0。

## 6. Hooks 与组件拆分（D8，A+B，行为等价）

- [x] 6.1 `OperationLogsView.vue`、`StudentsDirectory.vue` 复用 `usePagination`；`WorkbenchView` 三套分页收口到 hooks。验证：手写 `seq` 分页重复实现清零，相关测试通过。
- [x] 6.2 提升 5 个共享文件到 `components/billing` 与 `components/student`（含私有依赖），同步 9 处引用与测试。验证：跨 `views/` 私有组件引用 2 → 0。
- [x] 6.3 拆分 4 个超长函数（`buildBoard`、`streamAgentRunEvents`、`drawPage`、`applyEventPayload`）。验证：AST 复查全仓 >100 行函数 9 → 4（剩余为 store/hook 聚合体）。
- [x] 6.4 `WorkbenchView.vue` 按领域拆出 4 个 hooks。验证：主文件 1947 → 1263 行、script 835 → 151 行，新 hooks 全部函数 ≤100 行。
- [x] 6.5 打包阶段统一验证：`lint`/`lint:css`/`build`(`vue-tsc`)/`test`（94 文件 658 用例）全部退出码 0。

## 7. 小程序与后端同口径规范整改（D9，语义等价）

- [x] 7.1 小程序编码规范：`function` 声明改 `const` 箭头（30 文件约 130 处，`utils/request.ts` 的 `doRequest` 因声明前调用保留并注明原因）；抽出 `utils/constants.ts`（HTTP 状态/业务码/提示档位）与 `utils/format.ts`（`maskPhone`），`utils/error.ts` 导出 `isTechnicalMessage` 消除重复正则，`utils/request.ts` 导出 `createApiError`/`buildQueryString` 消除 4 处重复错误构造与手拼 query；`pages/today` 抽 `operablePendingOf`/`openSheet`/`currentPendingLesson`/`attachCommonPayload`；`api/lessons.ts` 拆 4 段上传流程。
- [x] 7.2 小程序 WXSS 裸色值收敛：`app.wxss` 的 `page{--*}` 增补 30+ 等值 token，8 个页面/组件 wxss 共 80+ 处 hex/rgba 等值替换为 `var(--*)`，视觉零变化。
- [x] 7.3 小程序可执行门：新增 `eslint.config.mjs`（`@typescript-eslint` 规则集同 Web 端）与 `stylelint.config.mjs`（颜色仅 `var(--*)`/关键字，字号与圆角用存量档位白名单），`package.json` 增 `typecheck`/`lint`/`lint:css`；测试夹具补 `export {}` 修 8 处 TS2451，`any` 夹具加文件级 disable 并注明原因。
- [x] 7.4 后端编码规范：清理 53 处无用/额外导入；`NeedBraces` 4 处、`MissingSwitchDefault` 4 处、`MultipleVariableDeclarations` 2 处（9 个变量）补齐；10 处超长方法（>100 行）按职责拆分：`SchedulePlanner.plan/planUpdate`、`ScheduleService.saveLegacy/processUpdate`、`StudentService.withdraw`、`AttendanceService.month`、`AgentActionExecutionTxService.executeLocked`、`OpenAiCompatibleAgentModelClient.parseSse`、`AgentRunLoop.execute`、`PrepareActionToolProvider.tools`。
- [x] 7.5 后端可执行门：新增 `config/checkstyle/checkstyle.xml` 与 `maven-checkstyle-plugin:3.6.0` 绑定 `verify`（`failOnViolation=true`、`violationSeverity=error`；构造器注入与多参方法降级为 `warning`，`ConstantName` 放开 `log`）。
- [x] 7.6 打包验证：小程序 `typecheck`/`lint`/`lint:css`/`jest`（15 套 157 用例）退出码 0；后端 `mvn -q checkstyle:check` 0 违规，`-Dtest=ScheduleApiTest,StudentWithdrawSettlementTest,StudentStateServiceTest,WorkbenchAttendanceApiTest,AgentRunLoopClarifyMetaTest,AgentRuntimeApiTest,ActionExecutionIntegrationTest,OpenAiCompatibleAgentModelClientStreamTest` 61 用例全通过。

## Workflow follow-up

- 页面视觉验收由用户执行；满足评审要求后再归档本变更。
