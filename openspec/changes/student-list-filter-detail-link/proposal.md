# Proposal

## Why

学生列表只能按姓名、年级和状态筛选，无法按学科查看生源；从停课等待办页面查看某学生时也需要手动搜索。

## What Changes

- 学生列表新增“学科”筛选，按该生当前收费标准所属学科过滤，保持姓名、年级、状态组合筛选与分页总数准确。
- 支持 `/admin/students?studentId={id}` 直接打开该生详情抽屉，并清理查询参数。
- 停课与待复课视图增加“查看详情”跳转到学生详情。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `student-profile`: 学生列表增加学科筛选，学生详情支持深链打开。

## Impact

- 后端：新增学生列表增强筛选端点，不改变原 `/api/students` 查询行为。
- 前端：学生列表增加学科筛选、详情深链；停课视图增加详情跳转。
