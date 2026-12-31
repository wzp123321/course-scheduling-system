# Design

## 折价单价快照（unitPrice）

- 归属：`WorkbenchLessonVO.unitPrice`（Integer，分，可为空），只在读取侧批量解析，不在课次表冗余存单价。
- 解析顺序：`billId != null` 取 `css_bill_item` 中该收费单该学科的明细行单价，`item_type = NORMAL`（正常计费）优先于 `PRIOR_MONTH`（往月补计）；`billId == null` 取 `css_student_price` 该生该学科单价；都取不到返回空。
- 批量策略：按 `billId`、`studentId` 各做一次 `IN` 查询后映射，避免逐行查询。
- 取不到单价时小程序不展示金额，提示由服务端按单价快照计算，与后端扣减公式 `round(少上时长 ÷ 计划时长 × 单价快照)` 保持一致。

## 课后记录批量查询

- `POST /api/lessons/notes/batch`，请求体 `{ lessonIds: number[] }`，`@NotEmpty`、`@Size(max=100)`、元素非空。
- 服务端先按教师归属过滤课次，再查课后记录按 `lessonId` 升序返回；无记录、不存在或他人的课次直接忽略，不报错。
- 小程序月度页把当月尚未加载记录的课次一次性提交，合并回列表；切月或条件变化时丢弃过期响应。

## 小程序 401 刷新重放

- 请求层：401 / 40101 且本地有令牌时，调用 `POST /api/auth/refresh`（单飞，进行中的刷新共享同一个 Promise），成功后用新令牌重放原请求一次（重放请求不再触发刷新）；刷新失败或重放仍 401 清会话并回授权绑定页。
- 图片上传同样处理，401 时刷新后重传一次。
- 与 Web 端 `api/request.ts` 的刷新口径保持一致，不引入新端点。
