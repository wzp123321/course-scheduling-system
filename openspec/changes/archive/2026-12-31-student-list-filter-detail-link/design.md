# Design

## Context

现有学生列表查询由受保护服务实现，支持姓名、年级、状态与分页；学生详情抽屉已支持按 id 加载。

## Goals / Non-Goals

**Goals:** 在不改变原查询接口的前提下支持学科筛选与详情深链。

**Non-Goals:** 不改变学生档案字段，不重写既有列表查询 SQL。

## Decisions

1. 新增 `StudentFilterService` 与 `/api/students/filter`，复用既有 `StudentService.page`，按收费标准学科过滤后重新分页并返回准确总数。
2. 前端 `listStudents` 仅当传 `subjectId` 时调用增强筛选端点，无学科筛选仍走原接口。
3. 学生列表监听 `studentId` 查询参数打开详情抽屉并清理参数；停课视图通过路由跳转该深链。

## Risks / Trade-offs

- 学科筛选需遍历教师名下符合基础条件的学生后过滤分页；当前单教师数据量下可接受，后续可将过滤下推到 SQL。
