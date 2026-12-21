# SDD 编排接入说明（DSH / Agent Teams）

> 本文件记录：WorkBuddy 的 `sdd-orchestrator`（SYNERGOI 多智能体协同开发编排器）如何在本仓库、在 DeepSeek Harness 中落地。
> 来源 skill：`C:\Users\wanzh\.workbuddy\skills\sdd-orchestrator\SKILL.md`（WorkBuddy 用户级 skill）。
> 已完整安装到 `C:\Users\wanzh\.dsh\skills\sdd-orchestrator`：DSH 输入框输入 `/` 可选 `sdd-orchestrator`，或直接发送含 `/sdd-orchestrator` 的消息；模型侧也可用 `skill` 工具加载。本文件记录 DSH 下的工具适配规则。

## 1. 运行模式与进度真源

- 模式：**接力模式**（OpenSpec change `course-core-design` 已确认，设计/契约/任务/waves 均为已确认输入）。
- 进度只认两处，不写 `.sdd/state.json`：
  1. `openspec status --change course-core-design --json` 与 `openspec instructions apply --change course-core-design --json`（任务勾选状态）；
  2. `.sdd/course-core-design/questions.md`（问题/决策账本，全程唯一事实源）+ 落盘产物存在性。
- 产物锚点：`openspec/changes/course-core-design/{proposal,design,tasks,waves}.md`、`specs/*/spec.md`、`docs/design/{api-contract,backend-design,frontend-design}.md`、`docs/design/schema.sql`、`.workbuddy/memory/`。

## 2. 编排协议（铁律）

- 编排者（Lead）只做路由、派活、收产物、判卡点：**不读实现代码、不写代码、不跑测试**；仅允许 Grep 定位锚点与抽查关键端点。
- 子任务一律 **fresh context**，只回收 ≤30 行 summary；产物落盘、按路径交接。
- 派活契约七段（缺一不派）：角色 / 目标 / 输入产物（绝对路径 + 方法名级锚点）/ 输出产物 / 约束 / 边界 / 返回格式。
- 同波无依赖任务**同一条消息并发派出**；依赖任务按序。每波记录并行结构与各泳道状态。
- 卡点必须人工确认，不得代拍板；卡点提示单独成条，开头固定 `【待你审核 · 卡点N】`，含阶段/待确认项/证据路径/回复方式。
- 卡点③ 每波交叉评审四项：存在性、非占位、契约吻合、运行时事实可证；不通过返工 ≤2 轮，第 3 轮人工介入。
- 卡点④ 提交门：变更清单 → 用户确认提交方式 → 按规范 commit；push/MR 单独再确认。
- 不确定就标「待确认」并问人，绝不编造；问题先查 `questions.md`，新问题按 Qn 回写，同一问题不问第二次。

## 3. DSH 工具映射

| WorkBuddy 侧 | DSH 侧 |
|---|---|
| Agent 工具（子智能体） | `spawn_teammate` / `subagent`（fresh context；Agent Teams 最多 8 并发，本项目最大 5 路） |
| AskUserQuestion | `ask_user_question` |
| 文件读写/检索 | 共享工作区 + `read` / `write` / `edit` / `grep` / `glob` |
| openspec CLI | 已可用（`D:\application\nodejs\openspec.ps1`） |
| conversation_search | 不可用，改以 `.workbuddy/memory/` + `.sdd/` 落盘记录 + openspec 状态替代 |

## 4. 当前断点（2026-12-21 核对）

- W0–W4 代码已落盘（排课后端 `schedule/`、前端 6.10/7.2/7.4 的最后写入时间 18:30–18:40）。
- `tasks.md` 39 条任务全部未勾选（按约定应由编排者在验收通过后统一回写）。
- 测试目录中未找到 `schedule` 包测试（6.1–6.3 要求单测）；无 W4 交叉评审记录；`.sdd/known-patterns.md` 尚未创建。
- 结论：断点在 **W4 编码完成、验收之前**，W5 未开始。

## 5. 下次启动顺序（待用户指令后执行）

1. **W4 补验**：补 6.1–6.3 后端单测；派只读子智能体按四项检查做 W4 交叉评审；收口 W1–W3 评审遗留（`questions.md` 所列 P1/P2）；回写 `tasks.md` 勾选与 `questions.md`。
2. **W5 集成交付**：集成审计（后端路由 × 前端 api 调用 × 契约，含字段标量类型逐项核对，0 阻断）→ 真实构建门（`mvn test` / `mvn package` / `pnpm build` / `pnpm test` 退出码）→ 浏览器实测（6.10 / 7.1 / 7.4 / 8.3 取证）→ 8.1–8.4 → 卡点④。
3. 卡点② 已在 2026-12-21 通过；接力模式下卡点①视为已过；卡点③、④按上表执行。
