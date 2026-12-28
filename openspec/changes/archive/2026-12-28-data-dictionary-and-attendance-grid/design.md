# Design

## Context

- 当前状态与枚举在后端 `com.css.common.enums` 单源定义、经 `/api/meta/enums` 下发；数据库直接存 code，没有物理字典表（[V1 建表约定](../../../course-scheduling-server/src/main/resources/db/migration/V1__init_schema.sql)）。
- `student.grade` 仍是自由文本，筛选用精确匹配；`subject`、`slot` 分别是业务表和教师自身数据，不是可并入的通用字典。
- `operation_log` 已保存每次状态变更的 `remark` 与图片附件；但请假原因只是可选备注，暂停原因只在学生暂停主记录上，课次列表读取不到。
- 请假会产生「原课次 LEAVE + 新 DEFERRED_PENDING」两条记录，补课后新建 MAKEUP 课次；暂停恢复则把**同一条**课次从有日期的 PENDING 改写为无日期的 DEFERRED_PENDING，原日期在数据上丢失。
- 排课网格（`ScheduleGrid.vue`）是「整月日期行 × 时段模板列」；工作台目前有今日 / 本月排课 / 上月漏点三个页签，尚无按学生回看任意月份的上课结果页面。

## Goals / Non-Goals

**Goals：**

- 用一张受限的公共字典表承载年级与上课异常原因，并让历史值可回显、可迁移。
- 让请假、暂停、改判请假都产生可查询的结构化原因；让月度网格一次取到结果、原因、顺延去向与汇总。
- 用日期 × 时段网格还原「实际发生月」的上课情况，提供悬浮速览 + 点击固定详情 + 触屏/键盘可达的只读视图。

**Non-Goals：**

- 不做通用后台字典管理页，不开放教师自定义公共字典；不把业务状态/来源迁入数据库字典。
- 不改变课次状态机、计费、退课结算和既有完成/请假等操作入口；本轮不新增取消排课原因采集。
- 不做「应上 / 实上」双账本、不做按学生汇总以外的报表导出；不新增班型、支付方式等当前不存在的字段。

## Decisions

### D1. 公共字典只收「分类」，表结构只做一张 `dict_item`

新增 `dict_item`：`id`、`dict_type`、`item_code`、`label`、`sort_order`、`enabled`、`created_at`、`updated_at`，唯一键 `(dict_type, item_code)`，读取索引 `(dict_type, sort_order)`。`dict_type` 的合法值由后端 `DictType` 代码枚举限定为 `grade`、`attendance_reason`；不建 `dict_type` 表，也不让未知 `dict_type` 被业务读取。业务表及操作记录只存 `item_code`，label 在读取时由字典解析。

不把 `lessonStatus`、`originType` 等迁进字典：它们参与状态机、计费与统计，必须是可被代码分支识别的固定枚举。学科继续用 `subject`，时段继续用 `slot`，医院/学校/城市等实例文本与区域数据不进本轮公共字典。字典先全局一套，所有教师读取相同选项；种子、排序、启停由迁移维护，不提供写接口。

### D2. 字典经独立元数据接口下发，停用项仍返回

在 `MetaController` 增加 `GET /api/meta/dicts`，返回按类型分组的全部字典项（包括停用项），每项为 `{ code, label, sortOrder, enabled }`，组内按 `sortOrder` 升序。前端新增 `useDictsStore`：`ensureLoaded` 与现有枚举 store 同样的并发复用；`options(type)` 只给启用的项；`labelOf(type, code)` 可解析停用项，保证历史记录回显。`/api/meta/enums` 保持原样，不改既有枚举消费方。

选择独立接口而不是改 `/api/meta/enums`：枚举是不可变的代码契约，字典是可持久化、可启停的数据；两者合并会让 `enabled` 这类数据库字段渗入枚举消费逻辑。选择返回停用项而不是只返回启用项：历史学生、历史请假/暂停可能在字典项停用后仍引用它，只返回启用项会让历史标签退化成裸 code。

### D3. 年级迁移到 `grade_code`，旧文本列先保留一版

