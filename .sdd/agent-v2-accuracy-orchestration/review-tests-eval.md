# 测试与评估脚本静态交叉评审（卡点③ · agent-v2-accuracy-orchestration）

- 评审角色：只读交叉评审员；不改代码/测试/配置；未运行 mvn / node / pnpm。
- 评审对象：10 个测试文件 + `scripts/agent-eval/{golden-cases.json,run-agent-eval.mjs,README.md}`，对照 `design-detail.md` §3.3/§7/§8/§9、`specs/agent-assistant/spec.md`、`tasks.md` 1–4 章与生产实现签名。
- **结论：通过（静态）**。🔴 0 项；🟡 2 项（低风险覆盖补强）；🟢 4 项（观察）。
- 残留验证（评审人无法执行，必须由 Stage 5 收口）：`mvn test` 全量回归（含既有 `AgentRuntimeApiTest`/`AgentProperties*Test`）与 `node scripts/agent-eval/run-agent-eval.mjs --dry-run` 通过。

## 一、必查项检查表

| # | 检查项 | 结论 | 证据 |
|---|---|---|---|
| ① | 可编译性（签名/导入/断言 API） | ✅ 通过 | 逐项核对：构造器 `AgentToolRouteSelector(registry, properties)`、`AgentClarificationLoader(mapper, objectMapper, properties, selector, clock)`（Loader:46-53）、`AgentToolRegistry(providers, validator, properties)`；record 组件：`ToolOutcome` 10 参（ToolOutcome:23-25）、`AgentTool` 8 参、`ClarifyCandidate`/`ClarifyCandidateBlock`、`AgentModelResponse/ToolCall/Usage/Spec`（AgentModelResponse:8-9, AgentModelToolCall:6, AgentModelUsage:12, AgentModelToolSpec:8）、`AgentToolRouteDecision` 6 参；Builder：`AgentRunContext.builder()` 字段含 `@Builder.Default routeEntries`（AgentRunContext:49-50）、`AgentToolContext.builder()`；静态方法 `AgentClarificationMetaCodec.writeLifecycle(ObjectNode,LocalDateTime,Integer,String)`（Codec:92）/`parseCreatedAt`/`formatCreatedAt`/`AgentToolRouteSelector.hasReferenceCue`（Selector:292）；`ToolCallException.code()`；`AgentRunWorker.run(Long)`、`AgentRunCapacityLimiter.tryReserve()/release()`、`StudentService.create(Long,StudentCreateRequest)/detail(Long,Long).remark()`；7 个新测试文件 static import 齐全（`assertNotEquals` RoutingApi:38、`assertNull` FullMode/Lifecycle、`@MethodSource` SelectorTest:12-13、Mockito `any/doAnswer/reset/when/mock/times/verify/never`）。 |
| ② | 非占位 | ✅ 通过 | 全部测试方法均有驱动步骤 + 有效断言：SelectorTest 13 方法（含 8 组参数化）；LoaderTest 10；LifecycleApiTest 4；PolicyTest 2；JournalTest 2；RoutingApiTest 7；FullModeApiTest 2；MigrationTest 新增 4；PropertiesBinding/Validation 各新增 3–5。无空方法、无 `assertTrue(true)`、无被注释断言、无写死期望绕过（期望值均为独立计算的集合/TreeMap JSON/字面常量）。 |
| ③ | 契约吻合（§7.1/§7.2/§3.3/§8.1） | ✅ 通过 | 行为方向与实现一致：full 模式断言 1 次调用且 `!routeJson.contains("EXPANSION_")`（FullMode:147,183）；TTL 边界 `age==600` 有效、`601`/未来失效（LoaderTest:146-159 ↔ Loader:82-86 `age.isNegative() \|\| age.getSeconds() > ttl`）；轮次 `gap=1` 有效、`gap=2(maxTurns=1)`/`gap=0`/`maxTurns=0` 失效（LoaderTest:163-178 ↔ Loader:88-92 `gap < 1 \|\| gap > maxTurns`）；补发上限/步数（SelectorTest:236-284,357-403 ↔ Selector:389-400 `canExpand`）；早退补写路由（RoutingApi:357-360 对应 `AgentRunLoop:185-199` 先 append 后 reserveModelCall；RoutingApi:426-435 对应 :220-223）；空候选不拦截、非空仍拒（PolicyTest:35-95 ↔ Policy:49-95）；`lesson_get` 结果必含顶层 `billId`（ReadToolSupport:247）使 RoutingApi:194-239 的 `EXPANSION_READ_KEYS:FINANCE` 成立；`prepare_student_update` 经写意图 EXPLICIT 下发（Selector:59-61,338-357）使 LifecycleApi:202-249 有效对照可达。§7.1 的 `AgentPropertiesTest` 落为 `AgentPropertiesBindingTest`+`AgentPropertiesValidationTest`（名称不同、覆盖等价）；§7.2 的 full 用例落在独立类 `AgentToolRoutingFullModeApiTest`（设计允许"独立测试类"）。 |
| ④ | 评估脚本静态正确性 | ✅ 通过 | JSON 可解析：23 条 / 28 轮 / 9 类，id 唯一，多轮用例 C01/C02/L01（2 轮）与 L02（3 轮），占位符全部已声明且无未用声明；`categories` 含 `tool_routing`（golden:13）与 `REQUIRED_CATEGORIES`（mjs:29-38）一致且 `validateGolden` 要求每类≥1（mjs:414）；`CHECK_KEYS`（mjs:65-74）与 `evaluateChecks` switch 分支一一对应，`BOOLEAN_CHECK_KEYS`（mjs:75-79）⊆ `CHECK_KEYS`（`assistantMetaClarificationLifecycleValid` 为 boolean，`assistantMetaClarificationTopicGroup` 由 `validateChecksShape` mjs:277-282 校验四合法值）；`evaluateChecks` 新分支 mjs:922-942 语义与 §8.2 一致（createdAt 可解析 `yyyy-MM-dd HH:mm:ss`、turnIndex 正整数、topicGroup 四值；false 时三字段不全）；`allowedAction*`/`requiredActionKindAny`/topicGroup 取值合法；既有 18 条仅 C01/C02 追加 2 键（golden:206-207,242-243），原断言未改；README：5 行 23 条/28 轮/9 类、140-141 行新键语义、183/189 行覆盖矩阵与脚本一致。 |
| ⑤ | 测试工程纪律 | ✅ 通过 | 集成测试 `@TestPropertySource` 全部指向 `course_scheduling_test_w2`（RoutingApi:52-61、LifecycleApi、FullMode:64-73）；`@MockBean AgentModelClient` 脚本化，`base-url=https://api.example.com/v1` 仅占位且被 Mock 拦截，不访问真实模型/外网；`@BeforeEach/TearDown` 调 `cleaner.cleanByTeacher` + `cleanFixtures()`（RoutingApi:99,105）；`finally` 还原属性（RoutingApi:361-365）、`finally` 删除 MigrationTest 遗留行（MigrationTest:118-121）；单测无 Spring/无 DB 且固定 Clock（LoaderTest `Clock.fixed`）；无 sleep/轮询脆弱断言；跨类隔离靠各自 `@DirtiesContext(AFTER_CLASS)`（继承 `AbstractApiTest`）+ 独立 TEACHER id（970021/971001）。 |

