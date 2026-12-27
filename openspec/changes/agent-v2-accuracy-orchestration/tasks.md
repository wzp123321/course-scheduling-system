# Tasks

## 1. 配置与迁移

- [x] 1.1 新增 Flyway `V4__agent_tool_route.sql`，给 `agent_run` 增加可空 `tool_route_json` 列（无新增查询需求，不建索引）；运行 `mvn -B test` 确认迁移测试通过且旧运行该列为 `null`
- [x] 1.2 在 `AgentProperties` 与 `.env.example` 增加 `APP_AGENT_TOOL_ROUTING_MODE`、`APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS`、`APP_AGENT_CLARIFICATION_TTL_SECONDS`、`APP_AGENT_CLARIFICATION_MAX_TURNS` 及默认值；运行属性校验测试并确认 `docs/agent-deploy.md` 同步说明

## 2. 工具按需下发

- [x] 2.1 实现基于 `AgentArea`、`AgentPageContext`、用户消息与 `AgentToolGroup` 的确定性工具选择器，输出基础只读集+分组扩展+写意图门控；用表驱动单测覆盖管理后台/工作台典型查询与写意图，断言下发集合属于区域白名单
- [x] 2.2 将选择器接入 `AgentRunLoop.buildTools`，实现二阶段补发并记录每次调用的工具清单与路由阶段到 `agent_run.tool_route_json`；用脚本化假模型验证跨模块补发、补发次数上限、步数/时限/配额不变，以及伪造未下发工具名被拒
- [x] 2.3 验证 `APP_AGENT_TOOL_ROUTING_MODE=full` 与 v1 全量下发等价，纯查询不下发写工具且既有动作预览/确认/幂等与 SSE 事件不变；补充后端集成测试并通过

## 3. 澄清候选生命周期

- [x] 3.1 扩展 `agent_message.meta_json.clarification` 写入 `createdAt`、`turnIndex`、`topicGroup`（无 DDL 变更），并在 `AgentClarificationLoader` 按有效期、轮次与话题冲突判定失效；用单测覆盖下一轮有效、跨话题失效、超轮次/超期失效与历史 `meta_json` 保留
- [x] 3.2 验证候选失效后 `AgentClarificationPolicy` 不再约束写工具引用，合法对象按归属与业务规则生成预览/引导卡；补充后端集成测试并通过

## 4. 准确率评估与质量闭环

- [x] 4.1 扩展 `scripts/agent-eval/golden-cases.json` 与判定项，覆盖工具路由（纯查询不下发写工具/跨模块补发）与候选生命周期（跨话题失效后无候选办理）；运行 `node scripts/agent-eval/run-agent-eval.mjs --dry-run` 通过
- [ ] 4.2 在隔离环境用真实模型实跑 `teacher-agent-assistant` 6.3 金标评估，归档模型名、`promptVersion`、`toolSchemaVersion`、用量、通过率、跳过项与脱敏失败样例；同步更新任务 6.3 勾选状态与 `scripts/agent-eval/README.md` 中的已知限制
- [x] 4.3 完成 `agent-streaming-output` 4.1 后端 `mvn test` 与前端 `pnpm test` 全量回归，记录实际结果并勾选该任务

## 5. 集成验证与发布

- [x] 5.1 运行后端 `mvn -B test`、`mvn -B package` 与前端 `pnpm test`、`pnpm build`，确认无回归
- [ ] 5.2 按 `full` → `selective` 顺序部署后端制品并验证 `APP_AGENT_TOOL_ROUTING_MODE` 切换可恢复 v1 行为；确认 SSE 事件与前端交互无需改动，记录发布与回滚步骤
