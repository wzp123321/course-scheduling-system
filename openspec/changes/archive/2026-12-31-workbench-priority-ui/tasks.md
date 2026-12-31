# Tasks

## 1. 工作台外壳与公共密度

- [x] 1.1 收紧 `WorkbenchLayout.vue`：`.wbv-main` padding 降到 12–16px、放宽/取消 1260px 上限、`.wbv-view` 高度撑满；验证 `src/layouts/__tests__/layouts.spec.ts` 通过
- [x] 1.2 收紧 `WorkbenchView.vue` 公共量：页面 gap、页头、页签、工具条、分页器内边距；验证 `WorkbenchView.spec.ts` 通过

## 2. 共享交互控件

- [x] 2.1 新增共享 `LessonActionButtons.vue`（顺序固定：完成 / 部分上课 / 请假，支持主操作强调变体）并在今日课表、月度明细、漏点列表替换，验证对应测试通过
- [x] 2.2 工作台月份切换改用 `MonthSwitcher.vue`，删除 `wbv-month-nav` 两处手写箭头；验证 `WorkbenchView.spec.ts` 与 `MonthSwitcher.spec.ts` 通过
- [x] 2.3 `WorkbenchView.vue` 课程/收费/漏点分页与 `StudentsDirectory.vue` 分页改用 `el-pagination`，删除 `wbv-pager-btns`、`sd-pager-btns` 两套手写分页；验证相关测试通过
- [x] 2.4 统一失败重试入口为 Element Plus 按钮、统一文案格式，删除 `wbv-retry`、`sd-retry` 各写一套的样式；验证相关测试通过
- [x] 2.5 更新 `docs/design/frontend-ui-standards.md` 的分页与状态操作条目，使其与已落地的 `el-pagination`、共享动作组件一致

## 3. 上课情况结构重排

- [x] 3.1 `AttendancePanel.vue` 改为受控月份：移除自带 `el-date-picker`，月份由 `WorkbenchView.vue` 的 `MonthSwitcher` 传入，补课跳转/返回通过事件上抛；补 `AttendancePanel.spec.ts` 覆盖跳转与返回
- [x] 3.2 汇总压缩为网格上方一行核心数字，完整统计通过展开层查看；验证 `AttendancePanel.spec.ts` 断言核心数字与完整统计均可达
- [x] 3.3 顺延清单迁入 `el-drawer`，工具条改为计数入口（本月待排 / 已排待上 / 已补 / 历史待补提示），保留条目详情、补课跳转、历史月份查看；验证相关测试通过
- [x] 3.4 上课情况激活时改为占满剩余高度的 flex 布局，删除 `max-height: 68vh`，只有网格滚动；验证样式静态检查与 `AttendancePanel.spec.ts` 通过
- [x] 3.5 清除 `AttendancePanel.vue` 改动范围内的裸十六进制色值，改用 `--el-*` 主题变量或组件默认外观；用搜索确认改动文件无新增裸 hex

## 4. 其余视图主次与密度

- [x] 4.1 今日视图：待处理为空（非加载中）时不渲染 300px 侧栏、课表占满整行，并收紧卡片头与课表行内边距；验证 `WorkbenchView.spec.ts` 通过
- [x] 4.2 月度概况：压缩汇总带与间距，让近 6 个月走势表更早可见；验证 `WorkbenchView.spec.ts` 通过
- [x] 4.3 月度明细与学生表：收紧工具条、表格行与工具栏，保持首屏可见行数增加；验证 `WorkbenchView.spec.ts`、`StudentsDirectory.spec.ts` 通过

## 5. 集成验证

- [x] 5.1 运行受影响的测试文件：`AttendancePanel.spec.ts`、`WorkbenchView.spec.ts`、`StudentsDirectory.spec.ts`、`layouts.spec.ts`、`MonthSwitcher.spec.ts`，全部通过
- [x] 5.2 运行 `openspec validate workbench-priority-ui --strict`，确认变更与规格校验通过

## Workflow follow-up

- 页面视觉与交互验收由用户执行；确认后归档该变更。