- `student` 增加 `grade_code VARCHAR(32)` 与索引；迁移按旧 `grade` 文字回填后设 NOT NULL。旧 `grade` 列改为可空、仅保留原值作为回滚依据，后端从本变更起不再读写它，稳定一版后另做迁移删除。
- 种子：`grade` 至少覆盖「一年级…六年级、初一…初三、高一…高三」，`sort_order` 按修读顺序；迁移时把旧文字按 label 匹配（含「七年级/八年级/九年级」到「初一/初二/初三」的常见同义写法），匹配不到的每个旧值新增一个保留原文字的 `LEGACY_*` 字典项（排在标准年级之后）。迁移可重复执行，不重复建项、不覆盖已迁移 code。
- 契约层面，学生建档/编辑请求改用必填 `gradeCode`，学生列表/详情返回 `gradeCode` 与 `gradeLabel`、筛选参数改 `gradeCode`；原 `grade` 文本入参/出参移除，这是 **BREAKING**。前端同步修改学生表单、学生选择器、年级筛选、排课/导出中的 `grade` 消费点，以及助手 `prepare_student_create` / `prepare_student_update` 的参数定义与预览。

### D4. 原因作为结构化实例数据放在操作记录，不复用通用备注

`operation_log` 增加可空 `reason_type`、`reason_detail`、`reason_source_log_id`；`remark` 保持为用户自由填写的通用备注。原因分类不建在 lesson 上，因为一次课次可能被多次改判；操作记录本来就是不可变的历史载体，且图片附件已挂在操作记录上。

写入规则：

- **请假 / 改判请假**：`LESSON_LEAVE`、`LESSON_CORRECT_TO_LEAVE` 操作记录写 `reason_type` 与 `reason_detail`，附件照旧挂该记录；请假生成的无日期待排不复制原因，读取时沿 `originLessonId` 找原请假记录。
- **暂停学生**：学生主记录 `STUDENT_PAUSE` 写原因与附件；该次暂停影响的每条 `LESSON_PAUSE_PENDING` 与 `LESSON_PAUSE_RESUME` 留痕复制 `reason_type` / `reason_detail`，并把 `reason_source_log_id` 指向学生主记录，用于取图片。这样暂停恢复后原课次变为无日期待排时仍能说清原因。
- 请求层：请假、改判请假与暂停接口新增必填 `reasonType`（启用中的 `attendance_reason` code）与 `reasonDetail`（trim 后 1–500 字符），`attachmentIds` 沿用现有可选 ≤3 张；`reasonType` 或说明为空一律校验拒绝且不改变状态。拒绝使用现有参数错误码，不新增错误码。重启/恢复等其他学生状态动作不要求原因，`remark` 继续可选。
- 历史回退：没有结构化原因时，只把**原请假/暂停主记录中用户手填的 `remark`** 作为「历史说明（未分类）」展示；系统自动生成的备注（如「由课次 N 请假生成」「学生暂停」）绝不能当原因。什么都没有时返回缺失标记，由前端显示「未填写原因」。历史记录不回填、不伪造分类。

### D5. 给无日期顺延保留「原日期快照」

新增 `lesson.deferred_from_date DATE NULL`。课次进入 `DEFERRED_PENDING` 时写入原 `lessonDate`：请假/顺延生成的新待排记录从原课次取；暂停恢复则在把原课次的 `lessonDate` 置空之前把它复制到 `deferred_from_date`；补课完成转为 `DEFERRED_SCHEDULED` 时保留该值。对已有记录由 `originLessonId` 能追溯的（请假/顺延产生）回填；历史暂停恢复已丢失原日期的保持 NULL，页面显示「原日期未知」，不猜日期。

这解决了「暂停恢复后，8 月那节暂停课在 8 月网格里彻底消失」的问题：带日期时它仍以「暂停待排」出现在原格；恢复后虽然按既有规则变成无日期待排、不占用日期格，但顶部本月请假顺延清单仍能用 `deferred_from_date` 显示原日期。

### D6. 一个聚合接口返回整月网格、原因、顺延链与汇总

新增 `GET /api/workbench/attendance?month=YYYY-MM&studentId=`（`month` 缺省为服务端当月，`studentId` 可空），按当前教师隔离。响应一次包含：

