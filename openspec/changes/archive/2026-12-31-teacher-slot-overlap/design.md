# Design

## Context

`SlotService.create/update` 在教师写锁内只校验名称与起止先后；`SlotActionDefinitions` 的时段新增/编辑预览也调用只读、无数据库参数的 `validateSaveRequest`。排课校验在 `ScheduleConflictChecker` 中维护同格占用和同学生区间，`SchedulePlanner`（助手预览）与 `ScheduleService`（保存）各自完成新增、调课、修改、顺延补课校验，两处必须一致。前端冲突提示使用服务端 `reasonLabel`，不按原因码分支。

## Goals / Non-Goals

**Goals:**

- 教师时段模板保存时禁止重叠，助手预览同样提前发现。
- 教师维度同日课次区间重叠在保存与预览中一致拦截，历史数据不改动。

**Non-Goals:**

- 不新增数据库唯一约束或迁移；不回溯清理既有重叠模板或课次。
- 不改变同格占用与学生重叠的优先级和既有冲突码。
- 不新增前端本地草稿的时段几何计算，服务端保存与助手预览为准。

## Decisions

1. 时段模板按教师查询其他模板，用半开区间判断重叠，更新排除自身；重叠加参数错误（40001），字段指向起止时间。新增/编辑的动作预览也复用同一数据库校验，避免预览通过而执行失败。
2. `ScheduleConflictChecker.ScheduleState` 增加按教师分组的区间列表，与课次增删保持增量同步；新增 `checkTeacherOverlap`，与同学生检查一样按日期、半开区间和排除课次判断。
3. `SchedulePlanner` 与 `ScheduleService` 在所有目标落点校验中按顺序保留同格占用、学生重叠，再检查教师重叠；新增冲突原因 `TEACHER_TIME_OVERLAP`，前端继续使用 `reasonLabel`。
4. 教师写锁与事务边界不变，校验使用当前教师内存态，确保同一批变更前序已接受内容参与后续判断。

## Migration Plan

无数据库变更。发布后新保存的模板与排课立即受约束，既有数据保持原样。
