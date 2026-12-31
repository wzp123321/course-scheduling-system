# Design

## Context

既有学生状态服务已实现暂停、恢复、结课的完整事务、课次处理和操作记录；学生档案更新通过受保护服务完成。批量操作需要在复用这些规则的同时避免新的枚举契约变化。

## Goals / Non-Goals

**Goals:** 为在读/暂停学生提供整批年级调整，为同一状态的多名学生提供整批暂停/恢复/结课。

**Non-Goals:** 不实现批量退课、复课（涉及逐生结算或逐生单价），不新增操作动作枚举，不修改既有单学生接口。

## Decisions

1. 新增 `/api/students/batch/grade` 与 `/api/students/batch/status`，请求各自独立并限制最多 100 名学生；ID 去重保序。
2. 批量服务统一先通过 `TeacherWriteLock` 锁定教师，再以 `StudentService.lockOwnedForUpdate` 确认归属与锁定学生；整批在单一事务内执行，失败全部回滚。
3. 年级仅允许 ACTIVE/PAUSED，目标年级必须是启用的 grade 字典项；直接更新 `grade_code`，不写收费或课次。年级调整沿用档案编辑语义，不新增操作记录动作。
4. 批量状态只允许 pause/resume/close，逐条调用既有 `StudentStateService` 方法，复用其状态校验、课次影响与操作日志；暂停原因由批量请求统一提供。
5. 前端在 `StudentsView` 增加表格多选与工具栏，按所选学生状态决定按钮可用性；新增批量年级弹窗与复用 `OpConfirmDialog` 的批量状态弹窗。

## Risks / Trade-offs

- 整批强一致意味着混合状态选择会失败，前端通过禁用不适用入口降低出错概率。
- 批量年级调整不产生专门操作日志，沿用既有档案修改不留操作记录的产品现状。
