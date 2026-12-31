# Proposal

## Why

用户对系统「不够高大上」的反馈经两版高保真稿确认：期望的是深色数据驾驶舱的科技感与动效，而非当前朴素的后台管理页观感。工作台与后台目前一套深色一套浅色，切换割裂；首屏信息层级弱、无数据可视化与动效。设计稿（`mockup_dark.html` 动效版、`mockup_admin_dark.html` 管理端深色稿）已逐张确认定案，现在落地。

## What Changes

- **全站深色驾驶舱化**：页面底色、卡片、文字、边框切换为深色 Token 体系（`#0b0f1a` 底 + 玻璃拟态卡片 + 霓虹点缀），工作台与管理后台共用同一套氛围，消除深浅割裂。
- **Element Plus 暗色适配**：引入 `html.dark` + CSS 变量覆盖，适配表格/表单/弹窗/下拉/日期选择器等浮层组件。
- **工作台首屏重构（驾驶舱版）**：问候条 + 4 KPI（数字滚动、环比）+ 今日课表时间轴（发光节点）+ 待办三层分组（资金 → 影响收入 → 排程）+ 课次状态环形图 + 近 7 日课量柱图（纯 CSS/SVG，不引图表库）。
- **动效系统**：背景光晕漂移、入场 stagger、KPI 扫光、时间轴光流、节点涟漪、柱图生长、环形图描边、行级 hover 扫光、进度条流光等，全部 CSS animation + 一个 count-up composable，不引第三方动效库；含 `prefers-reduced-motion` 降级。
- **列表页通用科技化**：KPI 条、筛选 chip 渐变选中态、表格行扫光、剩余课时流光进度条、状态 pill 呼吸点。
- 一期已完成的 Token 基础（字阶/圆角/语义色/侧栏深色）沿用并扩展，不回退。

**不变**：业务规则、接口、数据模型均不动；`dashboard-stats` / `admin-home-charts` 等既有 spec 的数据口径不变；资金相关状态色语义保持。

## Capabilities

### New Capabilities

- `ui-dark-cockpit-theme`: 全站深色驾驶舱视觉主题——深色 Design Token 与 Element Plus 暗色适配、玻璃拟态卡片体系、科技感动效系统（入场/循环微动效/减少动态降级）、工作台驾驶舱首屏信息架构（KPI/时间轴/待办分组/纯 CSS 图表）。

### Modified Capabilities

（无——既有 spec 均描述数据口径与业务行为，本次不改需求级行为）

## Impact

- `course-scheduling-web/src/styles/`：variables.css / layout.css / element.css 重写为深色 Token + EP 暗色覆盖。
- `course-scheduling-web/src/layouts/`：WorkbenchLayout / AdminLayout 氛围层与壳。
- `course-scheduling-web/src/views/workbench/`：驾驶舱首屏重写（新组件 + count-up composable）。
- `course-scheduling-web/src/views/admin/`：列表页（学生/课次/收费/退费/操作记录等）、排课管理、统计看板逐页适配。
- 测试：受影响的视图/布局快照与文案断言同步更新；新增 count-up composable 单测。
- 无后端改动；无新依赖。