- `month`、`today`（服务端日期，用于高亮）、`slots[]`：由该月**有日期课次**的 `slot_name / slot_start / slot_end` 快照去重得到，键为三者组合，按开始时间排序；已停用或删除的模板不影响历史列。
- `lessons[]`：该教师（可选该学生）在所选日历月 `lessonDate` 命中的全部有日期课次（含留痕），每行带完整展示字段、`reason`、顺延去向摘要与操作人/时间。`reason` 含 `state`（`STRUCTURED` / `LEGACY` / `MISSING` / `NONE`）、`type`、`typeLabel`、`detail`、附件 id/url。原因与附件在服务端按课次批量解析，前端不逐格拉操作日志。
- `deferrals`：`belong_month = 所选月` 的 `DEFERRED_PENDING` / `DEFERRED_SCHEDULED` 清单，含原日期、学生、学科、原因、待补/已补与补课课次；另给 `historyPendingCount`（`belong_month < 所选月` 且仍 `DEFERRED_PENDING`，同一教师/学生范围）。
- `summary`：有日期活课次口径的 `completedCount`、`partialCount`、`leaveCount`、`pausedPendingCount`、`waitingCount`、`attendedCount`（完成 + 部分）、`notAttendedCount`（请假 + 暂停待排）、`actualMinutes`（仅已上，部分取实上）、`shortMinutes`、`makeupAttendedCount`（已上中来源为 MAKEUP 的数量）。留痕、无日期待排不计入这些计数。

顺延链在服务端按现有 `originLessonId` 关联：请假的 dated LEAVE → 其 `DEFERRED_PENDING` → 该待排被补课后新建的 MAKEUP 课次；补课记录用 `originLessonId = 待排 id`。暂停恢复产生的待排本身是原课次，后续 MAKEUP 指向它。一个原课次可能出现再次请假形成的新链，按最新有效关联展示。`lesson.deferred_from_date` 也加入 `LessonListItemVO`（可空），供详情复用。

不直接用现有 `/api/lessons` 列表加前端拼装：列表没有原因字段，逐条取详情会造成 N+1，而且顺延链要跨无日期记录查找；月度页的稳定口径放在服务端聚合，后续报表或助手可复用。

### D7. 网格复用排课表的阅读方式，但用快照列和活/留痕优先级

新增 `AttendanceGrid.vue` 等只读组件，沿用 `ScheduleGrid.vue` 的 `table` 结构、日期首列与 hover 样式语言，但不复用拖拽逻辑：

- 行 = 所选月全部日期；列 = 该月实际使用过的时段快照；表头与日期列 sticky，网格在面板内滚动。周末行弱化，今天行高亮（用服务端 `today`）。
- 全部学生时每格显示学生、学科、结果和来源角标；选中单个学生时省略学生名。格内最多两行，原因只出现在请假/暂停格并以省略号截断，带图片/缺失标记。
- 每格数据是一个记录数组：有 dated 活课次时以其为主显示，留痕进详情；无活课次时才淡色显示调课/作废留痕。调课显示「调至…」去向，作废显示「已作废」。无日期顺延永不占格，只在顶部清单出现。
- 结果文案沿用现有枚举 label：COMPLETED 在格内简写「已上」，PARTIAL 显示「部分 实上/计划」，PENDING 显示「待上」，LEAVE 显示「请假」，PENDING+pausedPending 显示「暂停待排」；`originType=MAKEUP` 以右上角「顺延」角标表示，可与任一结果叠加。不新增任何状态/来源枚举。
- 模板、样式沿用 Element Plus 2.14.10 与现有 `StatusTag` / CSS 变量，不引入新的 UI 库或图标库。

### D8. 交互：格内速览 → hover 卡片 → 点击固定详情

- 请假/暂停格内显示截断的「分类 · 说明」摘要；其他结果不强制原因。
- hover 非空格子用 Element Plus `el-popover`（已核实 2.14.10 支持 `trigger="hover"`、`showAfter`、`hideAfter`、`enterable`、`persistent`）：延迟约 250ms 出现，移入卡片保持，移出自动关闭；卡片含完整原因、图片预览、来源/去向、操作人/时间与入口链接。空格的 hover 不触发。
- 点击、触屏点按、键盘聚焦后 Enter/Space 打开 `el-drawer` 固定详情，展示同样的完整信息与操作记录；Esc 关闭并归还焦点。格子的可交互主体是语义按钮/可聚焦元素，带可见焦点与 `aria-label`；不把完整原因只放在 hover 里。
- 已补顺延的「查看补课」把月份切到补课月并定位补课格，保留「返回原月份」；历史未补提示点击后切到对应原月份。请假顺延清单也可点击展开。切换页签时保留筛选，不把状态写进 URL（后续可作为独立增强）。
- 本页只读：无完成/请假/暂停按钮；详情里的「去纠错」「去排课」跳到既有页面，沿用其校验。空月、单学生无记录、加载中、请求失败+重试分别呈现，失败不显示为 0 或空网格。

