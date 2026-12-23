# 自测报告：教师自然语言助手（2026-12-23）

Change：`teacher-agent-assistant`（OpenSpec）。上一轮 `course-core-design` 报告保留在 Git 历史。
实现范围：教师侧自然语言查询、服务端引导/预览/确认动作、运行/SSE/配额/恢复/保留期、前端共用助手抽屉与页面上下文、隐私/白名单/审计。
任务进度：**41/42**；仅任务 6.3 的真实模型评估因没有真实模型密钥/网络而未运行，清单与脚本已交付。**未提交、未推送。**

## 1. 自动化结果

| 层 | 命令（工作目录） | 实际结果 |
|---|---|---|
| 后端全量（生产修复后） | `mvn -q -B test "-DargLine=-javaagent:%USERPROFILE%\\.m2\\repository\\net\\bytebuddy\\byte-buddy-agent\\1.15.11\\byte-buddy-agent-1.15.11.jar"`（`course-scheduling-server/`） | exit 0；63 个测试类 / 372 tests / 0 fail / 0 error / 0 skipped |
| 后端最终打包/全量 | `mvn -q -B package "-DargLine=-javaagent:...byte-buddy-agent-1.15.11.jar"`（同上） | exit 0；**65 个测试类 / 379 tests / 0 fail / 0 error / 0 skipped**；生成 `target/course-scheduling-server-1.0.0.jar` |
| 后端定向回归 | 各新验收测试单独运行 / action 5 类定向 / runtime 2 类定向 | 全部 exit 0、0 failures / 0 errors |
| 前端单测 | `pnpm test`（`course-scheduling-web/`） | exit 0；**46 files / 394 tests** 全通过 |
| 前端构建 | `TMP=TEMP=<repo>/course-scheduling-web/.build-tmp pnpm build`（同上） | exit 0；`vue-tsc --noEmit` + Vite build，1878 modules transformed；仅既有 chunk >800k 提示 |

说明：后端额外 `-DargLine` 是本机 Java 21/Mockito 的 ByteBuddy agent 兼容参数，不跳过任何用例。前端标准脚本在本机用项目内 `.build-tmp` 作为 TMP/TEMP，避开 esbuild 对系统临时目录的 Access is denied；类型检查包含在 `pnpm build` 中并通过。`pnpm test` 有既有布局单测的 Element Plus 组件解析 warning（jsdom），不影响退出码或断言。

## 2. 本轮新增验收证据

- **运行/API/SSE**：`AgentRuntimeApiTest`（12）覆盖假模型文本与工具、等待确认终态、引导、取消、长历史摘要、保留期、SSE 重放/心跳/终态/订阅上限；本轮新增日运行/用量与教师并发配额拒绝、启动恢复遗留 RUNNING 并保留历史与有效动作。
- **缺失模型降级**：`AgentModelMissingDegradationTest`（2）验证 `modelConfigured=false` 的状态契约；模型未配置时创建 run 返回未配置错误、无会话/run/消息持久化、不调模型。
- **只读工具与隐私**：`AgentReadToolIntegrationTest`（4）覆盖学生/教学/财务只读工具、跨教师不可见、普通查询最小字段与显式敏感内容限制；`AgentEgressPolicyTest`（11）覆盖脱敏、敏感工具开关、候选引用与引导路由；`AgentRuntimeApiTest` 等覆盖工具 schema/错误响应不回显密钥。
- **真实假模型全链路**：`AgentRealChainEndToEndTest`（1）从真实 JWT/Controller 进入真实运行循环、工具执行器、动作创建与确认事务，调用真实 `BillService.markPaid`；确认前不写、确认后收费单 PAID 且恰 1 条 `operation_log`、`trace_id` 与 `agent_action` 一致、`source_client` 由后台区域推导、1 条 `ACTION_RESULT`、重复确认不增加模型调用/日志/结果。
- **动作并发/漂移/幂等**：`ActionExecutionIntegrationTest`（8）含跨教师共享学生两条真实连接 TOCTOU、锁内过期/午夜时间、STALE 摘要漂移、重复确认等；`ActionLockedTimeIntegrationTest`（2）、`AgentActionDigestTest`（2）、`ActionPreviewMetadataTest`（4）。
- **6.1/6.2 本轮新补**：`ActionOutcomeIntegrationTest`（2）覆盖 1 成功 + 1 冲突的部分成功排课（只写成功项、`PARTIAL`、1 条业务日志、重复确认不重复写），以及真实写完后抛瞬时异常：同一事务回滚业务/日志/结果、动作仍 `PROPOSED` 且返回 `AGENT_EXECUTION_RETRYABLE`，重试成功后仅一组写入/日志/结果。运行侧新增了对配额、缺失模型、重启恢复的测试（见上）。
- **6.6 保留期审计**：`AgentRuntimeApiTest` 保留期用例构造超期会话/消息/上下文/事件/工具明细/动作 payload preview 与 result，执行清理后：正文清空、超期事件/工具明细删除、动作摘要与 trace 保留、未到期和别的教师数据不动；本轮补了 `operation_log` 留存并 JOIN `agent_action`（按 trace 定位动作 ID、run ID、teacher、kind、status、confirmedAt）断言，定向通过且包含在最终全量。

