-- ============================================================================
-- agent-v2-accuracy-orchestration · V4 增量迁移（对应 design.md D2 与详设 design-detail.md §3）
-- 依据：openspec/changes/agent-v2-accuracy-orchestration/design-detail.md §3.1 列定义、§3.2 写入时机、
--       §9 D2/D3/D17/D18；DDL 草案 openspec/changes/agent-v2-accuracy-orchestration/ddl/agent-tool-route.sql。
-- 兼容 MySQL 5.7 / 8.0：沿用 V1/V3 的 InnoDB、utf8mb4、utf8mb4_unicode_ci；不建物理外键。
-- 仅给既有 agent_run 增加 1 个可空列：不改既有列、不改写/不删除任何既有数据。
-- 旧运行（V4 之前）该列保持 NULL；旧版本应用不读取该列，结构向后兼容。
--
-- 类型说明：design.md D2 指定该列为可空 TEXT，故采用 TEXT（64KB）；应用层 JSON 上限
--          16000 字符（详设 §3.2），远小于 TEXT 上限。V3 的 JSON 列统一用 LONGTEXT，
--          本列因 D2 明确指定 TEXT 而例外，应用层读写方式与 LONGTEXT 完全一致。
-- 索引说明：不新增索引。该列只随 agent_run 主键查询/复核（运行详情、评估归档）读取，
--          不参与任何 WHERE / ORDER BY / JOIN 过滤条件；TEXT 列也无法直接建普通索引，
--          加前缀索引无查询收益，故按 tasks 1.1「如无查询需要则不加」处理。
-- 保留期：tool_route_json 只存工具名、分组、阶段与原因码，不含模型输入原文或敏感字段，
--          保留期清理（AgentRetentionJob）不清空该列（详设 §9 D17）。
--
-- 回滚注意：
--   1) 应用回滚到 v1 代码即可：旧代码忽略该列，可空列不影响任何旧读写路径，无需删列。
--   2) 线上异常优先用配置回退：APP_AGENT_TOOL_ROUTING_MODE=full 或 APP_AGENT_ENABLED=false，
--      不删列、不改数据；已生成的动作与业务数据不受影响。
--   3) 如确需物理删除列，只能人工执行（Flyway 已执行版本不可重跑）：
--        ALTER TABLE `agent_run` DROP COLUMN `tool_route_json`;
--      并同步处理 flyway_schema_history/V5 变更；删除后已写入的路由审计不可恢复。
--   4) 本文件一经发布不得再修改（Flyway checksum 不可变）；后续调整另起 V5+。
-- ============================================================================

ALTER TABLE `agent_run`
  ADD COLUMN `tool_route_json` TEXT NULL DEFAULT NULL COMMENT '模型调用实际下发的工具路由记录 JSON（累计）：{"version":1,"calls":[{"step":1,"stage":"INITIAL|EXPANSION_1|EXPANSION_2|FULL|EXPLAIN_ONLY","mode":"selective|full","groups":["STUDENT"],"toolNames":["student_search"],"reason":"..."}]}；单 run 上限 16KB，仅工具名/分组/阶段/原因码，不含模型输入原文或敏感字段；旧运行为 NULL；保留期不清空'
  AFTER `context_json`;
