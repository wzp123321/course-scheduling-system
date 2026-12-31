# waves — new-teacher-onboarding（轻量接力）

> 任务编号引用 `openspec/changes/new-teacher-onboarding/tasks.md`，不复制正文。

## Wave 1（3 路并行，写作用域互不重叠）

| 路 | 任务 | 写作用域 | 依赖 |
|---|---|---|---|
| A 后端 | 1.1 / 1.2 / 1.3 / 1.4 / 1.5 | `course-scheduling-server/**`、`docs/design/schema.sql`、`docs/design/api-contract.md` | 契约已冻结（`design.md` D1/D2 路径与方法已定） |
| B Web | 2.1 / 2.2 / 2.3 / 2.4 / 2.5 | `course-scheduling-web/**` | 同上，接口路径按 `design.md` D1/D2 冻结 |
| C 小程序 | 3.1 / 3.2 / 3.3 | `course-scheduling-miniapp/**` | 同上 |

## Wave 2（1 路，只读）

| 路 | 内容 | 输出 |
|---|---|---|
| D 集成审计 | 后端路由 × Web api × 小程序 api × api-contract 三方静态比对 + 四类字段类型核对；替代卡点③ | `.sdd/new-teacher-onboarding/integration-audit.md` |

## Wave 3

- 4.1：编排层核对 `openspec validate --strict` 与各路测试证据，回写 tasks，进入卡点④提交门。