## 3. 真实浏览器冒烟（仅一条聊天）

环境：临时数据库 `course_scheduling_w3_browser`（完成后已 DROP），后端 8080，Vite 本地前端 19399，本地回环假模型 8099（仅内存脚本，无外部网络）；浏览器为本机 Edge headless（Playwright 1.66.1）。

结果：真实登录态进入 `/admin/students`，`.agent-entry` 可见并可打开教师助手抽屉，填写“请用一句话介绍你能做什么”并发送，页面展示用户消息与假模型回复；数据库该 run 为 `COMPLETED`、2 条消息（USER/ASSISTANT）、0 个动作；`pageErrors=[]`、`consoleErrors=[]`。截图与脚本只在忽略目录 `course-scheduling-web/.build-tmp/e2e-agent/`。

限制：该冒烟只覆盖入口/抽屉/发送/消息显示的一次纯文本会话；没有覆盖所有业务页面的上下文清理、引导 chip、确认/取消/部分成功等真实浏览器交互，也不是真实模型效果评估。相关行为由组件/接口/集成测试覆盖，但不等价于完整浏览器 E2E。

## 4. 安全与隐私检查

- 扫描源码、配置、新增脚本与 `course-scheduling-web/dist`：仅命中 8 处集中在校验/集成单测、带 `test/fake` 命名的明显假占位（如 `sk-w1-validation-test-secret`、`sk-w3-real-chain-test-fake`）；业务源码、配置、新增脚本与 `dist` 无强密钥证据，JWT Bearer 无命中。无新增真实 `.env`，`course-scheduling-server/.env.example` 仅空占位；前端源码/产物未读取模型密钥环境变量。
- `AgentPropertiesValidationTest` 断言 `toString` 不含 API Key、白名单拒绝不回显 URL/密钥；`OpenAiCompatibleAgentModelClientTest` 断言响应错误/超时不回显密钥或原始响应体；`AgentResilientModelClientTest` 校验可重试/不可重试分类、截止时间与熔断。
- 模型端点白名单、供应商兼容约定、模型密钥只从服务端配置读取，已记录在 README/后端设计与环境示例。
- `AgentEgressPolicyTest`/`AgentReadToolIntegrationTest`：普通查询电话/地址默认打码、备注不出域；明确查询课后记录才返回受限最小片段；审计只保留摘要/类别而非原始参数/提示。
- 浏览器冒烟说明：为本地回环假模型生成的假密钥只存在于当次环境变量，未写入仓库，临时服务已停止、临时库已删除。未启用时原页面可用的回归由前端既有测试覆盖，但未在本轮浏览器冒烟中另测禁用态。

## 5. 未完成项/已知限制（不阻断本地验证结论，须在交付说明中保留）

1. **任务 6.3 真实模型评估未运行**：`scripts/agent-eval/` 已有 18 条中文金标/20 轮次/8 类、安全模式运行脚本、fixtures 模板、README；`node … --dry-run` exit 0。但没有真实模型 API Key，因而没有模型名实测、真实 prompt/schema 结果、真实通过率或失败样例；**不能把 dry-run 当作评估通过**。需要隔离环境配置后再运行并归档报告。
2. 真实浏览器仅完成上述一条聊天冒烟；完整逐页交互/动作卡浏览器回归未做。
3. 低风险契约边界：创建 run 幂等时 `conversationId` 空值被视为通配、与已有非空会话是否应严格冲突仍有设计解释差；此点未在最终中改动。共享锁/执行主链的安全性测试通过。
4. 澄清候选约束：当模型给出明确的候选集合时，任何嵌套/复数引用都必须属于候选；无候选时按正常首轮处理，不对缺失候选做全量拒绝（实现假设）。
5. `.build-tmp` 的浏览器证据为本地忽略目录，不属于提交产物；重新验证需在本地生成。

## 6. 结论

后端 379 tests、前端 394 tests、打包/构建和真实假模型链路、并发放回滚、保留期审计、安全脱敏测试通过；真实 Edge 冒烟通过一条助手对话。当前唯一未勾任务是 6.3 的真实模型评估（外部密钥缺失，脚本/清单已就绪）。最终提交门待用户决定；**未做 git add/commit/push**。