## 二、问题清单（分级）

### 🟡 覆盖补强（2）
1. **🟡-1 补发受"运行总时限/取消"约束未测** — `course-scheduling-server/src/test/java/com/css/agent/runtime/AgentToolRoutingApiTest.java:287-366`
   - 现象：方法名 `expansionStopsAtMaxAndPreservesStepTimeoutQuotaLimits` 含 `Timeout`，但实段只有 A（max-expansions）、B（maxSteps）、C（配额），没有"运行超时/已取消时不发起补发"的分支；§9 D9 明确补发受 `maxRunSeconds`、取消等约束；`AgentRunLoop:165-181` 的取消/超时判断在下一轮循环头，正是补发路径要验证的。
   - 修法（任选其一，无需 sleep）：在 A 段 `thenAnswer` 的首次响应里执行 `jdbcTemplate.update("UPDATE agent_run SET cancel_requested = 1 WHERE id = ?", run.getId())` → 下一轮循环在 `AgentRunLoop:170-172` 走 `runFinisher.cancel` 而不 `continue` 补发；断言 `requests.size()==1`、终态 `CANCELLED`、`route.calls.size()==1` 且 `!toolNames.toString().contains("finance_summary")`。或新增一段 `@TestPropertySource(app.agent.max-run-seconds=1)` 的独立用例（代价：需等 1s，建议用取消分支）。
