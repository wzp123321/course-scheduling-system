# Design

## Context

`useScheduleBoard` 已通过 `dragPayload` 描述拖拽来源，并由 `checkDrop`/`onCellDrop` 统一完成落点校验与草稿写入。

## Goals / Non-Goals

**Goals:** 点击选中与拖拽共用同一来源描述和落点处理。

**Non-Goals:** 不修改服务端校验，不改变保存流程与顺延确认。

## Decisions

1. 复用 `dragPayload` 作为选择状态；新增 `pickedKey`/`pickTip` 供组件高亮与提示。
2. 新增学生、顺延卡片、课次点击处理；`onCellClick` 仅在已有选择时调用既有 `onCellDrop`。
3. 拖拽事件保持不变，原有 `dragend` 清理选择。
4. 切换月份/学科加载时清理选择状态。

## Risks / Trade-offs

- 点击选择会复用拖拽 payload，因此在选择态下鼠标仍显示可拖拽，但不影响点击落点与校验。
