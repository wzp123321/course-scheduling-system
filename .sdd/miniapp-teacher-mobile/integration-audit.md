# miniapp-teacher-mobile 集成审计报告（wave3）

> 审计人：wave3-audit（只读集成审计员）。日期：2026-12-31。
> 方法：三方静态比对（契约 `docs/design/api-contract.md` 冻结版 v1.0 + `course-scheduling-miniapp` api 层 + 后端 `course-scheduling-server` Controller/DTO/VO），未重跑测试、未起服务、未 build。
> 取证说明：后端部分 Java 工作区文件为 E-SafeNet 密文（LessonController、WorkbenchController、AttendanceController、BillController、MetaController、DictController、OperationLogService、AttendanceService 等）；全部改用 git 暂存区 blob（`git show :<path>`，null 字节数 0）读取明文。后端改动均已 staged（`git status` 中 `M `/`A ` 第一列），暂存区内容即当前实现版本；密文工作区文件无法逐字节比对未暂存差异，但状态列显示这些文件无第二列改动（工作区与暂存区一致，仅加密壳差异）。
> 契约文件工作区版本为明文（null 字节 0），按工作区版本审计（含 §11 增量契约与 §17 助手契约）。

## A. 端点对齐矩阵（小程序 api 层 × 后端 × 契约）

| # | 小程序调用（api 文件） | 路径 + method | 后端 @Mapping | 契约 | 结论 |
|---|---|---|---|---|---|
| 1 | auth.ts phoneLogin | POST /api/auth/login | AuthController `@PostMapping("/login")` | §2.2 | ✅（phoneLogin 当前无页面调用，前端孤儿函数，不阻断） |
| 2 | auth.ts wechatBind | POST /api/auth/wechat/bind | AuthController `@PostMapping("/wechat/bind")` | §2.2b | ✅ |
| 3 | auth.ts wechatUnbind | POST /api/auth/wechat/unbind | AuthController `@PostMapping("/wechat/unbind")` | §2.2c | ✅ |
| 4 | auth.ts refreshToken | POST /api/auth/refresh | AuthController `@PostMapping("/refresh")` | §2.2a | ✅ |
| 5 | teachers.ts fetchMe | POST /api/teachers/me | TeacherController `@PostMapping("/me")` | §2.3 | ✅ |
| 6 | workbench.ts fetchOverview | POST /api/workbench/overview?date&month | WorkbenchController `@PostMapping("/overview")` | §14.1 | ✅ |
| 7 | workbench.ts fetchMonthLessons | POST /api/workbench/month-lessons?month&subjectId&page&size | WorkbenchController `@PostMapping("/month-lessons")` | §14.2 | ✅（size=100 ≤100，分页合并合规） |
| 8 | workbench.ts fetchAttendance | POST /api/workbench/attendance?month&studentId | AttendanceController `@PostMapping("/attendance")` | §11.4 | ✅ |
| 9 | bills.ts fetchBills | POST /api/bills?month&status&page&size | BillController `@PostMapping` | §9.1 | ✅ |
| 10 | bills.ts fetchBillDetail | POST /api/bills/{id} | BillController `@PostMapping("/{id}")` | §9.2 | ✅ |
| 11 | lessons.ts fetchLessonDetail | POST /api/lessons/{id} | LessonController `@PostMapping("/{id}")` | §7.2 | ✅ |
| 12 | lessons.ts completeLesson | POST /api/lessons/{id}/complete | LessonController `@PostMapping("/{id}/complete")` | §7.3.1 | ✅ |
| 13 | lessons.ts partialLesson | POST /api/lessons/{id}/partial | LessonController `@PostMapping("/{id}/partial")` | §7.3.2 | ✅ |
| 14 | lessons.ts leaveLesson | POST /api/lessons/{id}/leave | LessonController `@PostMapping("/{id}/leave")` | §7.3.3+§11.3 | ✅ |
| 15 | lessons.ts saveLessonNote | POST /api/lessons/{id}/note | LessonController `@PostMapping("/{id}/note")` | §7.5.1 | ✅ |
| 16 | lessons.ts updateLessonNote | POST /api/lessons/{id}/note/update | LessonController `@PostMapping("/{id}/note/update")` | §7.5.2 | ✅ |
| 17 | lessons.ts uploadImage | POST /api/files/upload（multipart, name=file） | FileController `@PostMapping("/upload")` | §12.1 | ✅ |
| 18 | meta.ts fetchEnums | POST /api/meta/enums | MetaController `@PostMapping("/enums")` | §3.1 | ✅ |
| 19 | meta.ts fetchDicts | POST /api/meta/dicts | DictController `@PostMapping("/dicts")` | §11.1 | ✅ |
| 20 | meta.ts fetchSubjects | POST /api/subjects?enabledOnly | SubjectController `@PostMapping` | §4.1 | ✅ |

