# Spec Delta

## ADDED Requirements

### Requirement: 学生列表按学科筛选
学生列表 SHALL 支持按启用学科筛选，仅返回当前教师名下具有该学科收费标准的学生；学科筛选 MUST 可与姓名、年级、状态组合，并保证 total 与分页结果准确。未选择学科时 MUST 保持原学生列表查询行为。

#### Scenario: 按学科筛选
- **WHEN** 教师在学生列表选择“语文”
- **THEN** 列表仅展示配置了语文学科收费标准的学生，分页总数与筛选结果一致

#### Scenario: 组合筛选
- **WHEN** 教师同时使用姓名、状态与学科筛选
- **THEN** 结果同时满足全部条件且只包含当前教师名下学生

### Requirement: 学生详情深链与跳转
学生列表页 SHALL 识别查询参数 `studentId` 并直接打开对应学生详情抽屉；停课与待复课视图 SHALL 提供“查看详情”跳转到该深链。打开后 MUST 清理 `studentId` 查询参数。

#### Scenario: 从停课视图查看详情
- **WHEN** 教师在停课与待复课视图点击某学生的“查看详情”
- **THEN** 系统进入学生管理页并打开该学生详情抽屉

#### Scenario: 刷新携带详情参数
- **WHEN** 浏览器访问带 `studentId` 的学生列表页
- **THEN** 页面打开对应学生详情，并移除 URL 中的 `studentId` 参数
