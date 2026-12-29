# Design

## Context

网格已有投影棋盘 `board.days`，聚合了服务端课次与草稿；学生池接口已返回 `unitPrice`；课次数据已有状态、来源与计费字段。

## Goals / Non-Goals

**Goals:** 在不新增接口的前提下补充展示信息。

**Non-Goals:** 不改变拖拽、保存、收费规则，不新增学生课时余额（系统不维护余额）。

## Decisions

1. 学生池复用 `formatYuan` 显示 `unitPrice`，仅展示不编辑。
2. `ScheduleGrid` 扩展课次可见状态与 tooltip 元信息；冲突和不可操作原因仍保留。
3. 新增 `summarizeScheduleBoard` 纯函数统计投影棋盘，汇总条放在网格上方；不持久化统计。

## Risks / Trade-offs

- 汇总按投影棋盘计算，包含其他学科占用与草稿，文案明确区分。
