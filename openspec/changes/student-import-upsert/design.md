# Design

## Context

原导入接口仅逐行新增且保持受保护行为不变。学生状态与价格更新已有公开服务规则。

## Goals / Non-Goals

**Goals:** 导入时按稳定匹配键更新已有学生并阻止文件内重复。

**Non-Goals:** 不按行号或仅姓名模糊匹配，不改已有收费单快照，不改原导入接口。

## Decisions

1. 新增 `/api/students/import-upsert`、`StudentImportUpsertService` 与 `StudentImportUpsertResultVO`；请求复用 `StudentImportRequest` 的 200 行限制。
2. 匹配键为姓名去空格 + 家长电话去空格，在当前教师学生范围内精确匹配；多个匹配拒绝，防止误更新。
3. 每行使用独立 `TransactionTemplate`，新增调用 `StudentService.create`，更新调用 `StudentService.update`，价格调用 `updatePrice` 或 `StudentSubjectService.addSubject`。
4. 前端弹窗改用新 API 并展示新增/更新/失败三段结果。

## Risks / Trade-offs

- 同名同电话的多学生存在歧义，直接拒绝需教师人工处理。
- 更新会覆盖表格中填写的单价，属导入语义；未填写学科保持不变。
