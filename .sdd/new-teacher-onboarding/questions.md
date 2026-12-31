# new-teacher-onboarding 问题账本

> Change：`new-teacher-onboarding`（OpenSpec 轻量接力）
> 账本建立：2026-12-31

| 编号 | 问题 / 决策 | 结论 | 来源 | 状态 |
|---|---|---|---|---|
| Q1 | 引导受众 | 会自己注册的其他教师（外来教师，会跨设备），已读标记必须落服务端 | 用户 2026-12-31 | 已闭环 |
| Q2 | 引导形态 | 管理端首页空态 4 项上手清单（数据推导完成态、不存进度）+ 工作台/小程序各一次一次性提示；不做蒙层 tour | 用户 2026-12-31 未反对 + `design.md` D1/D3/D5/D6 | 已闭环 |
| Q3 | 清单第 4 项 | 由「查看收费单」改为「完成一笔收款」（排课即生成收费单，有单与排课同时成立，不构成独立步） | 编排者 2026-12-31，用户未反对 | 已闭环 |
| Q4 | 已读标记落点 | `teacher` 表三个可空时间列 `admin_checklist_dismissed_at` / `workbench_guide_seen_at` / `miniapp_guide_seen_at`，`POST /api/teachers/me/guide-ack` 幂等写；不在 localStorage 记已读 | `design.md` D2 | 已闭环 |
| Q5 | 重看入口 | 管理端首页平铺「新手指引」卡片（无弹窗）；小程序「我的」页一行 | `design.md` D3/D4 | 已闭环 |
| Q6 | 轻量接力范围 | 用户 2026-12-31 说「轻量接力」：按 §12 压缩波次（Wave1 ≤3 路并行），不另产 `design-detail.md`，卡点②③并入 Wave2 只读集成审计；卡点④提交门前仍停一次；质量门（相关单测、集成审计、用户验收页面）不降级 | 用户 2026-12-31 + STATUS 记录 | 已闭环（授权记录） |
| Q7 | `hasStudent` 判定口径 | `css_student` 无 `teacher_id`（见 `03_student.sql` 表注释），教师的学生经 `css_course.teacher_id` 关联，故 `hasStudent` = 该教师存在任意 `css_course` 行（即已建该生的课程/单价） | 现状核实 2026-12-31（编排层锚点调查） | 已闭环 |
| Q8 | 工作台「标记一节完成」直达目标 | 由 Web 实现者按 `WorkbenchView` 实际 `view` 查询参数确认（今日课程视图） | 待 Wave1 Web 回报 | 进行中 |
