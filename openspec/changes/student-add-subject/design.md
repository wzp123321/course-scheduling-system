# Design

## Context

学生建档会自动生成课程与收费标准；既有学生此前没有新增学科入口。学生详情接口已返回收费标准与课程，排课学生池按学科课程归属读取。

## Goals / Non-Goals

**Goals:** 复用既有价格、课程与权限规则，为在读/暂停学生补充学科。

**Non-Goals:** 不改已有收费单、不追溯调整历史课次、不自动排课。

## Decisions

1. 新增 `StudentSubjectService`，通过 `StudentService.lockOwnedForUpdate` 保证归属与并发串行，校验状态后新增价格与课程。
2. 重复判定以该生该学科收费标准为准；若已有在读课程但无价格则返回状态不允许。
3. 操作记录使用既有 `STUDENT_PRICE_UPDATE` 动作并在 `extra` 标记 `newSubject=true`，避免改变既有枚举契约；备注写明新增学科。
4. 前端新增 `StudentSubjectDialog`，在详情抽屉触发，完成后刷新列表与抽屉。

## Risks / Trade-offs

- 暂停学生新增学科后课程即为一轮在读课程，恢复后可正常排课；不会自动生成暂停待排课次。
- 新增学科不会创建账单，后续排课保存时按既有规则生成。
