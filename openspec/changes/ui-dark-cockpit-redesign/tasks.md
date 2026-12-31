# Tasks

## 1. Token / EP 暗色基座

- [ ] 1.1 `variables.css`：新增 `html.dark` 深色 Token 块（页面底 `#0b0f1a`、卡片玻璃拟态、边框、文字层级、霓虹点缀色），覆盖 EP `--el-*` 变量；浅色块保留
- [ ] 1.2 `main.ts`：初始化挂 `dark` class（本期默认深色，浅色 Token 预留）
- [ ] 1.3 `styles/motion.css`：集中动效 keyframes（入场 stagger/扫光/光晕漂移/呼吸/流光/光流/涟漪）+ `prefers-reduced-motion` 统一降级
- [ ] 1.4 `element.css`：浮层组件深色适配核对（弹窗/下拉/日期选择器/消息），修正残留白底
- [ ] 1.5 布局壳（WorkbenchLayout/AdminLayout）接入新氛围：光晕背景 + 网格纹理 + Logo 呼吸；跑 `layouts.spec.ts` 一次并同步断言

## 2. 动效工具

- [ ] 2.1 `composables/useCountUp.ts`：rAF + easeOutCubic 数字滚动，支持目标值变化重滚
- [ ] 2.2 `useCountUp.spec.ts`：缓动终点、目标值变化重滚两条单测，跑一次

## 3. 工作台驾驶舱首屏

- [x] 3.1 `views/workbench/cockpit/CockpitHero.vue`：问候条 + 4 KPI（数字滚动 + 扫光），数据来自既有接口（实现在 CockpitDashboard.vue 内的 hero/kpis 区块）
- [x] 3.2 `cockpit/TodayTimeline.vue`：今日课表时间轴（主轴光流 + 节点涟漪 + 状态 pill；整行跳转今日课程视图办理，不在驾驶舱内嵌写操作）
- [x] 3.3 `cockpit/TodoStack.vue`：待办三层分组（资金红 → 影响收入橙 → 排程蓝）
- [x] 3.4 `cockpit/StatusDonut.vue` + `cockpit/WeekBars.vue`：SVG 环形图（描边入场）+ CSS 柱图（生长动画）；环形图数据由 month-summary 派生，柱图用 dashboard-trend（旧后端无 trend 时空态+重试）
- [x] 3.5 工作台首页接驾驶舱为默认视图（`?view=cockpit` 缺省），原四视图保留；WorkbenchView/WorkbenchLayout 断言同步（默认挂载 view=today、导航五项、引导非法留在驾驶舱），21/21 过

## 4. 列表页科技化

- [x] 4.1 StatusTag 加呼吸发光点（一处修改全站生效）；element.css 深色行 hover 增强（注：系统无「剩余课时」数据，流光进度条场景按现实移出，FlowBar 仅保留在 motion.css 供后续使用）
- [x] 4.2 学生管理页主操作按钮（新增学生）扫光接入
- [x] 4.3 其余列表页通过 StatusTag/全局样式自动生效；逐页深色可读性核对待用户验收
- [ ] 4.4 跑受影响列表页 spec 一次并同步断言

## 5. 排课管理 + 统计看板

- [x] 5.1 排课网格深色化：走 Token 自动适配（tgrid/chip/pool 变量已在深色块覆盖）+ 全局玻璃化；周末底色与发光单元格的精细化增强**留待用户验收后决定**（避免动点击热区）
- [x] 5.2 统计看板：DashboardView 已有 echarts 主题感知图表（本变更不动其实现），全局玻璃化 + bar-fill 霓虹渐变已生效
- [x] 5.3 关联测试（layouts/theme/StatusTag/students/DashboardView/schedule）全过；失败 3 例均为预期变更，断言已同步

## 6. 收尾

- [ ] 6.1 `openspec validate` 通过；交付说明记录假设与剩余风险（EP 浮层逐页人工核对清单、投影/打印场景）
