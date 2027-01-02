# Proposal

## Why

现存代码与已封版的前后端开发规范存在可核实偏差：后端 `common` 反向依赖业务包、agent 写事务缺 `rollbackFor`、DTO 输入约束不完整；前端组件内写裸十六进制色板与蓝紫渐变、用 `:deep()` / `!important` 覆写 Element Plus 外观、部分搜索框缺 `maxlength`。这些偏差破坏深浅主题联动、组件库外观一致性与分层依赖约束，在不改变业务行为的前提下应集中对齐。

## What Changes

- 后端解除 `common` 对 `com.css.auth.*` 的 4 处反向依赖，使 `common` 不 import 任何业务包。
- 后端 agent 包 8 处写事务补齐 `@Transactional(rollbackFor = Exception.class)`；只读与 `MANDATORY` 事务保持原样。
- 后端补齐 5 处 `@RequestBody` 的 `@Valid`，以及反馈类别、纠错原因、课后记录命令等文本字段的 `@Size` 约束；已有 Service 层 `keyword ≤ 20` 校验保持不变。
- 前端将组件内裸十六进制色值收敛到主题文件与 `--el-*` / 已定义的派生变量（`--css-*` / `--wbv-*`），移除蓝紫渐变与模板化视觉套路。
- 前端将 `:deep()` / `!important` 对 Element Plus 内部外观的覆写改为组件 props / slots / 主题变量；保留非 Element Plus 的选择器作用域样式。
- 前端补齐 7 处文本输入的 `maxlength`，其中搜索关键字与后端 20 字符上限对齐。

**BREAKING**：无。所有改动为内部实现与校验补齐，不改变既有接口的正常业务路径与成功响应结构。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

无。本变更不改任何用户可观察的系统行为或接口契约，仅对齐既有规范；`.openspec.yaml` 设 `skip_specs: true`。

## Impact

- 后端：`course-scheduling-server/src/main/java/com/css/` 下的 `common`（config / lock / security）、`agent`（runtime / service / controller）、`feedback`、`lesson`、`student` 包。
- 前端：`course-scheduling-web/src/` 下的 `layouts/WorkbenchLayout.vue`、`styles/`、`views/workbench/cockpit/`、`views/workbench/components/`、`views/admin/` 相关页面与 `components/lesson/` 弹窗。
- 规范依据：`docs/design/backend-design.md` §1.3、`docs/design/api-contract.md` §1.2/§1.4、`docs/design/frontend-ui-standards.md`、`openspec/specs/ui-theme-baseline/spec.md`、`openspec/specs/security-hardening/spec.md`、`AGENTS.md`。
- 约束：工作区已有未提交改动（安全、文件、token、部署等），实施时仅限本变更列出的问题点，不回滚、不格式化、不覆盖无关修改；每项改动只运行一次直接相关的测试。
