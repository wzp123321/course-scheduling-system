# Tasks

## 1. 公共字典基础

- [ ] 1.1 新增 Flyway 迁移创建 `dict_item`（类型 + code 唯一、排序/启用/时间列），写入标准年级（一年级至高三，按修读顺序）与四条 `attendance_reason`（生病、家里有事、天气、其他）种子；验证：在空库执行迁移后查询，数量、label、sort_order、enabled 正确，同类型重复 code 插入被唯一键拒绝
- [ ] 1.2 后端增加 `DictType` 代码枚举（只含 `grade`、`attendance_reason`）、对应实体/Mapper/读取服务与 `GET /api/meta/dicts`，返回全部项（含停用）并按 `sort_order` 排序；验证：新增服务/控制器测试覆盖排序、停用项仍返回、未知类型不生效、接口需要登录且不暴露任何写入口
- [ ] 1.3 前端新增 `useDictsStore`（加载、并发复用、`options(type)` 只含启用项、`labelOf(type, code)` 可解析停用项），接入应用初始化；验证：store 单测覆盖启用过滤、停用 label 解析、重复加载合并且 `npm run typecheck` 通过
- [ ] 1.4 更新 `docs/design/api-contract.md` 与 `docs/design/backend-design.md` 的字典表、`DictType`、`GET /api/meta/dicts` 契约；验证：文档字段与迁移 DDL、接口测试响应一致，并列出「状态枚举不进字典」的边界

## 2. 年级迁移与全系统消费

- [ ] 2.1 新增迁移给学生加 `grade_code` 与索引，按旧 `grade` 文本回填（含七年级/八年级/九年级同义写法），无法匹配的旧值每个都建一个保留原文字、启用且排在标准年级之后的 `LEGACY_*` 字典项，再设 `grade_code` NOT NULL；旧 `grade` 列保留原值并改为可空；验证：在带存量数据的数据库副本执行后学生总数不变、没有空 `grade_code`、每个旧值都能解析回原 label，重复执行不新增重复项
- [ ] 2.2 后端学生实体/DTO/VO/查询与服务改用 `gradeCode`/`gradeLabel`：建档和编辑只接受启用字典 code，列表、详情、筛选（`gradeCode`）与导出按字典返回 label；验证：服务与接口测试覆盖正常建档、非法/停用 code 被拒、按年级筛选、停用后的历史学生仍可显示 label，原有状态相关测试不回归
- [ ] 2.3 前端学生建档/编辑表单、学生列表筛选与展示、`StudentSelect`、相关 TS 类型迁移到 `gradeCode`/`gradeLabel` 并改用字典下拉；验证：相关组件测试与 `npm run typecheck` 通过，页面不再提供自由输入年级
- [ ] 2.4 更新排课导出、名册与助手读取路径中所有年级展示/序列化，搜索确认前后端不再以自由文本提交或比较 `grade`；验证：`rg` 检查无遗留自由文本入参，导出测试断言使用 `gradeLabel`，导出文件年级文字与原值一致
- [ ] 2.5 同步助手 `prepare_student_create`/`prepare_student_update` 参数为 `gradeCode`，校验启用项，预览显示年级 label；验证：助手工具 schema/预览测试通过，传旧 `grade` 或非法 code 被拒，并更新对应提示词/工具说明
- [ ] 2.6 更新学生相关 API 契约与前后端设计文档（`gradeCode`、`gradeLabel`、筛选参数、BREAKING 说明与旧列保留策略）；验证：逐项对照 2.1–2.5 的实现字段与文档一致

## 3. 请假 / 暂停原因采集与留痕

- [ ] 3.1 新增迁移给 `operation_log` 增加可空 `reason_type`、`reason_detail`、`reason_source_log_id`；验证：在空库与存量库执行迁移成功，旧记录三列为 NULL，既有操作的 `remark` 与附件不变
- [ ] 3.2 后端请假接口与课次改判请假接口新增必填 `reasonType`/`reasonDetail`（trim 后 1–500 字，分类必须启用），分别写入 `LESSON_LEAVE`/`LESSON_CORRECT_TO_LEAVE` 操作记录，`remark` 继续独立保存；验证：接口测试覆盖缺分类、空说明、停用/非法分类、超长均 40001 且课次状态与待排不变，成功记录分类 code、说明与附件
- [ ] 3.3 后端暂停学生接口在 `STUDENT_PAUSE` 主记录写原因与附件，在每条受影响的 `LESSON_PAUSE_PENDING` 和 `LESSON_PAUSE_RESUME` 记录复制原因快照并以 `reason_source_log_id` 指向主记录；恢复、结课、退课、复课等其他状态动作不要求原因；验证：服务/接口测试覆盖暂停缺原因被拒且状态不变、成功后主/子记录字段正确、其他状态接口不回归
- [ ] 3.4 后端 `OperationLogVO` 与课次详情响应补充原因字段（分类 code/label、说明、来源关联），字典停用时仍能解析 label；验证：详情与操作记录测试覆盖新旧记录、停用分类回显，既有 `remark`/附件字段不变
- [ ] 3.5 前端请假弹窗与学生状态弹窗（暂停）增加字典原因分类下拉、必填具体说明输入与可选图片，提交后才允许状态变更、失败留在弹窗；验证：组件测试覆盖必填校验、提交 payload、失败不关闭与成功刷新，`npm run typecheck` 通过
- [ ] 3.6 同步助手 `prepare_lesson_leave` 与 `prepare_lesson_correct` 的 LEAVE 目标：入参增加必填 `reasonType`/`reasonDetail`，校验字典启用项，预览中展示原因与影响；验证：工具测试覆盖缺原因被拒、合法参数生成完整动作 payload，提示词/工具说明已同步
- [ ] 3.7 更新 API 契约与前后端设计文档中的请假、改判请假、暂停请求/响应与操作记录字段，并注明旧客户端的 BREAKING 影响；验证：文档字段与 3.2–3.6 实现一致

