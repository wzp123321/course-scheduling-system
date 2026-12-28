# Design

## Context

工作台外壳（`WorkbenchLayout.vue`）内容区 padding 为 `22px 34px 32px`，内容 `max-width: 1260px` 居中。工作台各视图再各自叠加页头、页签、工具条与卡片内边距。`AttendancePanel.vue` 在网格之前放了 10 张汇总卡（自动换行两行）和条数不定的顺延清单，网格自身还有 `max-height: 68vh` 内滚，与 `.wbv-main` 的整页滚动形成双重滚动。

交互实现也不统一：管理端已使用 `src/components/MonthSwitcher.vue` 和 `el-pagination`，工作台却手写了 `wbv-month-nav`、`wbv-page-btn`；行内状态操作在今日课表是描边按钮，在月度明细与漏点列表是链接按钮；重试按钮有三种写法，上课情况里还有 60 处裸十六进制色值。

## Goals / Non-Goals

**Goals:**

- 工作台五个视图（今日、月度概况、月度明细、上课情况、学生与课程）按「一屏一个主角」统一收口。
- 上课情况做到网格首屏可见、单滚动区、汇总一行、顺延进抽屉。
- 同类交互复用系统已有共享控件，删除页面内同类自造实现。

**Non-Goals:**

- 不改后端接口、数据库、数据口径、状态流转、可操作时间范围与权限。
- 不做管理端页面的重排；只把工作台用到的共享控件收口，管理端已有用法保持兼容。
- 不引入新的 UI 框架或新的设计 token 体系。

## Decisions

### D1 先压密度，再改结构

先改 `WorkbenchLayout.vue`（`.wbv-main` padding 降到 12–16px、放宽/取消 1260px 上限、`.wbv-view` 高度撑满）与 `WorkbenchView.vue` 的公共量（页面 gap、页头、页签、工具条、分页器内边距）。这一步对五个视图同时生效，且不改变信息结构。之后再对上课情况做结构重排。

### D2 上课情况：汇总一行 + 顺延抽屉

- 汇总：保留 `summaryCards` 的数据来源，把核心数字（已上、部分上课、请假、暂停待排、待上、实上、少上、顺延已上）压成网格上方的一行文字，其余（已到课、未到课）收进同一行的「完整汇总」弹出层。所有数字仍然可达，不删口径。
- 顺延：把现有 `attendance-deferrals` 区块的完整内容原样迁入 `el-drawer`，工具条上改成计数入口（本月待排 / 已排待上 / 已补 / 历史待补提示）。抽屉打开时保留既有点击条目看详情、跳转补课、历史月份查看的行为。
- 网格：上课情况激活时 `.wbv-page` 变成占满视口高度的纵向 flex 容器，`.wbv-detail-card` 与 `.wbv-attendance-wrap` 逐级 `min-height: 0; flex: 1`，去除 `attendance-grid-scroll` 的 `max-height: 68vh`，只保留它自身 `overflow: auto`。

备选：把顺延清单做成右侧常驻栏。放弃，因为会压缩网格宽度，且条数不定时仍占空间；抽屉只在需要时出现。

### D3 月份只保留一处

`AttendancePanel` 去掉自带 `el-date-picker`。把月份从内部状态改为由 `WorkbenchView` 传入的受控值：父级用 `MonthSwitcher` 翻月，面板通过事件请求跳到补课月份/返回原月份，父级更新 `selectedMonth` 后再下发。面板不再被 `:key` 重建，`returnMonth` 状态保留在面板内。

### D4 复用系统共享控件

- 月份：`MonthSwitcher.vue`（`v-model` 为 `YYYY-MM`，已用于管理端概览与排课）。
- 分页：`el-pagination`（管理端列表既有做法），替换 `wbv-pager`、`sd-pager-btns` 两套手写分页。
- 状态操作：新增共享 `LessonActionButtons.vue`，承载「完成 / 部分上课 / 请假」的固定顺序与文案，今日课表、月度明细、漏点列表三处替换，外观用 `el-button link` 统一；今日课表的主操作突出通过组件的 `emphasis` 变体表达，不另写一份。
- 失败重试：统一为 Element Plus 按钮与同一文案格式，去掉 `wbv-retry`、`sd-retry`、`attendance-error` 各写一套的按钮样式。

### D5 色值回到主题变量

把改动到的组件样式中的裸十六进制色值换成 `--el-*` 变量或 Element Plus 默认外观；不在本次顺手重写未触及的视图色值。`ui-theme-baseline` 仍是唯一视觉值来源。

## Risks / Trade-offs

- [上课情况撑满视口后，窄屏或矮屏网格空间变小] → 用 flex 剩余高度而非固定视口比例；极矮视口下让 `.wbv-main` 仍可滚动兜底，保证内容可达。
- [月份受控化会让原先依赖 `:key` 重建来重置的状态（后到早退、定位、历史展开）残留] → `month` 变化时显式清空 `returnMonth` 的判定、`historyExpanded` 与定位状态，并在现有 `AttendancePanel.spec.ts` 补测试。
- [分页换成 `el-pagination` 会改变现有测试里的选择器] → 同步更新 `WorkbenchView.spec.ts` 与 `StudentsDirectory.spec.ts` 的断言，不改业务逻辑。
- [共享动作组件可能让今日课表的动作不如原来醒目] → 组件提供主操作强调变体，保持今日课表的操作层级，同时文案与顺序一致。