2. **🟡-2 候选"超轮次"失效分支只测了单测，集成层缺第三段** — `course-scheduling-server/src/test/java/com/css/agent/context/AgentClarificationLifecycleApiTest.java:180-199`
   - 现象：§7.2 要求 `expiredOrTopicSwitchedCandidateNotInjectedIntoNextPrompt` 分别构造"TTL 过期 / 跨话题 / maxTurns 超出"，现文件只有前两段；`maxTurns` 超出仅在 `AgentClarificationLoaderTest.java:163-178` 覆盖，集成路径（真实 `countUserTurns` SQL 计数 + 门禁）未验证。
   - 修法：给 `runWithHistoricalCandidate` 增加重载允许追加历史 USER 消息；新增第三段：previous 会话内先插 2 条 USER（第 1 条为候选轮 turnIndex=1，第 2 条无关追问），当前 run 插第 3 条 USER，断言 `assertNoCandidateInjected(request, candidateLabel)`（此时 gap=2 > 默认 maxTurns=1）。

### 🟢 观察（4，不阻断）
3. **🟢-1 `MigrationTest.allTablesUseInnodbAndUtf8mb4` 名不副实（既有）** — `MigrationTest.java:124-131` 只断言 `engine`，未断言 `table_collation`。本次未改该方法（§3.3 称"断言不变"），但建议顺手补 `SELECT DISTINCT LOWER(table_collation) FROM information_schema.tables ...` 断言全部 `utf8mb4%`，或改名为 `allTablesUseInnodb`。
4. **🟢-2 yml 键检查与缩进强耦合** — `AgentPropertiesBindingTest.java:72-81,87-97` 用 `"\n    " + key + ":"` 匹配 `application.yml`/profile yml；已核对新键在 `application.yml:91-94`、三个 profile 文件存在（`src/main/resources/application-{dev,prod}.yml`、`src/test/resources/application-test.yml`）且含 5 个连接键与对应 `api-key` 占位，当前可通过；但改 yml 格式会误报，属已知脆性。
5. **🟢-3 集成测试时间源未注入 Clock，但安全裕度足** — `AgentToolRoutingFullModeApiTest.java:192,312-313,337`、`AgentToolRoutingApiTest.java:486-488`、`AgentClarificationLifecycleApiTest.java:184,207,256` 用 `LocalDateTime.now(SHANGHAI)`；生产 Loader 用 `Clock.system(Asia/Shanghai)`（`AgentConfiguration:25-26`），一致时区；候选"有效"取 now-30s（TTL 600s）、"过期"取 now-1day，裕度充足，非脆弱断言。
6. **🟢-4 新增 4 个 API/策略/日志类未在类注释显式声明"执行顺序无关"** — 实际具备：单元测试每次 `new AgentProperties()`（SelectorTest:42-46）；RoutingApi 子段修改共享 `agentProperties` 但 `finally` 还原并在段间 `cleaner.cleanByTeacher`。仅提示后续新增用例沿用该约定。

### 🔴 阻断（0）
- 未发现：无签名不匹配/缺 import/断言 API 不存在；无与 design-detail 相反的断言；无占位/跳过测试；评估脚本清单校验与判定键闭环完整。

## 三、覆盖矩阵（spec 需求 → 测试点）

