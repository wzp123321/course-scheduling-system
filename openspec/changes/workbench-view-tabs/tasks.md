# Tasks

## 1. 视图菜单与内容重排

- [x] 1.1 在 `WorkbenchView.vue` 以 `activeView: 'today' | 'month' | 'missed'` 与 `el-tabs` 替换原 `activeTab` 与手写 `.lower-tabs`，默认选中「今日」，`#label` 插槽展示数量角标；验证：进入 `/workbench` 只渲染「今日」视图，菜单项数量与概览/列表数据一致
- [x] 1.2 将指标行、今日课表与待处理侧栏纳入「今日」视图，将 `MonthLessonsPanel` 与 `MissedLessonsPanel` 分别纳入「本月排课」「上月漏点」视图，按 `activeView` 条件渲染；验证：切换菜单后当前视图内容替换，今日指标不出现在月度视图
- [x] 1.3 删除 `.focus-card` 双磁贴、`.rhythm` 柱状图与 `rhythmBars` computed，清理对应废弃样式；验证：页面无手写柱状图与重复磁贴，样式文件无裸 hex、`:deep()`、`!important`，`src/styles` 与工作台组件符合 `ui-theme-baseline`
- [x] 1.4 补充或更新工作台视图切换组件测试（默认视图、菜单切换、角标、唯一主操作）；验证：`pnpm test` 中工作台用例通过

## 2. 按需加载与数据刷新

- [x] 2.1 新增 `loadedViews` 集合，`onMounted` 仅拉 `subjectsStore.loadEnabled()` 与 `loadOverview()`，`watch(activeView)` 首次进入月度/漏点视图时分别调用 `loadMonthLessons()` / `loadMissedLessons()`；验证：进页只发 overview 请求，首次切视图各发一次对应请求，来回切换不重复请求
- [x] 2.2 调整 `onActionChanged` / `onTransferConfirm` 成功后的刷新逻辑，按 `loadedViews` 重载已加载视图并重新拉取 `overview`，同步菜单角标；验证：补点或标记已转账后列表与角标同步更新，失败态保留错误说明与重试入口
- [x] 2.3 补充加载时机与刷新行为的单元测试；验证：`pnpm test` 通过，覆盖首次加载、重复切换、操作后刷新

## 3. 助手引导联动

- [x] 3.1 修改 `handleGuideIntent`：按目标课次日期补齐所需列表并记入 `loadedViews`，判定 `inToday / inMonth / inMissed` 后设置 `activeView`，`await nextTick()` 再按 `.agent-guided-lesson[data-lesson-id]` 滚动定位；验证：引导本月课次自动切到「本月排课」并定位，引导上月漏点自动切到「上月漏点」并定位，不打开办理弹窗
- [x] 3.2 保持参数非法与目标不存在时的提示及引导查询参数清除逻辑；验证：无效 `lessonId` 或不在可查范围的课次给出提示，不切到无关视图
- [x] 3.3 补充助手引导联动测试；验证：`pnpm test` 中 `workbench` 与 `agentContext` 相关用例通过

## 4. 文档与集成验证

- [x] 4.1 同步 `docs/design/frontend-design.md` §3.4 工作台呈现口径为三视图菜单切换；验证：文档描述与 `workbench-overview` 规格一致，无版本变更或修订记录小节
- [x] 4.2 运行 `pnpm test`、`pnpm typecheck`、`pnpm build` 并启动前端逐视图核对加载、切换、补点、转账与助手引导；验证：命令全通过，浏览器无 console error、无横向溢出

## Workflow follow-up

- 审核通过后归档本 change，并将 delta spec 合入 `openspec/specs/workbench-overview/spec.md`。