## 4. 顺延原日期快照

- [ ] 4.1 新增迁移给 `lesson` 增加 `deferred_from_date`，对现有请假/顺延产生的待排通过 `originLessonId` 回填，可追溯的带日期原值；无法追溯的历史暂停恢复记录保持 NULL；验证：迁移后抽查 `DEFERRED_PENDING`/`DEFERRED_SCHEDULED` 的原日期，NULL 不被猜测，重复执行不改已验证值
- [ ] 4.2 后端在所有进入待排的路径写入或保留原日期：请假/顺延生成待排从原课次取、暂停恢复在清空 `lessonDate` 前复制、补课转 `DEFERRED_SCHEDULED` 时保留；验证：服务测试覆盖请假生成、排课顺延、暂停→恢复→补课全链路，`deferredFromDate` 始终等于原上课日期，既有 `lessonDate=null` 规则不变
- [ ] 4.3 `LessonListItemVO`/`LessonDetailVO` 增加可空 `deferredFromDate` 并更新 API 契约与后端设计文档；验证：列表/详情测试覆盖有值、NULL 和停用模板场景，旧字段与排序不变

## 5. 月度上课情况聚合接口

- [ ] 5.1 实现 `GET /api/workbench/attendance`（`month` 默认服务端当月、`studentId` 可选），按当前教师隔离返回所选日历月有日期课次与按课次快照去重的 `slots[]`；验证：接口测试覆盖默认月、指定月、全部/单学生、跨教师隔离、无课月份，断言列来自历史快照而非当前模板
- [ ] 5.2 实现 `summary`：完成+部分=已上、请假+暂停待排=没上、待上单列、调课/作废/无日期待排不计数，实上/少上按分钟汇总并给已上中的顺延数量；验证：接口测试覆盖混合结果、部分上课 90/120、顺延补课不重复计数、跨月边界
- [ ] 5.3 实现每节课结构化原因聚合：请假/改判请假记录、暂停学生主记录或课次快照、顺延补课沿 origin 找到原请假/暂停原因，返回分类、说明、附件；历史无结构化原因只把用户手填备注作「未分类历史说明」，系统自动 remark 一律不算原因；验证：接口测试覆盖结构化、历史手填、仅自动留痕、无记录四种状态与停用分类回显
- [ ] 5.4 实现 `deferrals` 清单（`belong_month` 为所选月的待排/已补，含 `deferred_from_date`、原因、补课课次）与 `historyPendingCount`，用 origin 链返回已补去向；验证：接口测试覆盖请假→待排→补课、暂停→恢复→补课、历史早月待补计数、原日期未知；更新 `docs/design/api-contract.md` 与后端设计文档并对照响应 DTO

## 6. 工作台「上课情况」页签

- [ ] 6.1 新增 workbench 上课情况 API 客户端、请求/响应 TS 类型与筛选参数封装；验证：`npm run typecheck` 通过，API 封装单测断言 month/studentId 参数与返回解析
- [ ] 6.2 在 `WorkbenchView` 增加第四个页签「上课情况」，默认当月、全部学生，提供月份/学生筛选，首次进入才拉取、加载态、空态、失败重试与并发请求只保留最新结果；验证：`WorkbenchView` 测试覆盖默认参数、切换筛选刷新汇总与网格、切页不重复加载、失败重试
- [ ] 6.3 新建只读 `AttendanceGrid`：行是整月每日、列是接口返回的时段快照，表头与日期列 sticky，周末弱化、今天高亮，全部学生带姓名、单学生隐藏他人；验证：组件测试断言日期行/快照列/粘性样式类与单学生过滤后的空格，视觉检查与排课表阅读方式一致
- [ ] 6.4 实现单元格结果与汇总：COMPLETED 显示「已上」、PARTIAL 显示实上/计划、PENDING/请假/暂停待排显示既有标签，MAKEUP 叠加顺延角标；调课/作废淡色留痕且活课次优先；汇总按 5.2 口径展示并显示实上/少上时长与顺延已上数量；验证：组件/单测覆盖每种状态、顺延叠加、同格活课次+留痕、汇总数字与接口夹具一致，空月/无记录不显示假 0
- [ ] 6.5 实现未上格截断原因（分类·说明）、图片与未填写标记，请假/暂停格点击/触屏/键盘打开固定详情抽屉，`el-popover` hover 速览含完整原因、图片、顺延去向、操作人/时间且移入保持；验证：组件测试覆盖 hover 内容、空格外不触发、点击/Enter/空格/Esc、焦点可见，手动检查触屏宽度与键盘路径
- [ ] 6.6 实现顶部本月顺延清单与历史待补提示，未补显示「顺延待补」，已补显示补课日期时段并可切换月份定位到带顺延角标的补课格、可返回原月；验证：组件测试覆盖已补跨月跳转/返回、待补不提供跳转、历史未补入口、原日期未知
- [ ] 6.7 确认「上课情况」只读：网格与详情不出现完成/请假/暂停/取消操作，详情提供到既有课次管理/排课入口的链接且不改写路径；验证：组件测试断言无写按钮，点击链接路由正确，回归既有工作台操作入口不受影响
- [ ] 6.8 更新 `docs/design/frontend-design.md` 与 api-contract 中工作台新页签、组件结构、交互与可访问性说明；验证：文档描述与 6.1–6.7 的组件、接口字段一致

