# Design

## Context

学生端已有 `GET /api/students?status=PAUSED`、学生详情汇总与恢复接口；管理端学生列表已有暂停筛选和恢复弹窗，但缺少集中待复课视图。

## Goals / Non-Goals

**Goals:** 集中展示暂停学生、待复课规模与恢复入口。

**Non-Goals:** 不新增批量恢复、不调整暂停/恢复业务规则、不修改课次接口。

## Decisions

1. 新增 `/admin/paused` 路由与侧栏入口，使用现有学生列表接口固定传 `status=PAUSED`，支持姓名搜索与分页。
2. 列表加载后并行获取学生详情汇总并展示暂停待排、顺延待排数量；单条详情失败不影响其他行。
3. “恢复上课”复用既有 `StudentActionDialog` 的 resume 动作，办理成功后重新查询列表。提示明确恢复后转入顺延待补，补课在排课页完成。

## Risks / Trade-offs

- 列表展示数量采用逐行详情汇总，学生较多时请求数增加；当前管理端按分页加载，规模可控。
