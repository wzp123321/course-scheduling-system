# Spec Delta: lesson-lifecycle

## ADDED Requirements

### Requirement: 课后记录批量查询
系统 SHALL 提供 `POST /api/lessons/notes/batch` 批量查询当前教师的课后记录。请求体 `lessonIds` MUST 为 1–100 个非空课次 ID；服务端 MUST 只返回归属当前教师且存在课后记录的课次，按课次 ID 升序排列，不存在、他人的或无记录的课次直接忽略；请求不合法 MUST 返回 40001。

#### Scenario: 批量取课后记录
- **WHEN** 教师提交多个课次 ID，其中混有无记录、不存在或他人的课次
- **THEN** 只返回本人名下有课后记录的条目，且按课次 ID 升序

#### Scenario: 参数不合法
- **WHEN** 请求课次 ID 为空数组、含空元素或超过 100 个
- **THEN** 返回 40001 参数错误