### D9. 兼容面同步更新

- 学生档案 `grade` 语义变更是破坏性的：同步改 API 契约、前后端类型、学生表单/筛选、`StudentSelect`、排课导出，以及助手的 `prepare_student_create` / `prepare_student_update`。
- 请假/改判请假/暂停的请求新增必填原因，属于请求契约变更：同步更新 `LeaveLessonDialog`、学生状态 `StudentActionDialog`、助手 `prepare_lesson_leave` / `prepare_lesson_correct` 的参数和预览、`OperationLogVO` 与课次详情。其他完成/部分上课/恢复调用不带原因，不受影响。
- 原因说明是教师填写的自由文本，属于敏感原文：既有助手工具对备注/课后记录的出域白名单策略同样适用于 `reasonDetail`；月度上课情况 API 只服务教师页面，不自动进入模型工具结果。若助手需要原因分类，只提供分类/字典选项，不把原文默认外发。
- 新旧列并存期间，迁移先行、应用与前端同版发布；回滚应用可恢复读写旧 `grade` 文本，但新产生的年级字典数据不会丢。

## Risks / Trade-offs

- **[年级迁移丢值或映射错]** → 先备份；迁移中未知文字逐条保留为 `LEGACY_*` 项，不只写日志；上线前校验学生总数、空值与原 label 回显一致。
- **[旧客户端/助手仍提交自由年级或不带原因的请假]** → 同版更新 Web 与助手工具 schema 和测试，契约明确拒绝并返回可读错误；没有其他已上线写入端时不留向后兼容入口。
- **[暂停恢复历史原日期不可恢复]** → 迁移可回的用 origin 回填；不可回的保留 NULL 并在 UI 标明「原日期未知」，不伪造数据。
- **[原因取错记录]：改判、再次请假、多次暂停会让同一课次有多条原因记录** → 一律按动作类型与最新有效关系解析；系统自动 remark 和通用备注不参与原因回填；为每条原因查找路径写测试。
- **[hover 在触屏不可用或长原因遮挡网格]** → 点击/键盘是等价入口并列入验收；内容过长在浮层内换行滚动，格内固定高度省略，浮层不依赖固定宽高。
- **[月份网格数据量或 N+1]** → 一次聚合接口、原因和附件批量查询；单教师单月有日期课次规模受日期×时段约束，前端整月一次渲染。
- **[字典项停用使历史 label 消失]** → 元数据返回停用项并用 `enabled` 区分；下拉过滤、`labelOf` 不过滤；字典项不做物理删除。
- **[规则状态被误放进字典]** → `DictType` 只允许两个类型，业务枚举保持代码定义；评审与测试拒绝把状态/来源当作字典项读取。

## Migration Plan

1. 部署前备份 `student`、`lesson`、`operation_log`、`attachment`。新增 Flyway 迁移（建议 V5 字典与年级、V6 原因与顺延原日期）：建 `dict_item` 并写入标准年级与四个原因分类；给 `operation_log`、`lesson` 加可空列；给学生加 `grade_code` 并回填；回填可追溯的 `deferred_from_date`。
2. 校验：字典项唯一且顺序正确、学生均有非空 `grade_code`、未知旧年级都有对应项、旧年级显示不变、旧待排可回填的原日期正确、`LESSON_PAUSE_RESUME` 后原课次的 `deferred_from_date` 在受控测试数据上保留。
3. 发布后端（字典元数据、学生/原因校验、月度接口）与前端（年级、原因弹窗、工作台新页签）及助手工具 schema；运行迁移后检查接口与回归。
4. 回滚：应用回退时旧 `student.grade` 列仍保留原文字（新学生该列为空属已知回滚限制）；新增表列可保留不影响旧代码。字典种子与新增原因记录不回滚，避免丢失已填写原因。稳定一版后再单独移除旧 `grade` 列。
