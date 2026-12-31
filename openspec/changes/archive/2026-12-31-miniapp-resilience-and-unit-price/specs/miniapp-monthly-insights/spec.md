# Spec Delta: miniapp-monthly-insights

## ADDED Requirements

### Requirement: 课后记录批量加载
小程序月度页 SHALL 通过 `POST /api/lessons/notes/batch` 一次提交当月尚未加载课后记录的课次（单次最多 100 个课次 ID），避免逐节请求；请求返回前若月份切换或列表重载，过期响应 MUST 被丢弃；未返回的课次按无记录处理。

#### Scenario: 批量加载整月课后记录
- **WHEN** 月度页加载当月课次且多节课次尚无记录
- **THEN** 这些课次的 ID 合并为一次批量请求，返回的记录合并到对应课次，请求次数不随课次数线性增长

#### Scenario: 切换月份丢弃过期响应
- **WHEN** 批量请求尚未返回时用户切换了月份
- **THEN** 响应被丢弃，不写入新月份的列表
