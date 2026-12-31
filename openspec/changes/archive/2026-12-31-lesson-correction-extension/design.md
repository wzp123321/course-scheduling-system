# Design

## Context

既有 `POST /api/lessons/{id}/correct` 及其受保护集成测试明确约束了“已完成/部分上课只能改请假、请假只能改已完成/部分上课”。直接放宽该接口会破坏旧调用与兼容性，而且旧状态流转假设目标为已完成/部分上课时必有待排顺延子记录。

## Goals / Non-Goals

**Goals:**

- 提供可独立演进的实上时长纠错入口，复用实上时长校验、单价解析、折价计算和条件更新能力。
- 对已入账折价保持不可变，对请假互改接口保持行为不变。

**Non-Goals:**

- 不调整请假、顺延、调课、退课或账单生成规则。
- 不改旧接口路径、请求结构与错误码。

## Decisions

1. 新增 `LessonActualCorrectionController` 暴露 `POST /api/lessons/{id}/correct-actual`，请求体复用 `LessonCorrectRequest`。新接口只做教师归属、状态范围和实上时长校验，然后写课次及操作日志。
2. `LessonTransitionRules.assertActualCorrectionAllowed` 独立于既有 `assertCorrectionAllowed`；目标为部分上课时校验实上时长，当前为部分上课且折价状态非空且非 PENDING 时抛出 42208。
3. `LessonStateService.correctActual` 不查找或修改顺延子记录；目标为已完成时清空实上/少上/折价，目标为部分上课时调用同一 `calculatePartial` 重算并置 PENDING。持久化沿用条件更新与保留既有课后记录非空字段的策略。
4. 前端修正菜单根据状态组合提供动作：已完成可改部分上课或请假；部分上课可改已完成、调整实上时长或请假；请假保持原两项。部分上课弹窗按来源状态调用新接口或旧接口，并回填当前实上时长；失败文案沿用服务端提示。

## Risks / Trade-offs

- 新增接口与旧 `/correct` 并存，需在调用方明确选择入口；管理端已按来源状态分流，旧工作台调用不受影响。
- PARTIAL→PARTIAL 调整会产生同状态操作日志，属于有意的审计记录。