- 小程序全部调用均为 POST + query string / JSON body，与契约 §0「全部接口统一 POST」一致；无路径错配、无 method 错配。
- 孤儿端点（后端有、小程序未用）：均为 Web 端使用（bills mark-paid/revoke-paid、lessons correct、students/**、slots/**、schedule/**、refunds/**、refund-pendings/**、dashboard/**、workbench/missed-lessons|month-summary|students、operation-logs、feedback/**、agent/**、meta/regions 等）——契约 §1.8 全部端点（1–56）经 `git grep --cached` 逐一确认在后端存在（含 §11 增量的 meta/dicts、workbench/attendance）；**契约有/后端无 = 0**，不阻断。
- 后端另有契约 §1.8 之外的端点（feedback/**、agent/**、dashboard/trend、students/filter、students/batch/*、import-upsert、students/{id}/subjects、lessons/correct-actual|batch|legacy-pending|backfill、meta/regions）：属其他 change（feedback、teacher-agent-assistant、数据字典等）既有实现，不在本轮范围，不阻断。
- SecurityConfig 放行口径与契约一致：仅 register/login/refresh/wechat/bind + GET /uploads/** permitAll；wechat/unbind 需 JWT ✅（契约 §2.2b/§2.2c）。

## B. 入参对齐（小程序发参 ↔ 后端 DTO/record）

| 调用 | 前端发参 | 后端 DTO | 结论 |
|---|---|---|---|
| wechatBind | `{code, phone, password}`（auth 页 wx.login 取 code；40104 时清 code 重取） | `WechatBindRequest(code @NotBlank @Size≤128, phone @NotBlank @Pattern ^1\d{10}$, password @NotBlank @Size≤20)` | ✅ |
| partialLesson | `{actualMinutes, remark?, attachmentIds?, note?}`；`parseActualMinutes` 整数分钟、`validateActualMinutes` 前端拦截 1 ≤ v < plannedMinutes | `LessonPartialRequest(actualMinutes @NotNull @Min(1) Integer, remark ≤500, attachmentIds ≤3, note)` | ✅（单位分钟，无 ×60 换算歧义） |
| leaveLesson | `{reasonType, reasonDetail, remark?, attachmentIds?}`（reasonType 限定启用字典项，reasonDetail trim 必填） | `LessonLeaveRequest(remark, attachmentIds, reasonType, reasonDetail)`；reason 必填校验在服务层（契约 §11.3 口径） | ✅ |
| completeLesson | `{remark?, attachmentIds?, note?}` | `LessonCompleteRequest` | ✅ |
| save/updateLessonNote | `{content?, homework?, feedback?}` | `LessonNoteRequest(≤500/≤200/≤300)` | ✅ |
| fetchBills / fetchMonthLessons / fetchAttendance / fetchOverview | 分页 page/size、month=YYYY-MM、status、subjectId、studentId、date 走 query string，body 为 `{}` | Controller 均 `@RequestParam` 接收；month 经 `MonthUtil.parseMonth`（40002） | ✅（month-lessons size=100 合规） |
| uploadImage | wx.uploadFile name=`file` + X-Source-Client + Bearer | FileController multipart `file` | ✅ |

## C. 响应字段类型对齐（types/index.ts ↔ 后端 VO，逐字段）

序列化底座：`JacksonConfig` LocalDateTime→`yyyy-MM-dd HH:mm:ss`、LocalDate→`yyyy-MM-dd`、LocalTime→`HH:mm`，与契约 §1.4 一致 ✅。

| 对象 | 结论 | 备注 |
|---|---|---|
| TeacherVO ↔ Teacher | ✅ | openid null 语义一致；name/city 空串兜底 |
| LoginResultVO ↔ LoginResult | ✅ | |
| LessonListItemVO/DetailVO ↔ Lesson/LessonDetail | ✅ | 含 §11.3 追加 `deferredFromDate: date\|null`；`isMakeup`/`hasNote` @JsonProperty 保持小写 ✅ |
| LessonActionVO ↔ LessonAction | ✅ | deferredLessonId/cancelledDeferredLessonId null 语义一致 |
| LessonNoteVO ↔ LessonNote | ✅ | |
| WorkbenchLessonVO/OverviewVO/ListVO ↔ 同名类型 | ✅ | `operable` boolean ✅；`weeklyCounts` int[]→number[] ✅ |
| WorkbenchStatsVO ↔ WorkbenchOverviewStats | 🟡 | 后端多 3 字段（legacyPendingCount/deferredPendingCount/pausedStudentCount），契约未列；前端仅声明 4 字段不受影响，属契约超集漂移 |
| AttendanceMonthVO 及嵌套 ↔ AttendanceResult 族 | ✅ | summary 10 字段逐一对齐；historyPendingMonths `{month,count}` ✅；reason.state/type/typeLabel/detail 可空语义一致 |
| BillListItemVO/BillDetailVO/BillItemVO/BillDeductionVO ↔ Bill 族 | ✅ | 金额均 Integer 分 ✅；paidDate date\|null ✅ |
| RefundPendingVO ↔ RefundPending | ✅ | |
| OperationLogVO ↔ OperationLog | ✅ | 含 §11.3 追加 reasonType/reasonTypeLabel/reasonDetail/reasonSourceLogId ✅ |
| UploadResultVO ↔ UploadResult | ✅ | sizeBytes Long→number ✅ |
| SubjectVO ↔ Subject | ✅ | priceMin/priceMax Integer\|null ✅ |
| DictItemVO ↔ DictItem | ✅ | {code,label,sortOrder,enabled} ✅ |

- 金额单位全部「分」（Integer），前端仅 `formatYuan` 分→元展示，无 元 误传 ✅。
- 开关量均为 JSON boolean（VO 用 `boolean`/`Boolean`），无 TINYINT 0/1 泄漏 ✅。
- 无 number↔String 错配；日期/时间戳格式由全局序列化器保证 ✅。

## D. 来源端留痕

- `utils/request.ts:88`：所有 wx.request 统一带 `X-Source-Client: miniapp`（含查询）；`uploadImage`（api/lessons.ts）单独在 wx.uploadFile header 中同样注入 ✅。
- 后端 `SourceClientFilter`：仅对写方法（POST/PUT/PATCH/DELETE）校验，接受 `web-admin/web-workbench/miniapp`，`system` 拒绝，缺失/非法 → HTTP 200 + 40003；经 SecurityConfig 注册于 JwtAuthenticationFilter 之后 ✅。因契约 §0 全端点 POST，实际等效于「全部 /api 请求都校验」，与契约口径一致。
- 落库链路：Filter → `SourceClientContext`/request attribute → Controller 注入 `SourceClient source`（LessonController complete/partial/leave 等）→ `OperationLogService` 写入 `operation_log.source_client` 并回填 `sourceClientLabel` ✅ 静态确认。
- `utils/request.ts` BASE_URL 为占位 `https://your-gateway.example.com` → 🟡 上线前须替换并配置小程序合法域名（代码内已注释声明）。

## E. 卡点③四项检查（抽查 6 项）

| 项 | 存在性 | 非占位 | 契约吻合 | 测试证据 |
|---|---|---|---|---|
| fetchLessonDetail（api/lessons.ts） | ✅ | ✅ 真实 request 调用 | ✅ §7.2 | lesson-detail.test.ts 13 cases |
| wechatBind（api/auth.ts） | ✅ | ✅ | ✅ §2.2b | bind-form.test.ts 16 cases（40106/40102/40904/40003/40104/40105 文案分支） |
| WechatAuthService.bind（后端） | ✅ | ✅ 完整逻辑：code→openid、40105/40104、40106+退避计数、40102+退避、40904（含 DuplicateKeyException 兜底）、同 openid 幂等、绑定即签发 JWT | ✅ §2.2b 逐条 | WechatAuthServiceTest 5 @Test：绑定成功与 login 口径一致(JWT 解析断言)、40106+5 次后退避 40102、密码错+退避 40102、40904、解绑→重绑，断言真实（jsonPath + DB 回读） |
| fetchAttendance（api/workbench.ts） | ✅ | ✅ | ✅ §11.4 | month-view.test.ts 21 cases |
| 小程序 jest 5 suites | ✅ | — | — | 5 文件共 76 cases（16+13+9+21+17=76），断言均为真实 expect，与宣称 76/76 一致 |
| SourceClientFilter + 操作记录链 | ✅ | ✅ | ✅ §1.5/§0 | — |

- 🟡 小提示：`WechatAuthServiceTest` 实为 MockMvc 集成式用例（类名带 Service 后缀）；40105（未配置 AppID）无独立正向用例（resolver stub 默认 40104 覆盖 40104 路径）。不阻断。

## F. §7.1 端到端链路静态核对

授权绑定（wechat/bind，公开端点，X-Source-Client: miniapp 必带 ✅）→ 今日点课（overview 查询 → complete/partial/leave（reasonType/reasonDetail 必填 ✅）/note、note 40903 回退 update ✅）→ 月度（month-lessons 分页合并 + attendance 汇总/明细/顺延清单 ✅）→ 收费（bills 列表 status 筛选 + bill detail 含 items/deductions/operationLogs ✅）→ 教师信息/续期（teachers/me、auth/refresh 旧 token 换新、wechat/unbind 幂等 ✅）→ 图片上传（files/upload → 返回 id → attachmentIds 绑定 ✅）。

- 链路上每个端点「前端调用 ↔ 后端 @Mapping ↔ 契约」三方一致；写操作来源端 miniapp 经 SourceClientFilter → SourceClientContext → OperationLogService 落 `operation_log.source_client`，静态链路完整 ✅。
- 401 处理：HTTP 401 → 清会话 reLaunch 授权页（契约 §2.2a 单飞刷新在 auth 页以 refreshToken 实现）✅；40003 单独提示「客户端版本异常」✅。

## 阻断清单

- 🔴 阻断：无。
- 🟡 建议：
  1. `course-scheduling-miniapp/utils/request.ts:15` BASE_URL 占位域名，上线前替换并在微信公众平台配置合法域名（代码已注释声明，属交付配置项）。
  2. WorkbenchStatsVO 后端多 3 个契约外字段（legacyPendingCount/deferredPendingCount/pausedStudentCount），契约 §0「未列出字段视为不存在」存在超集漂移，建议补契约或在后续波次收敛。
  3. WechatAuthServiceTest 缺 40105（未配置 AppID）独立正向用例；类名为 Service 实为 API 级用例。
  4. SourceClientFilter 仅校验写方法；当前全端点 POST 等效覆盖，若未来新增 GET 业务端点需同步收紧（与契约 §0「含查询」保持一致）。
  5. api/auth.ts phoneLogin 目前无调用方（前端孤儿函数），不影响运行。

## 结论

端点矩阵 20/20 三方一致，入参、响应类型逐字段对齐，来源端留痕链路完整，卡点③抽查 6 项全部通过（后端 5 用例 + 小程序 5 suites 76 cases 断言真实）。**0 阻断，放行卡点④。**
