# STATUS（2026-12-23 17:20）

Change：teacher-agent-assistant　档位：重（完整接力，用户确认设计与 DDL 后进入实现）
进度：**41/42**，以 `openspec/changes/teacher-agent-assistant/tasks.md` 为准；唯一未勾选 **6.3**。
- 6.3：真实模型评估清单与脚本已交付到 `scripts/agent-eval/`，`--dry-run` 校验通过；但当前**没有真实模型 API Key**，未执行真实模型评估，也没有模型通过率/真实失败样例结论，因此如实保持未勾选。

## 已完成
- 后端：V3 迁移、助手配置/白名单、运行循环、模型适配器、只读工具 26 个、动作 14 个可执行 + 13 个引导、确认/取消/过期/恢复/保留期、SSE 与 Nginx 配置。
- 前端：共享助手入口与抽屉、上下文、历史、进度、动作卡/引导卡、确认与重试/STALE/过期/取消状态、所有页面上下文/引导接入。
- 并发与正确性：教师写锁/行锁扩展至既有业务写；共享学生行锁在动作 recompute 前获取；确认锁内取时；金额/影响摘要重算；幂等确认。
- 交叉评审发现的问题已处理：共享学生 TOCTOU、锁定时间、COMPLETED 伪折价、账单重算月份、动作结果 occupant 字段、`intent=slots` 清理、空会话示例。

## 本轮实际验证（2026-12-23）
- 后端最终全量：`mvn -q -B package "-DargLine=-javaagent:...byte-buddy-agent-1.15.11.jar"` → exit 0，**379 tests / 65 files / 0 failures / 0 errors / 0 skipped**；产出 `course-scheduling-server/target/course-scheduling-server-1.0.0.jar`。另外在补最终验收用例前跑过全量 test（372 tests）也 exit 0。
- 前端标准命令：`pnpm test` → **46 files / 394 tests** 全通过，exit 0；`pnpm build`（将 TMP/TEMP 指向项目内 `.build-tmp`，绕开 esbuild 清理系统临时目录的 Access is denied）→ exit 0，1878 modules transformed；无 TS 错误；仅既有 chunk 体积提示。
- 真实浏览器冒烟：临时 MySQL 库 + 本地后端 8080 + Vite 前端 19399 + 仅本地回环假模型 8099；Playwright 1.66.1 + 本机 Edge headless，真实登录态进入 `/admin/students`，打开“教师助手”，发送中文问题并显示回复；运行 COMPLETED、assistant 消息落库、0 个动作；`pageErrors=[]`、`consoleErrors=[]`。证据截图在忽略目录 `course-scheduling-web/.build-tmp/e2e-agent/browser-smoke.png`。该冒烟只覆盖一条纯文本对话，不等于所有页面/动作卡的浏览器回归，也**不是真实模型评估**。
- 真实链路集成测试：`AgentRealChainEndToEndTest` 使用假模型脚本 tool_call，真实 JWT/运行循环/工具执行/动作创建/确认服务/业务账单收款；确认前不写、确认后仅 1 条 `operation_log` 且 `trace_id` 对齐、重复确认幂等。全部通过。
- 安全/隐私：强密钥模式扫描仅命中 8 处明显测试占位常量（带 `test/fake` 命名），业务源码、配置、新增脚本与 `dist` 无命中；`.env.example` 只有空占位；`AgentPropertiesValidationTest`、`AgentEgressPolicyTest`、`OpenAiCompatibleAgentModelClientTest`、`AgentResilientModelClientTest`、`AgentReadToolIntegrationTest` 覆盖脱敏/白名单/异常不回显/普通查询最小字段。
- 保留期审计：`AgentRuntimeApiTest` 的保留期用例已补充 `operation_log` 与 `agent_action` 经 `trace_id` 的关联断言；定向运行通过，并包含在最终全量中。

## 交付状态与限制
- 独立交叉评审（契约/后端）无遗留阻断项；剩余非阻断：契约评审提到的 create 幂等 `conversationId` 空值通配假设、部分浏览器交互集成覆盖不足、无头假模型冒烟不能替代真实模型评估。
- 真实模型评估仍需：配置隔离环境密钥/网络 → 填 `scripts/agent-eval/fixtures.local.json` → `node scripts/agent-eval/run-agent-eval.mjs`；结果报告不提交密钥。
- 未提交、未推送；暂存区已清空；`.sdd/tmp-w1/` 临时补丁已删除。最终提交门待用户决定。
- 完整证据见 `.sdd/self-test-report.md`。
