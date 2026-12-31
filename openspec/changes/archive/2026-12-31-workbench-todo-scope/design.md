# Design

## Context

`WorkbenchService.overview` 已计算今日课次、月内未点、上月漏点与未挂账退款；今日页通过 `AttentionPanel` 展示“需要接着处理”。课次管理页已有历史遗留与顺延待补抽屉，停课与待复课视图也已存在。

## Goals / Non-Goals

**Goals:** 将跨月遗留、顺延与停课三类待办纳入观察面和跳转。

**Non-Goals:** 不改变这些待办各自的办理规则，不在工作台直接办理历史补录、补课或恢复。

## Decisions

1. `WorkbenchStatsVO` 追加 `legacyPendingCount`、`deferredPendingCount`、`pausedStudentCount`；服务端按 teacherId 统计。历史遗留使用待上课、未暂停、日期早于上月第一天；停课按当前教师课程归属的学生去重计数。
2. 今日页待办面板将三类计数以汇总行展示，不伪造明细总数；点击分别跳转对应入口。
3. 课次管理监听 `open=legacy|deferred` 查询参数并打开相应抽屉；停课直接进入独立视图。

## Risks / Trade-offs

- 概览新增查询会增加少量聚合查询；均为按教师范围的简单计数。
