# 波次排程 · workbench-view-tabs

> 只引用 OpenSpec `tasks.md` 编号标波次与依赖，不改任务正文；完成度回写 `openspec/changes/workbench-view-tabs/tasks.md`。

| 波次 | 路数 | 写作用域 | 引用 tasks | 依赖 |
|---|---|---|---|---|
| Wave 1 | 3 路并行 | `WorkbenchView.vue` / `TodoPanel.vue` / 文档两处 | 1.1、1.2、1.3、2.1、2.2、3.1、3.2、4.1 | 无；详设已确认 |
| Wave 2 | 1 路串行 | `src/views/workbench/__tests__/` 新建两个 spec | 1.4、2.3、3.3 | Wave 1 实现落盘后确定断言 |

Wave 1 三路写作用域不重叠，同波并发；Wave 2 仅 1 路，因测试用例依赖 Wave 1 的实际实现与模板结构，按依赖串行。

全量验证（test / typecheck / build + 浏览器运行时实测 + 截图视觉验收）在 Stage 5 由编排层统一执行，开发波次不运行任何构建或测试命令。
