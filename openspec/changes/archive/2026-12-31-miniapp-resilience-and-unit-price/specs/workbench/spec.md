# Spec Delta: workbench

## ADDED Requirements

### Requirement: 课次折价单价快照
工作台课次视图 SHALL 返回折价单价快照 `unitPrice`（单位：分，可为空）。已计费课次（bill_id 非空）MUST 取所属收费单该学科明细行单价，正常计费行（NORMAL）优先于往月补计行（PRIOR_MONTH）；未计费课次 MUST 取学生收费标准该学科单价；取不到时字段为空且不报错。概览中的今日课次与列表查询 MUST 一致返回该字段。

#### Scenario: 已计费课次取收费单明细单价
- **WHEN** 课次已计费，且所属收费单该学科同时存在正常计费行与往月补计行
- **THEN** 返回的 unitPrice 取正常计费行单价快照

#### Scenario: 未计费课次取学生收费标准单价
- **WHEN** 课次未计费且该生该学科维护了收费标准
- **THEN** 返回的 unitPrice 取学生收费标准单价

#### Scenario: 取不到单价
- **WHEN** 课次既无收费单明细也无学生收费标准
- **THEN** 返回的 unitPrice 为空，接口正常返回
