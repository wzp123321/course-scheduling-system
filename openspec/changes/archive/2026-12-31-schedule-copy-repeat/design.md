# Design

## Context

排课页已具备草稿队列 `useScheduleDraft.addFromPool`、保存时冲突校验和只读月份判定。批量铺课只复用该草稿队列，不新增保存路径。

## Goals / Non-Goals

**Goals:** 复制上月课表、按周重复生成草稿，跳过不可用项和重复项。

**Non-Goals:** 不直接保存排课，不自动处理冲突，不复制顺延、暂停待排或其他学科课次。

## Decisions

1. 新增 `scheduleBatch.ts` 纯函数：`copyPreviousMonthAdditions` 按 `floor((day-1)/7)` 计算第几个星期几并映射；`repeatWeeklyAdditions` 每 7 天生成日期，最多 12 周，目标月外即停止。
2. `filterNewAdditions` 通过目标网格已有同学生同格课次与草稿 ADD 集合去重。
3. 排课页工具栏提供两个入口；复制按钮调用 `getSchedule` 读取上月，按当前学科过滤后加入草稿；重复弹窗默认选中首个学生、时段与可编辑日。
4. 成功提示生成数量，最终仍需教师点击“保存排课”。

## Risks / Trade-offs

- 复制依赖上月课表可访问；上月只读不影响读取。
- 两个操作只生成草稿，需教师核对后保存，避免服务端批量写入产生不可见冲突。
