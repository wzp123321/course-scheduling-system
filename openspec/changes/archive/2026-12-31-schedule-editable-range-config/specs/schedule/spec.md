# Spec Delta

## ADDED Requirements

### Requirement: 排课可编辑范围配置
系统 SHALL 允许通过 `app.schedule` 配置排课可编辑范围：可编辑过去月份数 `editable-months-before`（0–24，默认 0）、可编辑未来月份数 `editable-months-ahead`（0–24，默认 1）、是否允许编辑当月已过日期 `allow-past-dates-in-current-month`（默认 false）。默认配置 MUST 与既有规则一致：仅当月今天及之后和下月整月可编辑。网格返回的 `editable`、`editableFromDate`、`editableToDate`、每日 `editable`，以及保存月份校验、目标日期校验、源课次可编辑校验 MUST 共用同一配置范围。

#### Scenario: 默认范围保持不变
- **WHEN** 未配置任何排课范围项
- **THEN** 仅当月今天及之后与下月整月可排课，上月及更早月份只读

#### Scenario: 配置允许更多未来月份
- **WHEN** 将 `editable-months-ahead` 设为 2
- **THEN** 下下月整月也可排课，网格和保存校验一致允许

#### Scenario: 配置允许历史月份补排
- **WHEN** 将 `editable-months-before` 设为 1 且允许当月已过日期
- **THEN** 上月整月与当月整月均可排课，超过范围的月份仍只读

#### Scenario: 只允许上月但不允许当月已过日期
- **WHEN** `editable-months-before` 为 1 但 `allow-past-dates-in-current-month` 为 false
- **THEN** 上月整月可编辑，但当月今天之前的日期仍只读

#### Scenario: 排课页提示与配置一致
- **WHEN** 当前月份超出配置范围
- **THEN** 排课页显示只读状态，不写死仅支持当月与下月