## 7. 集成验收

- [ ] 7.1 在现有数据副本上完整演练迁移与回填，核对字典项、学生年级回显、旧待排原日期、原因历史回退；验证：记录迁移前后计数差异为 0 丢失、所有学生年级可解析、旧请假/暂停原因展示符合规则
- [ ] 7.2 运行后端全部测试与前端 `npm test`、`npm run typecheck`、`npm run build`；验证：命令全部通过，新增字典/年级/原因/顺延/月度接口/组件测试均包含在结果中
- [ ] 7.3 在本地运行环境用两个教师账号走通：新建学生选年级→按年级筛选；请假不填原因被拒→填写后 8 月网格显示原因与顺延→悬浮/点击查看→补课后跨月定位；暂停→恢复→待补；验证：留存操作记录与截图（含触屏/键盘可达路径），另一教师看不到该学生与课次
- [ ] 7.4 验证数据字典边界与助手兼容：状态/来源未进 `dict_item`，公共字典无写接口；助手建档/改档/请假/改判请假使用新参数且旧参数被拒；验证：接口与工具测试结果、搜索无硬编码年级或原因选项

## Workflow follow-up

- 按项目评审要求完成后归档变更，并确认主规格已同步。

## 本次执行记录（2026-12-28）

- 用户明确要求 **直接实现、不走 SDD 流程**，并明确 **不考虑历史数据迁移/回填/幂等演练，开发完成后清空测试库重新造数据**：因此上方 2.1、4.1、7.1 的存量迁移演练不作为本轮验收阻塞；数据库迁移仍保留建表/加列与测试库执行能力。未归档、未同步主规格、未提交。
- 已实现并在隔离 worker 下实测通过：公共字典只读接口与 store、年级 `gradeCode/gradeLabel` 前后端切换与导出/助手读取、请假/改判请假的必填结构化原因、暂停主/课次日志快照、`deferredFromDate` 生成保留、月度聚合接口（含历史待补月份入口）、工作台懒加载「上课情况」页签、只读详情、汇总/顺延清单/历史月份入口。
- 后端已跑的相关回归（`mvn -q -Dtest=... test`，退出码 0）：新增 `DictionaryAndReasonRulesApiTest`、`WorkbenchAttendanceApiTest`；既有 `LessonApiTest`、`LessonCorrectionApiTest`、`StudentStateApiTest`、`StudentStateServiceTest`、`BusinessWriteConcurrencyTest`、`WorkbenchApiTest`、`WorkbenchBoundaryTest`（早先）、`StudentApiTest`、`SecurityAndMetaApiTest`、`ScheduleApiTest`、`StudentWithdrawSettlementTest`、`LessonStateServiceTest`、`OperationLogQueryTest`、`OperationLoggerTest`、`AgentClarificationLifecycleApiTest`、`AgentRealChainEndToEndTest`、`AgentReadToolIntegrationTest`、`AgentToolRoutingApiTest`、`AgentToolRoutingFullModeApiTest`、四项 Action 集成测试。未执行后端全量测试与迁移演练 `MigrationTest`/`MigrationRerunTest` 全量核对。
- 前端验证：`npm run typecheck`、`npm run build` 通过；隔离 worker 的 `npx vitest run ... --pool=forks --maxWorkers=1 --minWorkers=1` 实测通过新增 `dicts.spec.ts`（3 项）、`AttendancePanel.spec.ts`（2 项），以及 endpoints、StudentSelect、排课导出/Excel/导出弹窗/排课视图、lessonActions、useScheduleDraft、WorkbenchView、enums、router guards 等回归。未拿到前端全量 `npm test` 通过结果（先前默认 worker 运行长时间无输出，改为上述分组单 worker 验证）。
- 尚未完成：真实浏览器启动后的两教师账号走查/截图（年级建档→筛选、请假→顺延→补课跨月定位、暂停→恢复→待补、触屏/键盘）、全部助手工具预览专门用例、停用历史 label 的全链路人工核对、主规格归档。合计与最终交付请以这些未完成项为边界。
