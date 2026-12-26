# 项目长期记忆 — 备课排课系统

## 技术选型（已定）
- 前端：Vue 3 + TypeScript + Vite + Element Plus + vue-draggable-next；管理后台与 Web 工作台为同一 Vue 工程两个路由区（/admin 与 /workbench）。
- 后端：Spring Boot 3.4 + Java 21 + MyBatis-Plus + MySQL 8 + Spring Security / JWT；单体单机，不引入 MQ/xxl-job。
- 小程序：微信原生（WXML/WXSS + TypeScript），三端共用后端 REST API，手机号为主账号。
- AI 对话组件库：暂定 Element Plus X（npm: vue-element-plus-x），基于 Element Plus，避免引入第二套设计体系。AI 对话属优化期功能，第一版不接。
- 消息通知：第一版不做（PRD 流程 3 标延后）。

## 设计口径（已封版）
- 多科模型是"留口子"：模型层第一版就建（Subject/StudentPrice 表、Course.subject_id、Bill/Refund 明细带学科、冲突校验带学科维度）；交互层只跑通语文单科。
- 学科管理第一版只读展示，不开放 CRUD。
- 调课本月内留痕；顺延下月继承 bill_id 不重复收；暂停不退款、恢复后顺延补上；复课按新单价重收、旧账不追溯；退课整退；已收可撤销改回未收、留痕。
- 收费单每生每月一张、分学科明细行。系统无课时余额。

## 原型视觉规范
- 用户明确否定此前"手写 CSS 的渐变/紫色/卡片化 SaaS 风"（AI 味重），要求**基于组件库、借鉴成熟 B 端产品**。现原型为 Vue3 + Element Plus UMD（CDN 单文件，x-template + 选项式 API），参照 Element Plus 企业后台 / 飞书管理后台 / 有赞·小鹅通 / 教务 SaaS：实心主色蓝 `#2b62e6`、深灰侧栏 `#1d2129`、白底 1px 边框面板无阴影、EP 表格+展开行+抽屉+时间线+分页。
- 交互按真实后台：列表页筛选栏+分页、行内 link 操作+更多下拉、详情走抽屉（档案+Tab+操作记录时间线）、状态变更统一走"操作确认弹窗（备注+图片上传）"、排课用统一课次数据集驱动月历（拖拽/调课/取消/顺延补课均落到同一 lessons 数组）、保存弹窗只确认顺延清单、表单用 el-form 校验、空状态/提示用组件而非大面积彩色条。
- 原型页面不写"第一版/数据模型/后续拓展/预留口子/技术字段名/路由名"等开发元信息——那是给开发看的，不是给用户看的。
- 原型内"今天"固定为 2027-01-05 周二，页眉日期、工作台、课表口径一致。

## 文档
- docs/PRD.md（需求）、docs/flowchart.md（Mermaid 流程图）、prototype/index.html（原型）三份需保持口径同步。

## 前端布局与组件口径（2026-12-22 定）
- 外壳统一：顶栏 AppSwitcher 分段切「工作台 / 管理后台」（记住上次管理页），侧栏只放管理菜单；不再出现「进入管理后台」跳链或独立工作台壳。
- 内容区：`.main` 浅灰留白 + `.page` 白底铺满且内部滚动；表格页用 `.panel-fill` + `.table-scroll` + `el-table height="100%"`，表头/筛选固定、表体内部滚动、分页固定底部；所有分页器带 background。
- 组件尺寸全站统一 default（含表格/分页/标签/按钮/输入框/描述列表/登录页），不再混用 small/large；StatusTag 默认 size=default。
- 输入治理口径：所有文本输入按后端 @Size 设 maxlength + clearable + show-word-limit；表单校验 + 服务端字段错误回填。
- 看板取明细必须分页 size≤100（后端上限），不可一次 size=500。
- 工作台视觉：顶部 el-tabs 三视图菜单（今日 / 本月排课 / 上月漏点，带角标，默认今日）；指标行（el-card + el-statistic + el-progress）仅归「今日」视图；今日视图为时间轴 + 待办侧栏（默认前 3 条可展开）；月度/漏点按需加载，禁止渐变 Hero、手写 tab/柱图与装饰性视觉。
