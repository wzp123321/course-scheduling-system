# data-dictionary Specification

## Purpose
定义系统级公共数据字典的存储、读取与取值规则，让年级和上课异常原因等可维护分类由数据库承载，同时保证业务状态枚举与字典项边界清晰。

## Requirements

### Requirement: 公共字典项按类型持久化

系统 SHALL 使用公共字典表保存 `grade` 与 `attendance_reason` 分类项；每项 MUST 包含稳定的 `item_code`、`label`、`sort_order` 与 `enabled`，同一 `dict_type` 下 `item_code` MUST 唯一。业务表 MUST 存储 `item_code`，字典类型 MUST 由代码限定，只有代码已识别的类型才可被业务读取。

#### Scenario: 同类型字典项 code 唯一

- **WHEN** 向 `grade` 类型写入两个相同 `item_code` 的字典项
- **THEN** 写入被唯一约束拒绝，原有字典项不变

#### Scenario: 按类型与排序读取字典项

- **WHEN** 业务读取 `grade` 字典
- **THEN** 返回该类型下的字典项，并按 `sort_order` 升序排列

### Requirement: 公共字典全局共享

所有教师 SHALL 读取同一套公共字典项；本变更 MUST NOT 提供教师新增、修改、停用或删除公共字典项的能力。公共字典项的种子、排序与启停 SHALL 通过数据库迁移维护。

#### Scenario: 不同教师读取相同字典

- **WHEN** 两名教师分别读取 `grade` 与 `attendance_reason` 字典
- **THEN** 两人得到相同的字典项集合与排序

#### Scenario: 教师不能维护公共字典

- **WHEN** 已登录教师尝试通过业务接口新增或修改公共字典项
- **THEN** 该能力不存在或请求被拒绝，公共字典保持不变

### Requirement: 停用不删除且历史可解析

停用字典项 SHALL 只从新选择的候选中排除，不得物理删除或被已有记录引用的 `item_code` 失效；历史记录 MUST 仍能解析并展示该字典项的 `label`。

#### Scenario: 停用后不再可选但仍可回显

- **WHEN** 某年级或原因分类被停用，且已有学生或课次引用它
- **THEN** 新建/编辑的选择器不再出现该项，但已有记录仍显示原 `label`

#### Scenario: 字典项不可物理删除

- **WHEN** 对已被记录引用的字典项发起删除
- **THEN** 系统拒绝删除或仅允许停用，引用记录保持可读

### Requirement: 元数据接口统一下发字典

元数据接口 SHALL 按既有 `code` / `label` 形状返回公共字典项，并附带 `enabled` 标志，使停用项既可被历史回显又不会出现在可选列表中；前端 MUST 通过该接口获取年级与原因分类，不得写死选项。

#### Scenario: 元数据包含公共字典

- **WHEN** 已登录教师请求元数据
- **THEN** 响应包含 `grade` 与 `attendance_reason`，每项含 `code`、`label` 与 `enabled`

#### Scenario: 选择器只展示启用项

- **WHEN** 某字典项 `enabled=false`
- **THEN** 元数据仍返回该项用于历史标签解析，但表单下拉不展示它

### Requirement: 年级以字典 code 存储

学生档案的年级 SHALL 以 `grade` 字典项的 `item_code` 保存；建档与编辑 MUST 只接受启用的年级 code，学生列表、详情、筛选与相关选择器 MUST 按同一字典展示 `label`，不得继续接受任意年级文本。

#### Scenario: 建档选择年级

- **WHEN** 教师新建学生并选择字典项「高一」后保存
- **THEN** 学生记录保存对应的年级 code，列表和详情显示「高一」

#### Scenario: 拒绝非字典年级

- **WHEN** 建档或编辑提交 `grade` 字典中不存在的值
- **THEN** 请求被校验拒绝，学生档案不写入

#### Scenario: 按年级筛选

- **WHEN** 教师在学生列表选择「高一」筛选
- **THEN** 只返回年级 code 对应「高一」的学生

### Requirement: 存量年级迁移不丢数据

年级迁移 SHALL 将已有学生的年级文字映射为可解析的 `grade` 字典项；对无法识别的非空旧值 MUST 建立或关联一个保留原文字的启用的字典项，不得清空、删除学生或静默改写为「其他」。迁移 MUST 可重复执行且不产生重复字典项。

#### Scenario: 常见年级按字典映射

- **WHEN** 存量学生年级为「高一」且 `grade` 字典已有该项
- **THEN** 迁移后学生保存对应 code，显示仍为「高一」

#### Scenario: 自定义旧年级不丢失

- **WHEN** 存量学生年级为字典中不存在的「高三复读」
- **THEN** 迁移后存在保留「高三复读」的字典项，学生保存其 code 且显示原文字

#### Scenario: 迁移重复执行

- **WHEN** 年级迁移再次执行
- **THEN** 已迁移学生不变，字典项与映射不重复

### Requirement: 初始字典种子

安装或升级迁移 SHALL 为 `attendance_reason` 至少写入「生病」「家里有事」「天气」「其他」四个启用的分类项，并为 `grade` 写入常用年级的启用项且按修读顺序排序。

#### Scenario: 新环境获得原因分类

- **WHEN** 新环境完成迁移并读取 `attendance_reason` 元数据
- **THEN** 包含「生病」「家里有事」「天气」「其他」，均为启用且顺序稳定

#### Scenario: 年级按修读顺序排列

- **WHEN** 新环境读取 `grade` 的可选字典项
- **THEN** 年级按字典的 `sort_order` 排列，而不是按文本字典序排列
