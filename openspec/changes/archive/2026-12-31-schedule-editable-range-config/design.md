# Design

## Context

可编辑范围原由 `ScheduleService` 与 `SchedulePlanner` 多处重复判断，规则固定为当月/下月；网格通过 `editableFromDate/editableToDate` 告知前端。

## Goals / Non-Goals

**Goals:** 用统一策略和外部配置控制范围，默认值不改变既有行为。

**Non-Goals:** 不提供按教师或按学科的个性化范围，不做排课范围管理界面；历史课次纠错仍走既有课次管理流程。

## Decisions

1. 新增 `ScheduleProperties`（`app.schedule`）与 `ScheduleEditablePolicy`，默认 `before=0`、`ahead=1`、当月已过日期不可编辑。
2. 整体可编辑范围 = 当前月前 `before` 个月 1 日至当前月后 `ahead` 个月月末；当月今天之前是否可编辑由 `allowPastDatesInCurrentMonth` 控制。
3. `ScheduleService.getGrid/save/isDateEditable` 与 `SchedulePlanner.plan` 统一委托策略，不再各自维护月份判断。
4. 环境变量支持：`APP_SCHEDULE_EDITABLE_MONTHS_BEFORE`、`APP_SCHEDULE_EDITABLE_MONTHS_AHEAD`、`APP_SCHEDULE_ALLOW_PAST_DATES_IN_CURRENT_MONTH`。

## Risks / Trade-offs

- 放宽范围后，保存将自动触发对应月份收费单生成，属既有保存语义；部署方应结合收费流程调整配置。
- 前端仍以服务端返回的可编辑标记为准，无需重新发版适配范围变化。
