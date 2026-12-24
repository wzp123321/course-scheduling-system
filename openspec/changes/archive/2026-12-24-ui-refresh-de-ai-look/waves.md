# ui-refresh-de-ai-look 波次排程

> 模式：完整接力（OpenSpec 产物已确认；卡点①视为已过，卡点② 2026-12-24 通过，见 `questions.md` Q5/Q6/Q7）
> 任务正文真源：`openspec/changes/ui-refresh-de-ai-look/tasks.md`；完成度回写该文件勾选，以 `openspec status` 为准。
> 详设：`openspec/changes/ui-refresh-de-ai-look/design-detail.md` §1–§8；决策编号 `design.md` D1–D7。
> 范围：只改 `course-scheduling-web`（Vue 3 + TS + Vite + Element Plus 2.14.10）；无后端、无接口、无 DDL。

## W0：依赖与基线（1 路串行，编排者执行）

| 任务 | 内容 | 依赖 |
|---|---|---|
| 1.3 | 改动前 `pnpm typecheck` / `pnpm test` 基线（46 files / 394 tests 量级） | 无（必须在任何改动前跑） |
| 1.1 | `pnpm add vue-element-plus-x@^2.0.3`（`--registry=https://registry.npmjs.org/` 绕内网 403），只动 `pnpm-lock.yaml`，`package-lock.json` 不动 | 1.3 完成 |
| 1.2 | 核对 `node_modules/vue-element-plus-x/types` 的 `BubbleList` / `XSender` props/events/slots 与详设 §2.1 一致 | 1.1 完成 |

说明：W0 是环境与基线，不是产品代码改动，故由编排者直接执行并留输出；本波 1 路串行，因 1.1 依赖 1.3 的基线快照。

## W1：实现（3 路并行，写作用域互不重叠）

| 泳道 | 任务 | 写作用域 | 依赖 |
|---|---|---|---|
| S1 样式值源 | 2.1、2.2（2.3 由编排者执行：加密 `.md` 需明文通道整篇重写） | `course-scheduling-web/src/styles/variables.css`、`element.css`、`layout.css`；`docs/design/frontend-design.md` §1.8 | 详设 §3；无代码依赖 |
| S2 工作台 | 3.1、3.2、3.3 | `course-scheduling-web/src/views/workbench/WorkbenchView.vue`、`views/workbench/components/{TodoPanel,TodayLessonsPanel}.vue`、`views/workbench/__tests__/*` | 详设 §4；无代码依赖 |
| S3 助手 | 4.1–4.5 | `course-scheduling-web/src/components/agent/*`（含删除 `AgentEntry.vue`）与 `components/agent/__tests__/*` | 详设 §5；需 W0 的 1.2 核对结论 |

交接约定：S1 删除 `--css-color-*` 颜色 token 并在 `:root` 覆盖 `--el-color-{success,warning,danger}`；S2/S3 直接按详设 §3.3 映射表写 `var(--el-*)`，不引用 `--css-color-*`。三路不改同一文件；`layout.css` 的 `.el-table .agent-guided-lesson` 新规则归 S1，`WorkbenchView.vue` 的 `:deep(.agent-guided-lesson)` 删除归 S2，按详设 §3.5 / §4.4 对齐。

## W2：交叉评审（3 路并行，只读，卡点③）

| 泳道 | 评审对象 | 检查项 |
|---|---|---|
| R1 | S1 diff | 静态断言（hex / `!important` / `:deep`）、EP 变量名真实存在、与详设 §3 一致性、文档明文 |
| R2 | S2 diff | 模板/脚本改动与详设 §4 一致性、行为断言可执行、残留渐变/裸值/`<svg` |
| R3 | S3 diff | `BubbleList` / `XSender` API 用法与 §2.1 一致、滚动容器与高度约束、测试 stub 行为断言、残留渐变/裸值/`!important` |

评审者与实现者不同子智能体；不通过返工 ≤2 轮，第 3 轮人工介入。

## W3：集成验证与收尾（编排者执行 + 只读浏览器实测）

| 任务 | 内容 |
|---|---|
| 5.1 | `pnpm typecheck`、`pnpm test`、`pnpm build` 退出码 0；详设 §7 三条静态断言无输出 |
| 5.2 | 启动前端 + 后端（按 `.sdd/STATUS.md` 既有做法）真实浏览器实测：工作台指标区/失败态/快捷入口、助手抽屉打开/发送/流式/动作卡/关闭重开/加载更早消息、管理后台 8 列表页与排课网格无回归；截图取证对照 DESIGN.md 与反 AI 味清单 |
| 收尾 | 文档同步核对、记忆回写、`openspec status` 清账、卡点④ 提交门（commit / push 分开确认） |

## 闸门

- W0 基线全过才进 W1；`pnpm add` 后 `package-lock.json` 未被改动。
- W1 开发阶段子智能体不运行 typecheck / test / build，只做静态自检。
- W2 三路评审通过、无阻断才进 W3；W3 退出码与浏览器实测为准，不以自报为准。
