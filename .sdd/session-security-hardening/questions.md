# session-security-hardening 问题账本

> Change：`session-security-hardening`（OpenSpec 接力，档位：重档·跨前后端 + 部署配置，无表结构变更）
> 账本建立：2026-12-30

| 编号 | 问题 / 决策 | 结论 | 来源 | 状态 |
|---|---|---|---|---|
| Q1 | 改密吊销方式 | `token_version + 1` 并返回新令牌（`LoginResultVO`），当前设备不掉线；不选「改完跳登录」。 | 用户「按照你的建议修改」+ design D1 | 已闭环 |
| Q2 | 刷新绝对期限 | 加 `sst` 会话起始 claim，上限 `app.jwt.max-session-days` 默认 30 天，旧令牌以 `iat` 兜底。 | design D2 | 已闭环 |
| Q3 | 服务端登出 | 不做。 | design Non-Goals | 已闭环 |
| Q4 | 登录退避 | 做：进程内计数，手机号 + 来源地址两维度，窗口 60s / 失败 5 次 / 退避 60s，统一 40102，不加 Redis。 | design D3 | 已闭环 |
| Q5 | `/uploads/**` 鉴权 | 不做，风险记录在案。 | design Non-Goals | 已闭环 |
| Q6 | 搜索关键字上限口径 | 去首尾空白后 ≤ 20 字符，超限 40001 字段名 `keyword`；4 个入口（学生列表 / 学生筛选 / 课次列表 / 反馈收件箱）。 | design D4 + tasks 2.1 | 已闭环 |
| Q7 | 卡点② 详设门 | 用户看完全部 19 项清单后回复「动手开发」，视为卡点② 已确认。 | 用户 2026-12-30 | 已闭环（有授权记录） |
| Q8 | 无表结构变更 → 不产库档 | `token_version` 列已存在，本次只改读写逻辑。 | design | 已闭环 |