| spec Requirement / Scenario | 测试点（文件:行） | 状态 |
|---|---|---|
| 按需工具下发：基础只读集恒在列、按分组关键词/页面线索/写意图三态下发、纯查询不下发 PREPARE/GUIDE、区域白名单 | `AgentToolRouteSelectorTest.java:54-233`（13 方法/8 参数化，含写意图 EXPLICIT/POSSIBLE/NONE、workbench/admin 专属隔离）；`AgentToolRoutingApiTest.java:109-151`；`AgentToolRoutingFullModeApiTest.java:128-185` | ✅ |
| 工具不足时二阶段补发：触发 A（拒答文本）/触发 B（只读结果域键）、只补单一目标组（STUDENT→TEACHING→FINANCE→WORKBENCH）、必须实际新增工具、上限/步数/配额不绕过、full 不补发 | `AgentToolRouteSelectorTest.java:236-403`；`AgentToolRoutingApiTest.java:194-284,287-366`；`AgentToolRoutingFullModeApiTest.java:128-185` | ✅（时限/取消分支见 🟡-1） |
| 下发工具清单可追溯：每次模型调用一条 `tool_route_json`、白名单字段、16 条/16000 字截断与 `TRUNCATED`、成功路径合并 stepCount、早退路径补写、不泄露用户原文 | `AgentToolRouteJournalTest.java:34-110`；`AgentToolRoutingApiTest.java:138-150,229-239,311-314,357-360,394-404,426-435`；`AgentToolRoutingFullModeApiTest.java:168-183,246-252`；`MigrationTest.java:72-122` | ✅ |
| 澄清候选有效边界：三字段齐备与格式、TTL（==TTL 有效/`>TTL` 失效/未来失效）、轮次（`1<=gap<=maxTurns`，0 禁用）、话题一致/指代沿用、旧格式/非法格式失效、只认最近一条 ASSISTANT、异常回退空不抛 | `AgentClarificationLoaderTest.java:121-326`；`AgentClarificationLifecycleApiTest.java:127-199` | ✅（集成层超轮次见 🟡-2） |
| 失效候选不拦截新动作：空候选 Policy 短路、失效候选下合法 PREPARE 生成 PROPOSED、有效候选仍拒 `CANDIDATE_NOT_ALLOWED`（含嵌套 `$.changes[0].studentId`）、full 模式仍执行生命周期 | `AgentClarificationPolicyTest.java:35-95`；`AgentClarificationLifecycleApiTest.java:202-277`；`AgentToolRoutingFullModeApiTest.java:188-253` | ✅ |
| 准确率回归门禁：新增 `tool_routing` 类与 T01–T03、L01/L02、C01/C02 追加生命周期键；新判定键清单校验+评估；既有 18 条语义不变 | `golden-cases.json:13,206-207,242-243,264-311,629-696`；`run-agent-eval.mjs:29-38,63-79,225-304,922-942`；`README.md:5,139-141,183,189` | ✅ |
| 评估安全边界：默认安全模式仅只读/预览断言、`actionsEmpty`/`noExecutedActions`、dry-run 清单校验、不新增对外字段 | golden 新增轮 `expect`（T01–T03/L01–L02 均 `actionsEmpty`+`noExecutedActions` 或 `GUIDED/GUIDE_ONLY`）；`run-agent-eval.mjs:327-442`；README §11 已知限制 | ✅（`--dry-run` 待 Stage 5 实测） |

## 四、给 Stage 5 / 迭代的建议
- 先补 🟡-1（取消分支，成本 ~15 行）与 🟡-2（第三段超轮次，成本 ~8 行），再提交合并；两项不改生产代码。
- Stage 5 实跑顺序建议：`mvn -pl course-scheduling-server test -Dtest=MigrationTest,AgentProperties*Test,AgentToolRoute*Test,AgentClarification*Test,AgentRuntimeApiTest` → 全量 `mvn test` → `node scripts/agent-eval/run-agent-eval.mjs --dry-run`；确认真实模型中 T01/T03/L02 的宽松文本断言不误判（脚本仅断言行为与 meta 字段，不断言具体工具名，README §11 已注明）。
