# Tasks

## 1. 后端：历史遗留查询与补录接口

- [x] 1.1 实现服务端历史遗留资格判定（当前教师、待上课、未暂停待排、日期早于上月第一天）与管理端分页列表接口（学生/学科/关键词筛选、日期升序），并在查询层过滤后再分页；验证：新增 `LessonLegacyBackfillApiTest` 覆盖只返回符合条件课次、筛选与跨月分页。
- [x] 1.2 新增补录请求对象与 `POST /api/lessons/{id}/backfill`，校验资格与必填项后复用既有完成/部分上课/请假流转，仅接受管理后台来源；验证：同一测试类覆盖三种补录成功、备注缺失、非历史课次、暂停待排、其他教师与状态已变化拒绝。
- [x] 1.3 在补录路径中接入必要留痕与账务断言：操作记录包含管理后台来源、原/目标状态、备注、图片及折价或顺延信息，部分上课折价进入既有待扣减流程、请假顺延继承原账单、已生成账单不变；验证：`LessonLegacyBackfillApiTest` 中对应断言通过。
- [x] 1.4 运行一次相关后端测试 `mvn -q "-Dtest=LessonLegacyBackfillApiTest" test`，确认既有工作台补点接口仍拒绝早于上月的待上课课次。

## 2. 前端：共享弹窗与补录 API

- [x] 2.1 在前端课次 API 模块增加历史遗留分页查询与补录请求函数及类型；验证：由 2.2 的弹窗测试断言补录模式调用新补录接口且请求体正确。
- [x] 2.2 为 `CompleteLessonDialog`、`PartialLessonDialog`、`LeaveLessonDialog` 增加显式的普通办理/历史补录模式（默认普通办理），补录模式切换提交接口并区分标题与提示；验证：扩展 `PartialLessonDialog.spec.ts` 覆盖普通模式仍调用原接口、历史模式调用补录接口，完成与请假弹窗做同口径用例。
- [x] 2.3 历史补录的标题、提示与模式区分在共享课次弹窗中实现（`lessonActions.ts` 无需新增修正选项），并补充对应单测；验证：`LegacyBackfillDialogs.spec.ts` 与 `PartialLessonDialog.spec.ts` 覆盖标题、提示和模式切换。
- [x] 2.4 运行一次相关前端测试 `npm test -- src/components/lesson/__tests__/PartialLessonDialog.spec.ts src/components/lesson/__tests__/LegacyBackfillDialogs.spec.ts`，并确认工作台默认办理路径未改变。

## 3. 前端：管理端历史遗留入口与列表

- [x] 3.1 新增历史遗留待上课抽屉/列表组件，展示日期、时段、学生、学科、计划时长，支持学生/学科筛选、分页、空态与失败重试；验证：新增组件单测覆盖行渲染、筛选参数、分页与错误重试。
- [x] 3.2 在管理端课次管理页增加「历史遗留待上课」入口，接入补录弹窗，成功后刷新历史列表与课次主列表；验证：`LegacyPendingDrawer.spec.ts` 覆盖打开补录弹窗与刷新，实际页面验收由用户完成。
- [x] 3.3 运行一次相关前端测试 `npm test -- src/views/admin/lessons/__tests__/LegacyPendingDrawer.spec.ts`（文件名以实际创建为准）。

## Workflow follow-up

- 用户完成页面验收：确认历史遗留入口只展示符合条件课次、补录提示与结果正确、工作台原有办理行为不变。
- 验收通过后归档本 change。
