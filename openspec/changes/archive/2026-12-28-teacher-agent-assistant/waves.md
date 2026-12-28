# teacher-agent-assistant 波次排程

> 模式：完整接力（用户 2026-12-23 原选“轻量接力”，因新增 6 张表/DDL 且跨前后端，按 sdd-orchestrator §12.5 升级）
> 任务正文真源：`openspec/changes/teacher-agent-assistant/tasks.md`；任务完成度以 OpenSpec tasks 勾选与 `openspec status` 为准。
> 详设：`design-detail.md` 第 1–9 章（后端）、第 10 章（前端）；独立 DDL：`ddl/agent-assistant.sql`（已获用户单独确认）。
> 阶段：卡点②（详设 + DDL）已于 2026-12-23 通过（questions.md Q15/Q16）。

## W1：基础 + 并行独立线

| 泳道 | 任务 | 写作用域 | 依赖 |
|---|---|---|---|
| B1 后端基础 | 1.1、1.2、1.3、1.4、1.5 | V3 迁移；`agent` 的 `config / entity / mapper / dto` 基础与 builder；`common` 的 TraceContext/OperationLog/OperationLogger；`ErrorCode` 新增常量；`docs/design/backend-design.md` | 无（必须先落盘，供 W2） |
| F1 前端 | 5.3、5.4、5.5、5.6、5.7、5.8 | `course-scheduling-web/src` 的 `api/agent.ts`、`types/agent.ts`、`utils/agent.ts`、`stores/agent*.ts`、`components/agent/*`、两布局接入、业务页 context/intent、相关前端测试与 README/前端设计文档 | 契约已冻结（design-detail 第 6、10 章） |
| C1 业务并发 | 4.10 | 现有写 Service（Bill/Lesson/LessonState/Schedule/Billing/Student/Slot 等）的条件更新/行锁、共享 `common` 锁工具、并发回归测试 | 可独立于 agent 运行循环；先于 W2 行动作确认执行落盘 |

说明：B1 与 C1 都可能改 `common`，但文件范围不重叠（C1 不创建 TraceContext；B1 不创建 TeacherWriteLock）。W1 两个后端泳道只跑编译，不并行跑 `mvn test`（测试由编排者统一跑/由复验泳道跑）。

## W2：后端核心（契约已冻结）

| 泳道 | 任务 | 写作用域 | 依赖 |
|---|---|---|---|
| R1 运行与模型 | 2.1–2.8、5.1、5.2 | `agent/model`、`agent/runtime`、`agent/service`、`agent/controller`、`agent/config` 运行时部分、`resources/agent`、SSE/Nginx 配置、相关测试 | W1 基础；与 T1/A1 通过详设接口对接 |
| T1 工具与读取 | 3.1–3.5 | `agent/tool`、`agent/policy`、`agent/context` 与只读工具测试 | W1 基础；需要 A1 的 action 创建接口时按详设调用 |
| A1 动作与执行 | 4.1–4.9 | `agent/action`、排课/课次共享计算抽取、业务写适配、动作集成测试 | W1 基础与 C1 并发保护；4.8 引导也在本泳道（或作为 T1 只读引导的接口协作） |

W2 三路并行时不得互相修改对方写作用域；接口签名以 `design-detail.md` 为准。跨路编译报缺类/签名不一致由 W3 集成泳道修复，不由某一路越界大改。

## W3：集成、验证与收尾

| 泳道 | 任务 | 写作用域 | 依赖 |
|---|---|---|---|
| I1 后端集成与测试 | 6.1、6.2、6.3（后端部分）、6.4–6.6；补齐 W2 编译/测试缺口 | 后端 `agent` / 既有业务测试、文档与 `.sdd/self-test-report.md` | W2 全部完成 |
| I2 前端集成与浏览器实测 | 5.3–5.8 的复验、6.2/6.3 前端场景、6.4–6.6 前端部分 | 前端测试/文档；浏览器取证存档 | F1 完成、R1 API 可用 |

## 进入实现波的闸门

- 卡点②已过（Q15/Q16）。
- `questions.md` 无未闭环开放问题；新发现由编排者补账，不阻塞无关泳道。
- 每路先读 `design-detail.md` 的相关章节与任务对应输入；工作区为亿赛通加密，Java/MD 明文用 `git show HEAD:<path>`，新建/修改用 apply_patch/write，写完用 read 工具核对。

## 卡点与收尾

- W1/W2 完成后各做一次只读交叉评审（存在性/非占位/契约吻合/运行时事实）。
- 卡点③交叉评审、集成审计（后端路由 × 前端 api × 契约）、真实构建、浏览器实测、卡点④提交门不得省略；只读评审以实际文件/diff、退出码、截图取证为准。
