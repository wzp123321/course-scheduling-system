# 问题账本 · workbench-view-tabs

> 全程唯一问题账本。一个问题只允许问一次；已闭环项直接引用结论，不重问。

## 已闭环

| 编号 | 来源 | 问题 | 结论 |
|---|---|---|---|
| Q1 | sdd-orchestrator §3.1 | 有无可参考的既有功能 / 模块 | 现有工作台模块 `course-scheduling-web/src/views/workbench/`（WorkbenchView.vue 与四个面板组件）；不做全库相似性检索 |
| Q2 | sdd-orchestrator §3.1 | 改动量级预判 | 轻档（单模块前端视图重排，不新增接口 / 表 / 字段，核心改动 ≤3 处） |
| Q3 | sdd-orchestrator 入口仲裁 | 执行模式 | 标准接力（详设 → 波次并行 → 评审 → 集成审计 + 浏览器实测 → 提交门）；未选轻量接力 |
| Q4 | openspec-propose | 月度内容承载方式 | 顶部菜单切换视图，不进抽屉、不加左侧菜单 |
| Q5 | openspec-propose | 视图切分 | 「今日」「本月排课」「上月漏点」3 个视图；待办不单独成视图，留在今日侧栏 |
| Q6 | openspec-propose | 指标行位置 | 仅置于「今日」视图内，不跨视图固定显示 |
| Q7 | openspec-propose | 数据加载策略 | overview 进页即拉，月度列表与漏点列表首次切到对应视图再拉 |
| Q8 | openspec-propose | 助手引导联动 | `LESSON_DAILY` 按课次日期自动切视图并滚动定位，不自动打开办理弹窗 |
| Q9 | openspec-propose | 首屏删减 | 删除 `.focus-card` 双磁贴与 `.rhythm` 手写柱状图 |
| Q10 | fe-workbench-view 回报 | 月度面板是否自带错误态，避免与 WorkbenchView 错误条重复 | 已核实 `MonthLessonsPanel` / `MissedLessonsPanel` 仅有 `v-loading` 与 `empty-text`，无错误态；保留 WorkbenchView 的 `monthError` / `missedError` 视图内错误条 |
| Q11 | fe-workbench-view 回报 | 助手引导跨年或更早月份口径 | 后端 `month-lessons` 仅本月、`missed-lessons` 仅上一自然月（`YearMonth.minusMonths(1)` 支持跨年）；更早月份不在可查范围，走既有提示分支，口径不变 |
| Q12 | fe-workbench-view 回报 | `el-tabs lazy` 切视图后单次 `nextTick` 是否足以完成目标行定位 | 实测证明不足：首次调用时 `<tr>` 0×0；已加 rAF 短轮询（≤20 帧，行高>0 时补滚），复测本月/上月引导均 inViewport=true，闭环 |
| Q13 | doc-sync-49 回报 | 请假与转账弹窗文案口径 | 按当前代码现状写入 `LeaveLessonDialog` 与 `transferHint`，无变更需求 |
