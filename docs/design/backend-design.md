# 后端详细设计（backend-design）

> 上游依据：`openspec/changes/course-core-design/design.md`（决策 D1–D13，本文只引用编号不复述理由）、`specs/*/spec.md`、`docs/PRD.md`。
> 配套产物：`docs/design/schema.sql`（DDL，落到 `course-scheduling-server/src/main/resources/db/migration/V1__init_schema.sql`）、`docs/design/api-contract.md`（接口契约）。
> 定位：文件/类/方法级实现锚点。技术基线：Spring Boot 3.4 + Java 21 + MyBatis-Plus + MySQL 8 + Flyway + Spring Security + JWT；单模块 Maven，根包 `com.css`，代码根 `course-scheduling-server/`。

## 1. 工程与包结构

### 1.1 Maven 坐标与依赖（`course-scheduling-server/pom.xml`）

- `groupId=com.css`，`artifactId=course-scheduling-server`，`java.version=21`，`spring-boot-starter-parent=3.4.x`。
- 依赖：`spring-boot-starter-web`、`spring-boot-starter-security`、`spring-boot-starter-validation`、`mybatis-plus-spring-boot3-starter`（3.5.x）、`mysql-connector-j`、`flyway-core`、`flyway-mysql`、`jjwt-api/impl/jackson`（0.12.x）、`lombok`（provided）、`spring-boot-starter-test`、`spring-security-test`。
- 启动类 `com.css.CssApplication`：`@SpringBootApplication`、`@EnableScheduling`；`@PostConstruct` 中 `TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))`（保证 `LocalDate.now()` / `LocalDateTime.now()` 即东八区）。

### 1.2 目录与文件清单

```text
course-scheduling-server/
├─ pom.xml
└─ src/main/
   ├─ java/com/css/
   │  ├─ CssApplication.java
   │  ├─ common/                                  # 公共层：不得反向依赖任何业务包
   │  │  ├─ config/
   │  │  │  ├─ SecurityConfig.java               # 过滤链、BCryptPasswordEncoder、放行路径、401 入口
   │  │  │  ├─ WebMvcConfig.java                 # /uploads/** 静态映射；注册 CurrentTeacher/SourceClient 参数解析器
   │  │  │  ├─ MybatisPlusConfig.java            # 分页插件 PaginationInnerInterceptor(DbType.MYSQL)
   │  │  │  ├─ JacksonConfig.java                # LocalDateTime "yyyy-MM-dd HH:mm:ss"、LocalDate "yyyy-MM-dd"、LocalTime "HH:mm"
   │  │  │  ├─ JwtProperties.java                # @ConfigurationProperties("app.jwt")
   │  │  │  └─ UploadProperties.java             # @ConfigurationProperties("app.upload")
   │  │  ├─ web/
   │  │  │  ├─ ApiResponse.java                  # 统一响应 {code,message,data}
   │  │  │  ├─ PageResult.java                   # 统一分页 {list,total,page,size}
   │  │  │  ├─ ErrorCode.java                    # 错误码枚举（§2.1）
   │  │  │  ├─ BizException.java                 # 业务异常（携带 ErrorCode/message/data）
   │  │  │  ├─ FieldErrorVO.java                 # 字段级错误 {field,message}
   │  │  │  └─ GlobalExceptionHandler.java       # @RestControllerAdvice
   │  │  ├─ security/
   │  │  │  ├─ LoginTeacher.java                 # record LoginTeacher(Long id, String phone)
   │  │  │  ├─ JwtTokenProvider.java             # 签发/解析 JWT
   │  │  │  ├─ JwtAuthenticationFilter.java      # 解析 Bearer → SecurityContext
   │  │  │  ├─ RestAuthenticationEntryPoint.java # HTTP 401 + code 40101 JSON
   │  │  │  ├─ CurrentTeacher.java               # @CurrentTeacher 注解
   │  │  │  ├─ CurrentTeacherArgumentResolver.java
   │  │  │  ├─ SourceClientFilter.java           # 写请求 X-Source-Client 校验 + ThreadLocal
   │  │  │  ├─ SourceClientContext.java          # ThreadLocal<SourceClient>，无请求线程返回 SYSTEM
   │  │  │  └─ SourceClientArgumentResolver.java
   │  │  ├─ enums/
   │  │  │  ├─ CodeEnum.java                     # 接口：String getCode(); String getLabel();
   │  │  │  ├─ LessonStatus.java / LessonStatusView.java(派生展示标签) / LessonOriginType.java / DeductionState.java
   │  │  │  ├─ StudentStatus.java / CourseStatus.java / Gender.java
   │  │  │  ├─ BillStatus.java / BillItemType.java / RefundStatus.java / RefundPendingStatus.java
   │  │  │  ├─ SourceClient.java / OperationObjectType.java / OperationAction.java
   │  │  │  ├─ ScheduleChangeType.java / ScheduleConflictReason.java / BillGenerateAction.java / DeferredOutcome.java
   │  │  ├─ meta/
   │  │  │  ├─ MetaController.java               # POST /api/meta/enums
   │  │  │  ├─ MetaService.java                  # 组装枚举字典（含派生 PAUSED_PENDING、operationAction.objectType）
   │  │  │  └─ vo/EnumItemVO.java                # {code,label,derived?,objectType?}
   │  │  ├─ log/
   │  │  │  ├─ OperationLogger.java              # 唯一写操作记录入口（含附件绑定，§2.4）
   │  │  │  ├─ OperationLogService.java          # 按对象/按学生/全局查询操作记录
   │  │  │  ├─ OperationLogMapper.java / AttachmentMapper.java
   │  │  │  ├─ entity/OperationLog.java / entity/Attachment.java
   │  │  │  ├─ dto/OperationWriteCommand.java / OpMeta.java / LessonNoteCommand.java
   │  │  │  └─ vo/OperationLogVO.java / AttachmentVO.java / OperationLogRow.java
   │  │  ├─ file/
   │  │  │  ├─ FileController.java               # POST /api/files/upload
   │  │  │  ├─ FileService.java                  # 校验、落盘、写 attachment（log_id=null）
   │  │  │  └─ vo/UploadResultVO.java
   │  │  └─ util/
   │  │     ├─ DateTimeUtil.java                 # today()/now() 东八区、YearMonth 解析、月末
   │  │     ├─ MonthUtil.java                    # parseMonth("YYYY-MM") → YearMonth（非法抛 40002）、format
   │  │     └─ MoneyUtil.java                    # 折价四舍五入到分（§4.5）
   │  ├─ auth/
   │  │  ├─ controller/AuthController.java / TeacherController.java
   │  │  ├─ service/AuthService.java / TeacherService.java
   │  │  ├─ mapper/TeacherMapper.java
   │  │  ├─ entity/Teacher.java
   │  │  ├─ dto/RegisterRequest.java / LoginRequest.java / UpdateProfileRequest.java / ChangePasswordRequest.java
   │  │  └─ vo/TeacherVO.java / LoginResultVO.java
   │  ├─ subject/
   │  │  ├─ controller/SubjectController.java
   │  │  ├─ service/SubjectService.java
   │  │  ├─ mapper/SubjectMapper.java
   │  │  ├─ entity/Subject.java
   │  │  └─ vo/SubjectVO.java
   │  ├─ student/
   │  │  ├─ controller/StudentController.java
   │  │  ├─ service/StudentService.java / StudentStateService.java
   │  │  ├─ mapper/StudentMapper.java / StudentPriceMapper.java / CourseMapper.java
   │  │  ├─ entity/Student.java / StudentPrice.java / Course.java
   │  │  ├─ dto/StudentQuery.java / StudentCreateRequest.java / StudentUpdateRequest.java / PriceItemRequest.java
   │  │  │      / StudentPriceUpdateRequest.java / StudentStateRequest.java / StudentReopenRequest.java
   │  │  └─ vo/StudentListItemVO.java / StudentDetailVO.java / StudentPriceVO.java / CourseVO.java / StudentSummaryVO.java
   │  │         / StudentStateResultVO.java / WithdrawSettlementVO.java / OfflineCollectLessonVO.java / RecalculatedBillVO.java / RefundBriefVO.java
   │  ├─ slot/
   │  │  ├─ controller/SlotController.java
   │  │  ├─ service/SlotService.java
   │  │  ├─ mapper/SlotMapper.java
   │  │  ├─ entity/Slot.java
   │  │  ├─ dto/SlotSaveRequest.java / SlotSortRequest.java
   │  │  └─ vo/SlotVO.java
   │  ├─ lesson/
   │  │  ├─ controller/LessonController.java
   │  │  ├─ service/LessonService.java / LessonStateService.java / LessonQuery.java
   │  │  ├─ mapper/LessonMapper.java / LessonNoteMapper.java
   │  │  ├─ entity/Lesson.java / LessonNote.java
   │  │  ├─ dto/LessonQueryParam.java / LessonCompleteRequest.java / LessonPartialRequest.java / LessonLeaveRequest.java
   │  │  │      / LessonCorrectRequest.java / LessonNoteRequest.java
   │  │  └─ vo/LessonListItemVO.java / LessonDetailVO.java / LessonNoteVO.java / LessonActionVO.java
   │  ├─ schedule/
   │  │  ├─ controller/ScheduleController.java
   │  │  ├─ service/ScheduleService.java / ScheduleConflictChecker.java
   │  │  ├─ dto/ScheduleSaveRequest.java / ScheduleChangeRequest.java
   │  │  └─ vo/ScheduleGridVO.java / ScheduleDayVO.java / ScheduleCellVO.java / GridLessonVO.java / PoolStudentVO.java
   │  │         / DeferredCardVO.java / ScheduleSaveResultVO.java / SavedChangeVO.java / ScheduleConflictVO.java
   │  │         / ConflictOccupantVO.java / DeferredSummaryVO.java / DeferredSummaryItemVO.java
   │  ├─ billing/
   │  │  ├─ controller/BillController.java / RefundController.java / RefundPendingController.java
   │  │  ├─ service/BillingService.java / BillService.java / RefundService.java / RefundPendingService.java / SettlementJob.java
   │  │  ├─ mapper/BillMapper.java / BillItemMapper.java / BillDeductionMapper.java / RefundMapper.java / RefundItemMapper.java / RefundPendingMapper.java
   │  │  ├─ entity/Bill.java / BillItem.java / BillDeduction.java / Refund.java / RefundItem.java / RefundPending.java
   │  │  ├─ dto/BillQuery.java / BillMarkPaidRequest.java / BillRevokeRequest.java / RefundQuery.java / RefundMarkRequest.java
   │  │  │      / RefundPendingQuery.java / RefundPendingTransferRequest.java
   │  │  └─ vo/BillListItemVO.java / BillDetailVO.java / BillItemVO.java / BillDeductionVO.java / RefundListItemVO.java
   │  │         / RefundDetailVO.java / RefundItemVO.java / RefundPendingVO.java / BillGenerateResultVO.java / BillGenerateEntryVO.java
   │  │         / SettlementResultVO.java
   │  ├─ dashboard/
   │  │  ├─ controller/DashboardController.java
   │  │  ├─ service/DashboardService.java
   │  │  ├─ mapper/DashboardMapper.java
   │  │  └─ vo/DashboardStatsVO.java
   │  └─ workbench/
   │     ├─ controller/WorkbenchController.java
   │     ├─ service/WorkbenchService.java
   │     └─ vo/WorkbenchOverviewVO.java / WorkbenchStatsVO.java / WorkbenchLessonVO.java / WorkbenchLessonListVO.java / WorkbenchMissedVO.java
   └─ resources/
      ├─ application.yml
      ├─ db/migration/V1__init_schema.sql          # 原样复制 docs/design/schema.sql
      ├─ db/migration/V2__seed_subject.sql         # 语文学科种子数据
      └─ mapper/                                   # 仅放复杂 SQL 的 XML（可选）：LessonMapper.xml、DashboardMapper.xml
```

### 1.3 分层与依赖规则

- `controller` 只做参数绑定/校验注解触发/调用本包 service/包装 `ApiResponse.ok(...)`，不写业务判断，不直接注入其他包 mapper。
- `service` 承担校验编排、事务边界（`@Transactional(rollbackFor = Exception.class)`）、调用 `OperationLogger`；可注入本包 mapper、其他业务包的 service/mapper（同进程同事务直调，D1）、common 组件。
- `common` 不 import 任何业务包（`auth/subject/student/slot/lesson/schedule/billing/dashboard/workbench`）；`common` 的 Mapper 允许在 SQL 中 JOIN 业务表（如 `operation_log` 关联 `teacher` 取 `actor_name`），不产生 Java 依赖。
- 枚举落库一律用 `String code`；实体状态字段为 `String`，在 service 内用枚举 `of(code)` 转换；实体用 Lombok `@Data` + MyBatis-Plus `@TableName` / `@TableId(type = IdType.AUTO)`；请求 DTO 与响应 VO 用 Java `record`（`record` 字段与 api-contract 字段名一致）。
- 校验分两级：DTO 上的 Jakarta Validation（`@NotBlank` / `@Size` / `@Pattern` / `@Min` / `@Max` / `@Valid` / `@NotEmpty`）→ `40001`；跨字段/业务校验在 service 内抛 `BizException`。

---

## 2. 公共层设计

### 2.1 统一响应、错误码、异常

```java
public record ApiResponse<T>(int code, String message, T data) {
    public static <T> ApiResponse<T> ok(T data) { return new ApiResponse<>(0, "ok", data); }
    public static <T> ApiResponse<T> fail(ErrorCode ec, String message, T data) { ... }
}
public record PageResult<T>(List<T> list, long total, int page, int size) { }
public class BizException extends RuntimeException {
    private final ErrorCode errorCode; private final Object data; // data 仅 40001 携带 List<FieldErrorVO>
    public static BizException of(ErrorCode ec) / of(ErrorCode ec, String msg) / param(String field, String msg) / notFound() / notFound(String what);
    public static BizException fieldErrors(List<FieldErrorVO> errors);
}
```

`ErrorCode` 枚举（`code, defaultMessage, httpStatus`）：`0` 不在此枚举；`40001..40005`、`40101`(HTTP 401)、`40102`、`40103`、`40401`、`40901..40903`、`42201..42210`、`50000`，取值与中文默认文案严格按 `api-contract.md §1.2`。常用静态实例命名：`PARAM_INVALID(40001)`、`DATE_FORMAT_INVALID(40002)`、`SOURCE_CLIENT_INVALID(40003)`、`BODY_UNREADABLE(40004)`、`UPLOAD_INVALID(40005)`、`UNAUTHENTICATED(40101, 401)`、`LOGIN_FAILED(40102)`、`OLD_PASSWORD_WRONG(40103)`、`NOT_FOUND(40401)`、`PHONE_EXISTS(40901)`、`PRICE_DUPLICATE(40902)`、`NOTE_EXISTS(40903)`、`STATE_NOT_ALLOWED(42201)`、`LESSON_TIME_RANGE(42202)`、`SCHEDULE_READONLY(42203)`、`LESSON_BILLED_CANNOT_CANCEL(42204)`、`DOC_STATUS_NOT_ALLOWED(42205)`、`STUDENT_STATUS_NOT_ALLOWED(42206)`、`CORRECTION_NOT_ALLOWED(42207)`、`DEDUCTION_ALREADY_BILLED(42208)`、`DEFERRED_ALREADY_HANDLED(42209)`、`PRICE_MISSING(42210)`、`INTERNAL_ERROR(50000)`。
`teacher-agent-assistant` 另增助手错误码（全部 HTTP 200，位于 `INTERNAL_ERROR` 之前，见 §10.5）：`AGENT_DISABLED(42401)`、`AGENT_RUN_BUSY(42402)`、`AGENT_QUOTA_EXCEEDED(42403)`、`AGENT_MODEL_UNAVAILABLE(42404)`、`AGENT_ACTION_STALE(42405)`、`AGENT_ACTION_EXPIRED(42406)`、`AGENT_ACTION_INVALID(42407)`、`AGENT_EXECUTION_RETRYABLE(42408)`、`AGENT_RUN_STEP_LIMIT(42409)`、`AGENT_RUN_TIMEOUT(42410)`、`AGENT_RUN_INTERRUPTED(42411)`、`AGENT_CLIENT_REQUEST_CONFLICT(42412)`、`AGENT_CONVERSATION_AREA_MISMATCH(42413)`；不重编号既有错误码。

`GlobalExceptionHandler` 处理顺序与映射：

| 异常 | 返回 |
|---|---|
| `BizException` | HTTP = `errorCode.httpStatus`（仅 40101 为 401，其余 200），`{code, message, data}` |
| `MethodArgumentNotValidException` / `BindException` / `ConstraintViolationException` | 200 + `40001`，`data.fieldErrors` 逐字段列出 |
| `MissingServletRequestParameterException` / `MethodArgumentTypeMismatchException` | 200 + `40001`（`month`/日期类参数 → `40002` 由 service 解析时抛） |
| `HttpMessageNotReadableException` | 200 + `40004` |
| `MaxUploadSizeExceededException` | 200 + `40005` |
| 其他 `Exception` | 记录 error 日志；200 + `50000`，不泄漏堆栈 |

### 2.2 枚举与字典接口

- `CodeEnum { String getCode(); String getLabel(); }`；每个枚举实现该接口并提供 `static X of(String code)`（非法 code 抛 `BizException(40001)`）与 `static String labelOf(String code)`（找不到返回原 code 或 null）。
- `LessonStatus`：`PENDING/COMPLETED/PARTIAL/DEFERRED_PENDING/DEFERRED_SCHEDULED/RESCHEDULED/LEAVE/CANCELLED`；`LessonStatusView.labelOf(status, pausedPending)` 返回「暂停待排」或状态中文（`PAUSED_PENDING` 为派生展示码，不定义在 `LessonStatus` 内，仅 `MetaService` 字典追加 `{code:"PAUSED_PENDING", label:"暂停待排", derived:true}`，列表筛选解析时特判）。
- `OperationAction`：每个常量带 `code, label, OperationObjectType objectType`（清单与 from→to 见 `api-contract.md §1.7.12`）。
- `MetaController`：
  ```java
  @RestController @RequestMapping("/api/meta")
  public class MetaController {
      @GetMapping("/enums") public ApiResponse<Map<String, List<EnumItemVO>>> enums(); // 调 MetaService.dictionary()
  }
  ```
  `MetaService.dictionary()` 返回 `LinkedHashMap`，键顺序固定：`lessonStatus, studentStatus, courseStatus, billStatus, billItemType, refundStatus, refundPendingStatus, originType, deductionState, sourceClient, objectType, operationAction, gender, scheduleChangeType, scheduleConflictReason, billGenerateAction, deferredOutcome`；`MetaService.items()` 单测保证每个枚举 code 与 label 一一对应、无重复。

### 2.3 鉴权、当前教师、来源端

- `JwtProperties`：`app.jwt.secret`（≥32 字节）、`app.jwt.expire-minutes`（默认 10080 = 7 天）。
- `JwtTokenProvider`：`String generate(Long teacherId, String phone)`（HS256，`sub=teacherId`，`phone` claim，`iat/exp`）；`LoginTeacher parse(String token)`（签名错误/过期/格式错抛 `JwtException`）。
- `JwtAuthenticationFilter extends OncePerRequestFilter`：读 `Authorization: Bearer `；解析成功则 `SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(loginTeacher, null, List.of()))`；失败/缺失不抛异常、清空上下文，由 `RestAuthenticationEntryPoint` 输出 HTTP 401 + `{"code":40101,"message":"未登录或登录已失效","data":null}`。
- `SecurityConfig`：`SessionCreationPolicy.STATELESS`、`csrf.disable()`、`httpBasic/formLogin.disable()`；`authorizeHttpRequests`：`POST /api/auth/register`、`POST /api/auth/login`、`GET /uploads/**`、`/error` permitAll，其余 `/api/**` authenticated；`exceptionHandling().authenticationEntryPoint(restAuthenticationEntryPoint)`；`addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)`、`addFilterAfter(sourceClientFilter, JwtAuthenticationFilter.class)`；`PasswordEncoder = new BCryptPasswordEncoder()`。
- `SourceClientFilter`（本工程注册为 bean 时注意避免被 Servlet 容器重复注册：用 `FilterRegistrationBean#setEnabled(false)` 或在 SecurityConfig 内 `new` 实例）：对 `POST`（当前全部 `/api` 接口统一为 POST，过滤器仍兼容 PUT/PATCH/DELETE）请求读取 `X-Source-Client`，映射 `SourceClient.ofHeader(code)`（仅接受 `web-admin`/`web-workbench`/`miniapp`，不接受 `system`）；非法/缺失 → 直接写 HTTP 200 JSON `{"code":40003,...}` 并返回；合法 → `SourceClientContext.set(client)` + request attribute，`finally` 中 `SourceClientContext.clear()`。静态资源 `/uploads/**` 为 GET，不要求也不设置。
- `@CurrentTeacher LoginTeacher teacher`：`CurrentTeacherArgumentResolver` 从 `SecurityContextHolder` 取 principal，缺失抛 `BizException(UNAUTHENTICATED)`（正常被过滤器拦截，不会到这里）。
- `SourceClient source`（Controller 写接口参数）：`SourceClientArgumentResolver` 从 request attribute 取，缺失抛 `BizException(SOURCE_CLIENT_INVALID)`。
- 账号与 JWT 有效期：不维护令牌黑名单（无状态）；修改密码后旧令牌在过期前仍有效（第一版接受，见 `api-contract.md §2.5`）。

### 2.4 OperationLogger 与附件

```java
// com.css.common.log.dto
public record OpMeta(String remark, List<Long> attachmentIds) { public static OpMeta empty(); }
public record LessonNoteCommand(String content, String homework, String feedback) {
    public boolean isBlank(); // 三项均 null/空串
}
public record OperationWriteCommand(
    Long teacherId, Long studentId,
    OperationObjectType objectType, Long objectId, OperationAction action,
    String fromStatus, String toStatus,       // 存 code；新增类 fromStatus=null
    String remark, String extra,              // extra 为 JSON 字符串或 null
    List<Long> attachmentIds, SourceClient sourceClient) { }

// com.css.common.log.OperationLogger
@Transactional(propagation = Propagation.MANDATORY)   // 必须加入调用方事务（D5/D10：回滚不留记录）
public Long write(OperationWriteCommand cmd);
```

`write` 实现步骤：
1. 校验 `sourceClient != null`（否则用 `SourceClientContext.current()`；仍为 null 抛 `IllegalStateException`）；`remark` 截断到 500 字符内（超长前置由 DTO 校验，内部调用方自行保证）。
2. `operationLogMapper.insert(OperationLog)`：`createdAt = LocalDateTime.now()`（东八区默认时区）、`actorId = cmd.teacherId()`（系统任务同样写数据所属教师 ID）、`studentId` 必填（所有操作记录对象都归属于某个学生；由调用方传入）、`traceId = TraceContext.get()`（普通请求/未设置时为 NULL，仅服务端上下文，不接受外部参数，见 §10.3）。
3. 若 `attachmentIds` 非空：去重；`size > 3` → `BizException(40001,"最多上传 3 张图片")`；调用
   ```java
   int bound = attachmentMapper.bindToLog(logId, teacherId, distinctIds);
   // SQL: UPDATE attachment SET log_id=#{logId} WHERE id IN (...) AND teacher_id=#{teacherId} AND log_id IS NULL
   ```
   `bound != distinctIds.size()` → 抛 `BizException(NOT_FOUND)`（附件不存在/非本人/已被绑定），外层事务回滚，操作记录不残留。
4. 返回 `logId`。

`OperationLogService`：
```java
public List<OperationLogVO> listByObject(OperationObjectType type, Long objectId, Long teacherId); // 倒序，详情内嵌用
public PageResult<OperationLogVO> pageByStudent(Long studentId, Long teacherId, OperationObjectType filter, int page, int size);
public PageResult<OperationLogVO> pageGlobal(OperationLogQuery q); // 全局组合筛选，teacherId 由登录态传入
```

全局查询走 `OperationLogMapper.selectRowsFiltered` / `countRowsFiltered`（同一套过滤条件与 `teacher_id` 隔离），`LEFT JOIN student` 带出 `student_name` 并带出已落库的 `trace_id`；`keyword` 对 `remark` 做 LIKE 匹配并转义 `%`/`_`/`\`，时间范围按东八区自然日闭区间；对外端点为 `GlobalOperationLogController` 的 `POST /api/operation-logs`。改单价（`StudentService.updatePrice`）在同事务内调用 `OperationLogger.write` 写 `STUDENT_PRICE_UPDATE`，`extra` 记原/新单价。
- 查询走 `OperationLogMapper`（`selectRows` 自定义 SQL `LEFT JOIN teacher` 取 `actor_name`；`EXTRA` 字符串用 Jackson 解析为 `Map<String,Object>` 放 `OperationLogVO.extra`，解析失败置 `null`）；附件按 `log_id IN (...)` 批量查 `attachment` 组装 `AttachmentVO{id,url}`；标签通过各枚举 `labelOf` 计算（对象类型对应的状态枚举：LESSON→LessonStatus、BILL→BillStatus、REFUND→RefundStatus、REFUND_PENDING→RefundPendingStatus、STUDENT→StudentStatus）。

`FileService` / `FileController`：
```java
@Transactional(rollbackFor = Exception.class)
public UploadResultVO upload(MultipartFile file, Long teacherId);   // 40005 类型/大小非法；40001 空文件
```
步骤：非空校验 → `size ≤ app.upload.max-file-size`（5MB）→ 取原始文件名扩展名转小写 ∈ `{jpg,jpeg,png,webp,gif}` 且 `contentType` 以 `image/` 开头 → `dir = {app.upload.dir}/{yyyy}/{MM}`，`Files.createDirectories` → 存储名 `UUID.randomUUID() + "." + ext` → `file.transferTo(path)`（不信任原始文件名，防路径穿越）→ 插入 `attachment(teacher_id, log_id=NULL, url="/uploads/{yyyy}/{MM}/{name}", original_name, content_type, size_bytes)` → 返回 `UploadResultVO(id, url, originalName, sizeBytes)`。
`WebMvcConfig.addResourceHandlers("/uploads/**").addResourceLocations("file:" + Paths.get(uploadDir).toAbsolutePath() + File.separator)`。

---

## 3. 业务包类与方法设计

> 所有 `throws` 列出的均为 `BizException`（其余 JVM 异常由全局处理器兜底）。`@Transactional` 标注在 service 写方法上（`rollbackFor = Exception.class`）。

### 3.1 auth 包

```java
public class AuthService {
    public LoginResultVO register(RegisterRequest req, SourceClient source); // 40901 手机号已注册
    public LoginResultVO login(LoginRequest req, SourceClient source);       // 40102 手机号或密码错误
}
public class TeacherService {
    public TeacherVO getMe(Long teacherId);                                  // 40401
    public TeacherVO updateProfile(Long teacherId, UpdateProfileRequest req);// 保存后 profileCompleted=true
    public void changePassword(Long teacherId, ChangePasswordRequest req);   // 40103 原密码错误；新密码≠旧密码
}
```
- `register`：`phone` 查重（`uk_teacher_phone`，捕获 `DuplicateKeyException` 也转 `40901`）→ `passwordEncoder.encode(password)` → `profileCompleted = !name.isBlank() && !city.isBlank()` → insert → `jwtTokenProvider.generate` → 返回 `LoginResultVO(token, TeacherVO)`。
- `login`：按手机号查教师（不存在或 `!matches` 统一抛 `40102`）→ 更新 `last_login_at` → 签发 token。
- `AuthController`：`POST /api/auth/register`、`POST /api/auth/login`（不注入 `@CurrentTeacher`，注入 `SourceClient`）；`TeacherController`：`POST /api/teachers/me`、`POST /api/teachers/me/profile`、`POST /api/teachers/me/password`、`POST /api/teachers/me/delete`。

### 3.2 subject 包

```java
public class SubjectService {
    public List<SubjectVO> list(Long teacherId, boolean enabledOnly);
        // 查 subject（enabledOnly 过滤）按 sort_order,id；再按学科统计当前教师 在读/暂停 学生的课程数（studentCount）
        // 与 student_price 的 min/max（priceMin/priceMax，分，无则 null）
    public Subject getExistingOrThrow(Long subjectId);          // 40401
    public Subject getEnabledOrThrow(Long subjectId);           // 40401 不存在；42201 已停用
}
```
`SubjectController`：`POST /api/subjects?enabledOnly=`（校验 teacherId 只来自令牌）。

### 3.3 student 包

```java
public class StudentService {
    public PageResult<StudentListItemVO> page(Long teacherId, StudentQuery q);
    public StudentDetailVO detail(Long teacherId, Long studentId);
    public StudentDetailVO create(Long teacherId, StudentCreateRequest req);      // 40401/40902/42201
    public StudentDetailVO update(Long teacherId, Long studentId, StudentUpdateRequest req);
    public StudentPriceVO updatePrice(Long teacherId, Long studentId, Long subjectId, StudentPriceUpdateRequest req); // 40401
    @Transactional(rollbackFor = Exception.class)
    public StudentStateResultVO withdraw(Long teacherId, SourceClient source, Long studentId, StudentStateRequest req); // 42206
    public Student assertOwned(Long teacherId, Long studentId);                   // 40401：EXISTS course(teacher_id, student_id)
}

public class StudentStateService {
    public StudentStateResultVO close(Long teacherId, SourceClient source, Long studentId, StudentStateRequest req);  // 42206
    public StudentStateResultVO pause(Long teacherId, SourceClient source, Long studentId, StudentStateRequest req);  // 42206
    public StudentStateResultVO resume(Long teacherId, SourceClient source, Long studentId, StudentStateRequest req); // 42206
    public StudentStateResultVO reopen(Long teacherId, SourceClient source, Long studentId, StudentReopenRequest req); // 42206/40401/42201
}
```
- 归属：`assertOwned` = `courseMapper.exists(teacher_id = ? AND student_id = ?)`，否则 `40401`；列表分页用 `studentMapper.selectPageByTeacher(teacherId, keyword, grade, status, page)`（自定义 SQL：`SELECT DISTINCT s.* FROM student s JOIN course c ON c.student_id = s.id WHERE c.teacher_id = #{teacherId} ... ORDER BY s.id DESC`），再按学生批量查 `student_price JOIN subject` 组 `prices`。
- `create`：DTO 校验（`name`、`grade`、`prices` 非空；`prices` 内 `subjectId` 不允许重复 → `40001`）；逐学科 `subjectService.getEnabledOrThrow`；insert `student(status=ACTIVE)` → 每学科 insert `student_price` 与 `course(teacherId, studentId, subjectId, ACTIVE, round=1)`。`40902` 由唯一键兜底（正常路径先查重抛）。
- `update`：只更新档案列；不得改 `status`。
- `updatePrice`：校验 `student_price(student_id, subject_id)` 存在（否则 `40401`）；更新 `unit_price`；不触碰 `bill_item`。
- `detail`：`summary` 用 `LessonMapper.selectCount` + `LessonQuery` 常量方法统计（`taughtCount = count(taught)`、`pendingCount = count(status=PENDING)`、`pausedPendingCount = count(status=PENDING AND paused_pending=1)`、`deferredPendingCount = count(status=DEFERRED_PENDING)`、`liveLessonCount = count(live)`），全部限定 `student_id + teacher_id`。

`StudentStateService` 四个状态动作实现要点：
- **close**：`@Transactional`；`assertOwned` + 加载 student；`status == ACTIVE` 否则 `42206`；`student.status=CLOSED`；`courseMapper.update(status=CLOSED where teacher_id=? and student_id=? and status=ACTIVE)`；写 `STUDENT_CLOSE`（`ACTIVE→CLOSED`，`OpMeta` 绑定附件）。不触碰课次/账单。
- **pause**：`@Transactional`；`ACTIVE → PAUSED`；查该生 `status=PENDING AND paused_pending=0` 课次（`LessonQuery`），逐条 `LessonStateService.markPausePending`（置 `paused_pending=1`，写 `LESSON_PAUSE_PENDING`）；写 `STUDENT_PAUSE`；课程不变。
- **resume**：`@Transactional`；`PAUSED → ACTIVE`；查该生 `status=PENDING AND paused_pending=1` 课次，逐条 `LessonStateService.resumePausedToDeferred`（清 `paused_pending=0`、`status=DEFERRED_PENDING`、`lesson_date=null`、`belong_month` 不变、保留 `bill_id`，写 `LESSON_PAUSE_RESUME`）；写 `STUDENT_RESUME`。
- **reopen**：`@Transactional`；`WITHDRAWN → ACTIVE` 否则 `42206`；请求 `prices` 逐学科 `getEnabledOrThrow` → upsert `student_price.unit_price`（按当天单价）→ `round = select coalesce(max(round),0)+1 from course where student_id=? and subject_id=?`，insert 新 `course(ACTIVE, round)`；写 `STUDENT_REOPEN`（`WITHDRAWN→ACTIVE`）。不动旧账单/退费单/课次。
- `close/pause/resume` 的 `StudentStateResultVO`：`courseIds` = 该生当前课程 ID 列表（close 时为被置 CLOSED 的课程）；`affectedLessonCount` = 本动作触碰的课次数（close=0，pause/resume=对应课次数）；`settlement=null`。

#### 3.3.1 `StudentService.withdraw` 退课结算算法（D9，单事务）

入参：`teacherId, source, studentId, req(remark, attachmentIds)`；返回 `StudentStateResultVO`（`settlement` 非空，主对象日志 `STUDENT_WITHDRAW` 绑定 `req.remark/attachmentIds`）。

1. `assertOwned` + 加载 student；`status ∈ {ACTIVE, PAUSED}` 否则 `42206`。`fromStatus` 记录原状态。
2. **逐张结算收费单**：查该生 `bill` 中 `status != CANCELLED`（`UNPAID`/`PAID`），按 `month ASC, id ASC` 遍历。对每张 bill：
   - 读取该单 `bill_item` 行；对每个 `(subject_id, source_month)` 行计算：`计费节数 = item.lesson_count`；`已上节数(line) = count(lesson where bill_id=bill.id and status IN TAUGHT and course.subject_id=subject_id and belong_month=item.source_month)`（已上课次必有日期，`belong_month` 即上课日期所在月；用 `LessonQuery.taught`）；`未上节数(line) = max(0, 计费节数 − 已上节数(line))`。按学科汇总：`subjectBilled += 计费节数`、`subjectTaught(line)`、`subjectUnbilled += 未上节数(line)`；单价快照 `item.unit_price`（同科目不同行各自按行单价计算退费）。
   - **`bill.status == PAID`**：对每个明细行，`未上节数(line) > 0` 则生成退费明细草稿 `{subjectId, lessonCount = 未上节数(line), unitPrice = item.unit_price, subtotal = 未上节数 × 单价}`；若合计 `totalAmount > 0` → 调 `RefundService.createRefund(...)` 生成 `refund(PENDING_REFUND, refund_date=null, remark="学生退课，结算未上 N 节")` + `refund_item`，写 `REFUND_GENERATE`（`null→PENDING_REFUND`，`objectType=REFUND`，remark 含原收费单月份与金额）；`totalAmount == 0` 不生成。原收费单金额/明细不改。记录 `settlement.refunds`。
   - **`bill.status == UNPAID`**：`已上总数 = Σ已上节数(line)`。
     - `已上总数 == 0`：`bill.status = CANCELLED`（`total_amount` 保持原值作为留痕，不改明细），写 `BILL_CANCEL`（`UNPAID→CANCELLED`，remark「退课取消：已上 0 节」）；加入 `settlement.cancelledBillIds`。
     - `已上总数 > 0`：逐 `bill_item` 行重算：`lesson_count = 已上节数(line)`、`subtotal = 已上节数(line) × unit_price`（未上不再收，行保留）；若 `lesson_count == 0` 该行 `lesson_count=0, subtotal=0`；`deductionTotal = Σ该单 bill_deduction.deduction_amount`；`newTotal = max(0, Σsubtotal − deductionTotal)`；更新 bill（`total_amount = newTotal`，`status` 保持 `UNPAID`，`paid_date=null`）；写 `BILL_WITHDRAW_RECALC`（`UNPAID→UNPAID`，`extra={"oldTotalAmount":...,"newTotalAmount":...,"taughtCount":...}`）；加入 `settlement.recalculatedBills`（含重算后的 `items`）。
3. **未计费课次（`bill_id IS NULL`）**：查该生 `bill_id IS NULL AND status IN DATED_ACTIVE`（`PENDING` 含暂停待排、`COMPLETED`、`PARTIAL`）的课次；其中 `status IN TAUGHT`（`COMPLETED`/`PARTIAL`）的按学科取当前 `student_price.unit_price`（不存在抛 `42210`）生成 `settlement.offlineCollectLessons{lessonId, lessonDate, subjectId, subjectName, unitPrice}`——提示教师按当前单价线下向家长收取，不进系统账务；未上的不产生收费；`bill_id IS NULL` 的 `DEFERRED_PENDING` 不提示收费（仅随第 6 步作废）。写入 `STUDENT_WITHDRAW` 主日志的 `remark` 摘要（若请求未填 remark，自动生成摘要「退课结算：生成退费单 N 张；线下收取课次 M 节」）。
4. **未入账折价转未挂账退款**：查该生 `deduction_state = PENDING AND deduction_amount > 0` 的课次，逐条调 `RefundPendingService.createForLesson(lesson, source)`（条件更新 `deduction_state='PENDING' → 'UNBILLED_REFUND'`，成功才 insert `refund_pending`（`source_month = lesson.belong_month`、`amount = deduction_amount`）并写 `REFUND_PENDING_GENERATE`）；收集新 `refund_pending.id` 到 `settlement.refundPendingIds`。
5. **全部活记录作废**：查该生 `status IN LIVE`（`PENDING` 含暂停待排、`COMPLETED`、`PARTIAL`、`DEFERRED_PENDING`），逐条调 `LessonStateService.voidForWithdraw(lesson, source, "退课作废")`：`status=CANCELLED`、`paused_pending=0`、写 `LESSON_WITHDRAW_CANCEL`（`from=原状态`，若原为未计费已上课次在 remark 注明线下收取提示）；累计 `voidedLessonCount`。
6. **课程 / 学生 / 主日志**：`course` 该生 `ACTIVE → CLOSED`；`student.status = WITHDRAWN`；写 `STUDENT_WITHDRAW`（`fromStatus=原状态 → WITHDRAWN`，`OpMeta(remark 或系统摘要, attachmentIds)`，`extra={"refundCount":n,"voidedLessonCount":m,"offlineCollectCount":k,"refundPendingCount":r}`）。
7. 返回 `StudentStateResultVO(studentId, fromStatus, toStatus=WITHDRAWN, courseIds=原 ACTIVE 课程ID, affectedLessonCount=voidedLessonCount, settlement)`。

事务与一致性：以上 1–6 全部在 `withdraw` 的单个事务内；任一步异常整体回滚（不产生半结算状态）。

### 3.4 slot 包

```java
public class SlotService {
    public List<SlotVO> list(Long teacherId);                                // sort_order ASC, id ASC
    public SlotVO create(Long teacherId, SlotSaveRequest req);               // 40001 startTime>=endTime 等
    public SlotVO update(Long teacherId, Long slotId, SlotSaveRequest req);  // 40401；不改历史课次快照
    public void delete(Long teacherId, Long slotId);                         // 40401；不改历史课次
    public List<SlotVO> sort(Long teacherId, SlotSortRequest req);           // 40001 slotIds 非本人全集排列
    public Slot assertOwned(Long teacherId, Long slotId);                    // 40401
    public int plannedMinutes(LocalTime start, LocalTime end);               // Duration.between 分钟
}
```
`SlotVO.plannedMinutes = Duration.between(startTime, endTime).toMinutes()`；`create` 的 `sortOrder = max(sort_order)+1`（无则 1）；`sort` 按数组下标重写 `sort_order = index+1`（逐条 update），返回重排后的列表。

### 3.5 lesson 包

#### 3.5.1 `LessonQuery`（活/未上/已上统一口径，Risks 对应）

```java
public final class LessonQuery {
    public static final List<String> LIVE         = List.of("PENDING","COMPLETED","PARTIAL","DEFERRED_PENDING");
    public static final List<String> DATED_ACTIVE = List.of("PENDING","COMPLETED","PARTIAL");
    public static final List<String> TAUGHT       = List.of("COMPLETED","PARTIAL");
    public static final List<String> UNTAUGHT     = List.of("PENDING","DEFERRED_PENDING"); // 暂停待排=PENDING+paused_pending=1
    public static final List<String> DEAD         = List.of("DEFERRED_SCHEDULED","RESCHEDULED","LEAVE","CANCELLED");

    public static <W extends LambdaQueryWrapper<Lesson>> W live(W w);         // in(Lesson::getStatus, LIVE)
    public static <W extends LambdaQueryWrapper<Lesson>> W dead(W w);
    public static <W extends LambdaQueryWrapper<Lesson>> W datedActive(W w);
    public static <W extends LambdaQueryWrapper<Lesson>> W taught(W w);
    public static <W extends LambdaQueryWrapper<Lesson>> W untaught(W w);
    public static LambdaQueryWrapper<Lesson> occupyingCell(Long teacherId, LocalDate date, Long slotId); // datedActive + teacher + date + slot
    public static LambdaQueryWrapper<Lesson> studentOnDate(Long teacherId, Long studentId, LocalDate date); // datedActive + teacher + student + date
    public static LambdaQueryWrapper<Lesson> byBillLive(Long billId);         // live + bill_id
    public static boolean isLive(String status) / isTaught(String status) / isDatedActive(String status);
}
```
所有读取课次的入口（列表、统计、计费、退课、看板、工作台、排课网格）必须经 `LessonQuery` 常量方法过滤，不得手写状态字符串列表；`LessonQueryTest` 覆盖各状态组合。

#### 3.5.2 `LessonStateService` 合法流转表（D2/D5）

常量价格解析与辅助：
```java
public class LessonStateService {
    // 注入 LessonMapper, LessonNoteMapper, CourseMapper, StudentMapper, SlotMapper?, BillItemMapper, StudentPriceMapper, OperationLogger
    public Lesson createOnSchedule(Long teacherId, Course course, LocalDate date, Slot slot, SourceClient source, String remark);
    public Lesson complete(Lesson lesson, SourceClient source, OpMeta meta, LessonNoteCommand note);
    public Lesson partial(Lesson lesson, SourceClient source, OpMeta meta, int actualMinutes, LessonNoteCommand note);
    public DeferredResult leave(Lesson lesson, SourceClient source, OpMeta meta);              // record DeferredResult(Lesson original, Lesson deferred)
    public CorrectResult correctToLeave(Lesson lesson, SourceClient source, OpMeta meta, LessonNoteCommand note);
    public CorrectResult correctToCompleted(Lesson lesson, SourceClient source, OpMeta meta, LessonNoteCommand note);
    public CorrectResult correctToPartial(Lesson lesson, SourceClient source, OpMeta meta, int actualMinutes, LessonNoteCommand note);
    public RescheduleResult reschedule(Lesson lesson, LocalDate toDate, Slot toSlot, SourceClient source, OpMeta meta); // record RescheduleResult(Lesson original, Lesson newLesson)
    public Lesson defer(Lesson lesson, SourceClient source, OpMeta meta);                       // 返回新 DEFERRED_PENDING 记录
    public Lesson cancelUnbilled(Lesson lesson, SourceClient source, OpMeta meta);              // 返回已作废的原课次
    public MakeupResult makeupFromDeferred(Lesson originDeferred, LocalDate date, Slot slot, Course activeCourse, SourceClient source, OpMeta meta);
    public void markPausePending(Lesson lesson, SourceClient source);
    public DeferredResult resumePausedToDeferred(Lesson pausedLesson, SourceClient source);     // 返回 original=原记录(已转DEFERRED_PENDING), deferred=同记录
    public void voidForWithdraw(Lesson lesson, SourceClient source, String reason);
    private int resolveDeductionUnitPrice(Lesson lesson);   // 见下
    private void saveOrUpdateNote(Long lessonId, LessonNoteCommand note, boolean updateIfExists);
}
```
`resolveDeductionUnitPrice(lesson)` 规则（`42210` 若取不到）：
- `lesson.billId != null`：取 `bill_item` 中 `bill_id = lesson.billId` 且 `subject_id = course.subjectId` 的行，优先 `item_type='NORMAL'`，否则任一行，返回其 `unit_price`（单价快照）。
- `lesson.billId == null`：取该生该学科当前 `student_price.unit_price`。

合法流转表（方法即唯一入口，任何状态流转必须经此表；每一行在同一事务内由 `OperationLogger.write` 写日志，`studentId` 取课次学生）：

| # | 方法 | 允许前置状态（其余一律抛错） | 结果状态 | 课次行变更（本行） | 新建/关联行 | 操作记录（action: from→to, 归属对象） |
|---|---|---|---|---|---|---|
| 1 | `createOnSchedule` | —（排课新增） | 新行 `PENDING` | `lesson_date=date`；`slot_id/slot_name/slot_start/slot_end/planned_minutes` 取当前 `Slot`；`bill_id=null`；`origin_type=NEW`；`origin_lesson_id=null`；`paused_pending=0`；`deduction_state=null`；`belong_month = date 的 YYYY-MM`；`course_id` 为该生该学科 `ACTIVE` 课程 | — | `LESSON_CREATE`：null→PENDING（新课后次本身）。`remark` 由调用方给定（如「排课新增」） |
| 2 | `complete` | `PENDING` 且 `paused_pending=0`（否则 `42201`） | `COMPLETED` | `status=COMPLETED`；`actual_minutes=planned_minutes`；`short_minutes=0`；`deduction_state=null`；`deduction_amount=0` | `lesson_note`：`note` 非空且非全空时 insert（已存在则 update） | `LESSON_COMPLETE`：PENDING→COMPLETED（`OpMeta` 备注/附件；`extra={"actualMinutes":planned}`） |
| 3 | `partial` | 同 #2；`1 ≤ actualMinutes < planned_minutes`（否则 `40001`） | `PARTIAL` | `status=PARTIAL`；`actual_minutes=actual`；`short_minutes=planned−actual`；`deduction_amount=MoneyUtil.deduction(short, planned, resolveDeductionUnitPrice(lesson))`；`deduction_state=PENDING` | `lesson_note` 同 #2 可选 insert/update | `LESSON_PARTIAL`：PENDING→PARTIAL（`OpMeta`；`extra={"actualMinutes":..,"shortMinutes":..,"deductionAmount":..}`） |
| 4 | `leave` | `PENDING` 且 `paused_pending=0`（否则 `42201`） | 原 `LEAVE` + 新 `DEFERRED_PENDING` | 原：`status=LEAVE`；`actual_minutes=null`；`short_minutes=0`；`deduction_state=null`。新：`lesson_date=null`；`slot_id/slot_* / planned_minutes` 复制原课次快照；`bill_id=原.bill_id`；`origin_type=DEFER`；`origin_lesson_id=原.id`；`paused_pending=0`；`belong_month=原.belong_month`；`deduction_state=null`；`remark=""` | 新增 1 条 `DEFERRED_PENDING` | 原：`LESSON_LEAVE`：PENDING→LEAVE（`OpMeta` 备注/附件绑定此条）；新：`LESSON_DEFER_PENDING`：null→DEFERRED_PENDING（remark「由课次 {原.id} 请假生成」） |
| 5 | `correctToLeave` | `COMPLETED` 或 `PARTIAL`（否则 `42207`）；`PARTIAL` 时 `deduction_state ∈ {null, PENDING}`，为 `BILLED`/`UNBILLED_REFUND` 抛 `42208` | 原 `LEAVE` + 新 `DEFERRED_PENDING` | 原：`status=LEAVE`；`actual_minutes=null`；`short_minutes=0`；若 `deduction_state=PENDING` 则清 `deduction_state=null, deduction_amount=0`。新：同 #4 新行规则（`bill_id` 取原课次当前 `bill_id`，`origin_type=DEFER`，`origin_lesson_id=原.id`，`belong_month=原.belong_month`） | 新增 1 条 `DEFERRED_PENDING`；`lesson_note` 可选 upsert | 原：`LESSON_CORRECT_TO_LEAVE`：原状态→LEAVE（`OpMeta` 备注/附件）；新：`LESSON_DEFER_PENDING`：null→DEFERRED_PENDING |
| 6 | `correctToCompleted` | `LEAVE`（否则 `42207`）；须存在子记录 `origin_type=DEFER AND origin_lesson_id=原.id` 且 `status=DEFERRED_PENDING`，否则 `42209` | 原 `COMPLETED` + 子记录 `CANCELLED` | 原子记录：`status=CANCELLED`、`remark="纠错撤销顺延待排"`。原：`status=COMPLETED`；`actual_minutes=planned_minutes`；`short_minutes=0` | `lesson_note` 可选 upsert | 子：`LESSON_CORRECT_CANCEL_DEFER`：DEFERRED_PENDING→CANCELLED（remark「原课次 {原.id} 纠错回已完成，撤销顺延待排」）；原：`LESSON_CORRECT_TO_COMPLETED`：LEAVE→COMPLETED（`OpMeta` 备注/附件） |
| 7 | `correctToPartial` | `LEAVE`（否则 `42207`）；子记录校验同 #6（否则 `42209`）；`1 ≤ actualMinutes < planned_minutes`（否则 `40001`） | 原 `PARTIAL` + 子记录 `CANCELLED` | 子记录同 #6；原：`status=PARTIAL`；`actual_minutes=actual`；`short_minutes=planned−actual`；`deduction_amount=按 resolveDeductionUnitPrice 计算`；`deduction_state=PENDING`（原 `deduction_state` 为防止残留先置 null 再置 PENDING） | `lesson_note` 可选 upsert | 子：`LESSON_CORRECT_CANCEL_DEFER`；原：`LESSON_CORRECT_TO_PARTIAL`：LEAVE→PARTIAL（`OpMeta`，`extra` 同 #3） |
| 8 | `reschedule` | `PENDING` 且 `paused_pending=0`（否则 `42201`）；同月校验 `YearMonth.from(toDate) == YearMonth.from(lesson.lessonDate)`（否则 `42201`，排课保存内先转为冲突 `CROSS_MONTH_NOT_ALLOWED`）；目标格校验由 `ScheduleConflictChecker` 前置完成 | 原 `RESCHEDULED` + 新 `PENDING` | 原：`status=RESCHEDULED`；`remark="调至 {toDate} {slotName} {start}-{end}"`。新：`lesson_date=toDate`；时段快照取 `toSlot` 当前模板；`planned_minutes=toSlot 时长`；`bill_id=原.bill_id`；`origin_type=RESCHEDULE`；`origin_lesson_id=原.id`；`paused_pending=0`；`belong_month = toDate 的 YYYY-MM`；`course_id=原.course_id` | 新增 1 条 `PENDING` | 原：`LESSON_RESCHEDULE`：PENDING→RESCHEDULED（`OpMeta`，`extra={"toDate":..,"toSlotId":..,"toSlotName":..}`）；新：`LESSON_CREATE`：null→PENDING（remark「调课生成，自课次 {原.id}」） |
| 9 | `cancelUnbilled` | `PENDING` 且 `paused_pending=0`（否则 `42201`）；`bill_id == null`（否则 `42204`） | `CANCELLED` | `status=CANCELLED`；`remark="取消排课"` | — | `LESSON_CANCEL`：PENDING→CANCELLED（`OpMeta`） |
| 10 | `defer` | `PENDING` 且 `paused_pending=0`（否则 `42201`） | 原 `CANCELLED` + 新 `DEFERRED_PENDING` | 原：`status=CANCELLED`；`remark="顺延下月"`。新：同 #4 新行规则（快照复制原课次、`bill_id=原.bill_id`、`origin_type=DEFER`、`origin_lesson_id=原.id`、`belong_month=原.belong_month`） | 新增 1 条 `DEFERRED_PENDING` | 原：`LESSON_DEFER`：PENDING→CANCELLED（`OpMeta`，`extra={"deferredLessonId":新.id}`）；新：`LESSON_DEFER_PENDING`：null→DEFERRED_PENDING（remark「由课次 {原.id} 顺延生成」） |
| 11 | `makeupFromDeferred` | 原记录 `DEFERRED_PENDING`（否则 `42201`，排课保存内转冲突 `DEFERRED_NOT_PENDING`）；`activeCourse` 必须为该生在读该学科 `ACTIVE` 课程 | 原 `DEFERRED_SCHEDULED` + 新 `PENDING` | 原：`status=DEFERRED_SCHEDULED`；`remark="补至 {date} {slotName} {start}-{end}（课次 {新.id}）"`。新：`lesson_date=date`；`slot_id/slot_*` 取当前 `slot` 模板；`planned_minutes=slot 时长`；`bill_id=原.bill_id`（继承，可能为 `null`）；`origin_type=MAKEUP`；`origin_lesson_id=原.id`；`paused_pending=0`；`belong_month = date 的 YYYY-MM`；`course_id = activeCourse.id`；`student_id=原.student_id` | 新增 1 条 `PENDING`（顺延课次） | 原：`LESSON_MAKEUP_ARCHIVE`：DEFERRED_PENDING→DEFERRED_SCHEDULED（remark「顺延补课：补至 {date} {slot}，新课次 {新.id}」）；新：`LESSON_MAKEUP_APPLY`：null→PENDING（`OpMeta`，remark「顺延补课，自待排课次 {原.id}」） |
| 12 | `markPausePending` | `PENDING` 且 `paused_pending=0`（否则 `42201`） | `PENDING`（标记置 1） | `paused_pending=1`（状态、日期、`belong_month` 不变） | — | `LESSON_PAUSE_PENDING`：PENDING→PENDING（remark「学生暂停，标记暂停待排」） |
| 13 | `resumePausedToDeferred` | `PENDING` 且 `paused_pending=1`（否则 `42201`） | `DEFERRED_PENDING` | `paused_pending=0`；`status=DEFERRED_PENDING`；`lesson_date=null`；`belong_month` 不变；`bill_id` 不变；`slot_id/slot_*` 快照保留；`origin_type/origin_lesson_id` 保留原值 | — | `LESSON_PAUSE_RESUME`：PENDING→DEFERRED_PENDING（remark「暂停恢复，转入顺延待排」） |
| 14 | `voidForWithdraw` | `status IN LIVE`（`PENDING`（含暂停待排）/`COMPLETED`/`PARTIAL`/`DEFERRED_PENDING`，否则 `42201`） | `CANCELLED` | `status=CANCELLED`；`paused_pending=0`；`remark = reason`（如「退课作废」；未计费已上课次追加「，线下按当前单价收取」） | — | `LESSON_WITHDRAW_CANCEL`：原状态→CANCELLED（`OpMeta` 仅 remark，不绑定附件） |

补充规则：
- `saveOrUpdateNote(lessonId, note, updateIfExists)`：`note == null || note.isBlank()` 直接返回；按 `lesson_id` 查 `lesson_note`，存在则（`updateIfExists=true` 时）覆盖三个字段，不存在则 insert；`POST /note` 的「重复创建被拒」在 `LessonService.createNote` 里先判存在抛 `40903`（不走本方法）。
- 所有 `Lesson` 行更新前以 `LessonMapper.updateById` 写库；状态流转不满足前置条件统一抛 `BizException(42201)`（纠错类抛 `42207/42208/42209`）。
- 调用方（`LessonService`）对 `complete/partial/leave` 额外先做「归属 + 状态/暂停标记 + 时间范围」校验（§4.3），`LessonStateService` 仍保留前置状态断言（防内部调用绕过）。

#### 3.5.3 `LessonService`

```java
public class LessonService {
    public PageResult<LessonListItemVO> page(Long teacherId, LessonQueryParam param);
    public LessonDetailVO detail(Long teacherId, Long lessonId);
    public LessonActionVO complete(Long teacherId, SourceClient source, Long lessonId, LessonCompleteRequest req);
    public LessonActionVO partial(Long teacherId, SourceClient source, Long lessonId, LessonPartialRequest req);
    public LessonActionVO leave(Long teacherId, SourceClient source, Long lessonId, LessonLeaveRequest req);
    public LessonActionVO correct(Long teacherId, SourceClient source, Long lessonId, LessonCorrectRequest req);
    public LessonNoteVO createNote(Long teacherId, Long lessonId, LessonNoteRequest req);
    public LessonNoteVO updateNote(Long teacherId, Long lessonId, LessonNoteRequest req);
    public Lesson assertOwned(Long teacherId, Long lessonId);      // 40401
    private void assertOperableNow(Lesson lesson);                 // 42201/42202（§4.3）
}
```
- 写接口顺序：`assertOwned`（40401）→ `assertOperableNow`（状态/暂停标记/时间范围）→ 业务参数校验（`actualMinutes` 等，40001）→ 调 `LessonStateService` → 组装 `LessonActionVO(lesson=detail(原课次), deferredLessonId, cancelledDeferredLessonId)`。
- `correct`：`assertOwned` → 仅校验参数（`targetStatus=PARTIAL` 时 `actualMinutes` 必填且范围合法）→ 按 `目标状态 + 当前状态` 分派 `correctToLeave/correctToCompleted/correctToPartial`，其余组合抛 `42207`；不做日期范围校验。
- `assertOperableNow`：`status == PENDING` 否则 `42201`；`paused_pending == 1` → `42201`（「暂停待排课次不可操作，请先恢复学生」）；日期规则：`today = LocalDateTime.now()` 的日期，`m = YearMonth.from(lessonDate)`，`cur = YearMonth.from(today)`；允许 `(m == cur && !lessonDate.isAfter(today)) || m == cur.minusMonths(1)`，否则 `42202`（上月放行即「上月漏点入口」服务端规则，仅 `PENDING` 可达此行）。
- `page`：`LessonMapper` 自定义分页 SQL（JOIN `student`、`course`、`subject`、`LEFT JOIN bill` 取 `billMonth`、`LEFT JOIN lesson_note` 取 `hasNote`、`LEFT JOIN lesson origin` 取 `originLessonDate`）；条件：`l.teacher_id = ?`、`month/startDate/endDate` 作用于 `l.lesson_date`、`studentId`、`keyword`（`s.name LIKE`）、`subjectId`（`c.subject_id`）、`status`（`PAUSED_PENDING` → `l.status='PENDING' AND l.paused_pending=1`，其他 code 精确）、`includeDead=false` 时 `l.status IN LIVE`；排序 `(l.lesson_date IS NULL) ASC, l.lesson_date DESC, l.slot_start DESC, l.id DESC`。
- `detail`：`assertOwned` → 组装 `LessonListItemVO` 字段 + `note`（`lesson_note` by lesson_id）+ `operationLogs = operationLogService.listByObject(LESSON, lessonId, teacherId)`。
- `createNote`：`assertOwned` → 课次状态 ∈ `{COMPLETED, PARTIAL}` 否则 `42201` → 已有记录抛 `40903` → insert。`updateNote`：记录不存在 `40401` → 状态校验同前 → 覆盖三字段。
- `LessonController`：`POST /api/lessons`、`POST /api/lessons/{id}`、`POST /{id}/complete|partial|leave|correct|note`、`PUT /{id}/note`。

### 3.6 schedule 包

```java
public class ScheduleService {
    public ScheduleGridVO getGrid(Long teacherId, Long subjectId, YearMonth month);           // 40001/40401/42201
    @Transactional(rollbackFor = Exception.class)
    public ScheduleSaveResultVO save(Long teacherId, SourceClient source, ScheduleSaveRequest req); // 40001/40401/42201/42203
    public boolean isDateEditable(YearMonth month, LocalDate date, LocalDate today);
}

public class ScheduleConflictChecker {
    public Optional<ConflictOccupantVO> checkCellOccupied(ScheduleState state, LocalDate date, Long slotId, Long excludeLessonId);
    public Optional<ConflictOccupantVO> checkStudentOverlap(ScheduleState state, Long studentId, LocalDate date, Slot targetSlot, Long excludeLessonId);
    public static class ScheduleState {  // 内存态：处理过程中增量维护
        Map<CellKey(LocalDate date, Long slotId), CellOccupant> cells;          // 有日期活课次占用（跨学科）
        Map<Long studentId, List<StudentInterval>> studentIntervals;            // 同学生同日已有区间
        Map<Long slotId, Slot> currentSlots;                                    // 当前时段模板（取当前起止时间）
    }
}
```
冲突计算细节（§4.2）：`CellOccupant` 含 `studentId/studentName/lessonId/date/slotId/slotStart/slotEnd`；`StudentInterval` 含 `studentId/lessonId/date/start/end`（已有课次时段：若其 `slotId` 存在于 `currentSlots` 取模板当前 `startTime/endTime`，否则回退课次快照 `slotStart/slotEnd`）；重叠判定 `a.start < b.end && b.start < a.end`（`LocalTime` 比较）。

`getGrid` 步骤：`subjectService.getEnabledOrThrow` → `slotService.list`（作为 `slots` 与列定义）→ 计算 `today/editable/editableFromDate/editableToDate` → 查当月该教师有日期活课次（`DATED_ACTIVE`，全部学科，`lesson_date BETWEEN 月初 AND 月末`）按 `(date, slotId)` 填 `cells[].lesson`（同一格若有多条异常数据取 `id` 最大者）→ 学生池查询（`course.teacher_id=? AND course.subject_id=? AND course.status='ACTIVE' AND student.status='ACTIVE'`，取 `student.id/name/grade` 与 `student_price.unit_price`，按 `id ASC`）→ `deferred`：查 `teacher_id=? AND status='DEFERRED_PENDING'`（`id ASC`），JOIN `course/subject/student` 得 `subjectId/subjectName/studentName`，`sourceMonth = belong_month`，`deferredTotal = size` → `days` 生成整月每天（`weekday` 1–7，`weekdayLabel` 周一…周日），`cells` 与 `slots` 一一对应。

`save` 编排步骤见 §5.5。

### 3.7 billing 包

```java
public class BillingService {
    @Transactional(rollbackFor = Exception.class)
    public BillGenerateResultVO generateForMonth(Long teacherId, YearMonth month);   // D7，§5.1
}

public class BillService {
    public PageResult<BillListItemVO> page(Long teacherId, BillQuery q);
    public BillDetailVO detail(Long teacherId, Long billId);
    @Transactional(rollbackFor = Exception.class)
    public BillDetailVO markPaid(Long teacherId, SourceClient source, Long billId, BillMarkPaidRequest req);   // 42205
    @Transactional(rollbackFor = Exception.class)
    public BillDetailVO revokePaid(Long teacherId, SourceClient source, Long billId, BillRevokeRequest req);  // 42205
    public Bill assertOwned(Long teacherId, Long billId);                               // 40401
}

public class RefundService {
    public PageResult<RefundListItemVO> page(Long teacherId, RefundQuery q);
    public RefundDetailVO detail(Long teacherId, Long refundId);
    @Transactional(rollbackFor = Exception.class)
    public RefundDetailVO markRefunded(Long teacherId, SourceClient source, Long refundId, RefundMarkRequest req); // 42205
    public Refund createRefund(Long teacherId, Long studentId, Bill bill, List<RefundItem> items, String remark, SourceClient source); // 退课内部调用
    public Refund assertOwned(Long teacherId, Long refundId);                           // 40401
}

public class RefundPendingService {
    public PageResult<RefundPendingVO> page(Long teacherId, RefundPendingQuery q);
    @Transactional(rollbackFor = Exception.class)
    public RefundPendingVO transfer(Long teacherId, SourceClient source, Long id, RefundPendingTransferRequest req); // 42205
    public Optional<RefundPending> createForLesson(Lesson lesson, SourceClient source, String remark); // 条件更新 + 插入 + 写 REFUND_PENDING_GENERATE；已被消费返回 empty
}

@Component
public class SettlementJob {
    @Scheduled(cron = "0 0 1 1 * ?", zone = "Asia/Shanghai")
    @Transactional(rollbackFor = Exception.class)
    public void runMonthly();                                    // = settleDeductions(YearMonth.now().minusMonths(1))
    @Transactional(rollbackFor = Exception.class)
    public SettlementResultVO settleDeductions(YearMonth deductionMonth);  // D8，§5.2；测试直接调用（经 Spring 代理）
}
```
- `BillService.markPaid`：`assertOwned` → `status=UNPAID` 否则 `42205` → `paidDate ≤ today` 校验（否则 `40001`）→ 更新 `status=PAID, paid_date=paidDate, remark=req.remark` → `operationLogger.write(BILL_MARK_PAID, from=UNPAID, to=PAID, extra={"paidDate":...}, OpMeta(req))` → 返回 detail。
- `BillService.revokePaid`：`assertOwned` → `status=PAID` 否则 `42205` → 记 `originalPaidDate` → 更新 `status=UNPAID, paid_date=null, remark=req.remark` → 写 `BILL_REVOKE_PAID`（`extra={"originalPaidDate":...}`）→ 返回 detail。
- `RefundService.createRefund`：insert `refund(teacherId, studentId, billId, totalAmount=Σitems.subtotal, status=PENDING_REFUND, refund_date=null, remark)` + `refund_item`；`operationLogger.write(REFUND_GENERATE, null→PENDING_REFUND, studentId, remark)`；返回 refund（`markRefunded` 校验 `PENDING_REFUND`，更新 `status=REFUNDED, refund_date, remark`（非空则追加），写 `REFUND_MARK_REFUNDED`）。
- `RefundPendingService.createForLesson`：条件更新 `UPDATE lesson SET deduction_state='UNBILLED_REFUND' WHERE id=? AND deduction_state='PENDING' AND deduction_amount>0`，`affected==0` 返回 `Optional.empty()`；`affected==1` → insert `refund_pending(teacher_id, student_id, source_lesson_id, source_month=lesson.belong_month, amount=lesson.deduction_amount, status=PENDING, remark)`（`uk_refund_pending_lesson` 兜底；`DuplicateKeyException` → 返回 empty）→ 写 `REFUND_PENDING_GENERATE`（`objectType=REFUND_PENDING`，`objectId=新 id`，null→PENDING，`sourceClient`，`studentId=lesson.student_id`，remark 默认「少上折价转未挂账退款（来源月份 {belong_month}）」）。
- `RefundPendingService.transfer`：当前教师 `id` 查询（非本人/不存在 `40401`）→ `status=PENDING` 否则 `42205` → `status=PROCESSED, processed_at=now, remark=req.remark` → 写 `REFUND_PENDING_PROCESS`（PENDING→PROCESSED，`extra={"processedAt":...}`，`OpMeta(req)`）→ 返回 `RefundPendingVO`。
- `BillService.page/detail` 装配 `items`（按 `id ASC`）、`deductions`（按 `id ASC`，JOIN 学科名）：`deductionTotal = Σdeduction_amount`；`totalAmount` 以 bill 表为准。

### 3.8 dashboard 包

```java
public class DashboardService {
    public DashboardStatsVO stats(Long teacherId, YearMonth month);   // month 必填由 controller 校验（缺失 40001，格式错 40002）
}
```
`DashboardMapper` 四条 SQL（均限定 `teacherId`，可合并为一次多结果查询，实现自定）：
1. `scheduledLessonCount`：`SELECT COUNT(*) FROM lesson WHERE teacher_id=#{t} AND belong_month=#{m} AND status IN ('PENDING','COMPLETED','PARTIAL','DEFERRED_PENDING')`
2. `completedLessonCount`：`... AND belong_month=#{m} AND status IN ('COMPLETED','PARTIAL')`
3. `actualIncome`：`SELECT COALESCE(SUM(total_amount),0) FROM bill WHERE teacher_id=#{t} AND status='PAID' AND paid_date BETWEEN #{firstDay} AND #{lastDay}`
4. `activeStudentCount`：`SELECT COUNT(DISTINCT c.student_id) FROM course c JOIN student s ON s.id=c.student_id WHERE c.teacher_id=#{t} AND s.status='ACTIVE'`

### 3.9 workbench 包

```java
public class WorkbenchService {
    public WorkbenchOverviewVO overview(Long teacherId, LocalDate date, YearMonth month);     // date/month 可空，默认服务端今天/当月
    public WorkbenchLessonListVO monthLessons(Long teacherId, YearMonth month, Long subjectId, boolean includeDead); // 全量，供助手工具
    public WorkbenchLessonListVO monthLessonsPage(Long teacherId, YearMonth month, Long subjectId, boolean includeDead, int page, int size); // 分页 + weeklyCounts
    public WorkbenchMissedVO missedLessons(Long teacherId, YearMonth month);                  // 全量，供助手工具
    public WorkbenchMissedVO missedLessonsPage(Long teacherId, YearMonth month, int page, int size); // 分页
    private boolean isOperable(Lesson lesson, LocalDate serverToday, YearMonth month);         // §4.3 规则（PENDING+非暂停+当月≤今天 或 上月）
}
```
- `overview`：默认值 `date = DateTimeUtil.today()`、`month = YearMonth.from(date)`；`todayLessons` = `lesson_date = date` 且 `status IN DATED_ACTIVE`（全部学科，含 `pausedPending`），按 `slot_start ASC, id ASC`；`todos` = `refund_pending(teacher_id, status=PENDING)` 按 `id DESC`；`stats` 四项口径严格按 `api-contract.md §14.1`（`todayLessonCount=todayLessons.size()`、`monthPendingCount` = 当月且 `lesson_date ≤ date` 且 `PENDING` 且 `paused_pending=0`、`todoCount=todos.size()`、`missedCount` = `month.minusMonths(1)` 内 `PENDING` 且 `paused_pending=0`）。`WorkbenchLessonVO.operable = isOperable(lesson, serverToday, YearMonth.from(serverToday))`。
- `monthLessons` / `monthLessonsPage`：默认 `month = 当前月`；条件 `teacher_id + lesson_date BETWEEN 月初 AND 月末`，`subjectId` 可选（JOIN `course.status/subject`），`includeDead=false` 时 `status IN DATED_ACTIVE`，`true` 时不限状态；排序 `lesson_date ASC, slot_start ASC, id ASC`。`monthLessonsPage` 校验 `page>=1`、`1<=size<=100`，在排序后做 `subList` 切片，`total` 为切片前条数，`weeklyCounts` 按 `(day-1)/7` 统计 5 个周桶；原 `monthLessons` 保留全量供助手 `monthly_lesson_summary` 使用。
- `missedLessons` / `missedLessonsPage`：默认 `month = 当前月上一月`；若 `month >= 当前月` 返回空列表；条件 `lesson_date` 在 `month` 内、`status=PENDING`、`paused_pending=0`，排序 `lesson_date ASC, slot_start ASC, id ASC`。分页方法校验与切片规则同上，原方法保留全量供助手 `missed_lessons` 使用。

---

## 4. 关键校验规则（集中定义，各服务复用）

### 4.1 排课可编辑范围（D6 步骤 1）

- 请求 `month` 必须等于服务端当月或下月（东八区），否则整单 `42203`。
- 当月：仅 `date ≥ today` 的格子可编辑；下月：整月可编辑；上月及更早、下下月及更晚：只读（`POST /api/schedule` 返回 `editable=false`）。
- 变更的**目标日期**（`ADD.date` / `MOVE.toDate` / `UPDATE.date` / `DEFER_MAKEUP.date`）必须落在请求 `month` 内（否则 `40001`）；当月已过日期 → 整单 `42203`。
- 变更的**源课次日期**（`MOVE/REMOVE/UPDATE` 的原课次 `lessonDate`）必须处于可编辑范围（属于请求 `month`，且若为当月则 `≥ today`），否则该条冲突 `LESSON_DATE_READONLY`。
- 历史遗漏/错误只能走课次管理纠错（§4.4）或工作台上月漏点（§4.3），不能经排课页修改。
- `isDateEditable(month, date, today)` 唯一实现：`(month == YearMonth.from(today) || month == YearMonth.from(today).plusMonths(1)) && YearMonth.from(date).equals(month) && (month != YearMonth.from(today) || !date.isBefore(today))`。

### 4.2 排课冲突校验（D6 步骤 2）

按 `changes` 数组顺序逐条处理，前序已接受变更立即写入内存态 `ScheduleState` 并参与后续校验（例：同请求两条 `ADD` 同一格，后者冲突 `CELL_OCCUPIED`，`occupant` 为前者）。

1. **同格占用（一格一人，跨学科）**：同一教师、同一 `(date, slotId)` 已存在有日期活课次（`LessonQuery.DATED_ACTIVE`：`PENDING`/`COMPLETED`/`PARTIAL`，不分学科）→ `CELL_OCCUPIED`。`MOVE`/`UPDATE` 校验时排除自身原课次。`pausedPending=true` 的 `PENDING` 课次同样占格（日期与时段保留）。
2. **同学生同日时间重叠（跨学科）**：同一学生同一天，目标时段区间与已有课次区间相交即冲突 → `TIME_OVERLAP`。
   - 目标区间 `[targetSlot.startTime, targetSlot.endTime)`（当前时段模板）。
   - 已有课次区间：取其 `slotId` 在**当前**时段模板中的 `startTime/endTime`；若该模板已删除（`slotId` 不在当前模板集合）则回退其快照 `slotStart/slotEnd`（D6/Risks：冲突按当前时段计算）。
   - 重叠判定：半开区间 `a.start < b.end && b.start < a.end`（相邻端点如 09:00–10:30 与 10:30–12:00 不重叠）。
   - 已有课次范围：该教师该学生同日的 `DATED_ACTIVE` 课次（含暂停待排）；`MOVE`/`UPDATE` 排除自身（自身原位置不参与）。
   - 顺延待排记录 `DEFERRED_PENDING` 无日期，不参与格占用与区间校验；其被 `DEFER_MAKEUP` 落点后按普通课次校验落点。
3. **学生资格**：`ADD`/`DEFER_MAKEUP` 的目标学生必须 `student.status=ACTIVE` 且存在该学科 `course.status=ACTIVE`，否则 `STUDENT_NOT_AVAILABLE`。
4. **学科一致性**：`MOVE/REMOVE/UPDATE` 的课次、`DEFER_MAKEUP` 的原待排记录，其 `course.subject_id` 必须等于请求 `subjectId`，否则 `SUBJECT_MISMATCH`。
5. **来源课次状态**：`MOVE/REMOVE/UPDATE` 的原课次必须 `status=PENDING && paused_pending=0`，否则 `LESSON_NOT_MOVABLE`；`DEFER_MAKEUP` 的原记录必须 `status=DEFERRED_PENDING`，否则 `DEFERRED_NOT_PENDING`。
6. **计费保护**：`REMOVE` 时 `bill_id != null` → `BILLED_CANNOT_REMOVE`；`UPDATE` 改 `studentId` 时 `bill_id != null` → `BILLED_CANNOT_CHANGE_STUDENT`。`MOVE` 永不改 `bill_id`（新记录继承），因此已计费课次可调课。
7. **跨月**：`MOVE` 目标日期所在月 ≠ 原课次 `belong_month` → `CROSS_MONTH_NOT_ALLOWED`（跨月只能走顺延：`REMOVE` 仅未计费；已计费跨月调整按 spec 走「顺延」语义，由 `LessonStateService.defer` 提供，第一版排课页不暴露已计费顺延入口）。
8. 重复引用：同一次请求内同一 `lessonId` 或同一 `originLessonId` 第二次出现 → `DUPLICATE_CHANGE`。
9. `MOVE`/`UPDATE` 目标格与原格完全相同（且未换学生）→ `INVALID_CHANGE`。
10. 教师维度的「不同时段列时间相交」（如 09:00–11:00 列与 10:00–12:00 列同日各排一名学生）**不拦截**（严格按 D6，见待确认 P10）。

### 4.3 课次可操作时间范围（完成 / 部分上课 / 请假）

`LessonService.assertOperableNow(lesson)`（服务端东八区 `today`）：

1. `status != PENDING` → `42201`（合法流转表拒绝）。
2. `paused_pending == 1` → `42201`（暂停待排课次不可操作）。
3. 日期：`cur = YearMonth.from(today)`；`m = YearMonth.from(lesson.lessonDate)`；
   - `m == cur && lessonDate ≤ today` → 允许（本月内可补点，含今天）；
   - `m == cur.minusMonths(1)` → 允许（上月漏点入口单独放行，仅 `PENDING` 可达）；
   - 其余（未来日期、更早月份）→ `42202`。
4. 服务端不区分调用来源端（web-admin / web-workbench 均可调用同一接口），前端仅在管理后台「课次管理」隐藏这三个入口、工作台「上月漏点」单独展示；操作记录的 `source_client` 由请求头决定。
5. 同一规则用于工作台 `WorkbenchLessonVO.operable` 计算（`isOperable`），只是展示用途。

### 4.4 后台纠错规则（仅 `POST /api/lessons/{id}/correct`）

- 仅允许：`COMPLETED → LEAVE`、`PARTIAL → LEAVE`、`LEAVE → COMPLETED`、`LEAVE → PARTIAL`；其余一律 `42207`（含 `PENDING → COMPLETED/PARTIAL/LEAVE`、`COMPLETED ↔ PARTIAL` 直接互改、`DEFERRED_* / RESCHEDULED / CANCELLED` 任何动作）。
- 无日期范围限制（任意月份均可纠错）。
- `PARTIAL → LEAVE`：折价 `deduction_state` 必须为 `null` 或 `PENDING`，否则 `42208`；`PENDING` 时清空 `deduction_state/deduction_amount/short_minutes/actual_minutes`。
- `LEAVE → COMPLETED/PARTIAL`：必须存在该系统生成的子记录（`origin_type=DEFER AND origin_lesson_id=原.id`）且 `status=DEFERRED_PENDING`，否则 `42209`；子记录置 `CANCELLED` 并写 `LESSON_CORRECT_CANCEL_DEFER`。
- `LEAVE → PARTIAL`：`actualMinutes` 必填且 `1 ≤ actualMinutes < planned_minutes`，折价重新计算并置 `deduction_state=PENDING`。

### 4.5 折价公式与取整（D4）

- `short_minutes = planned_minutes − actual_minutes`；`deduction_amount = round_half_up(short_minutes / planned_minutes × unit_price)`，四舍五入到「分」。
- `MoneyUtil.deduction(int shortMinutes, int plannedMinutes, int unitPrice)` 用 `long` 防溢出：
  ```java
  long n = (long) shortMinutes * unitPrice;              // 分子
  long d = plannedMinutes;                               // 分母
  return (int) ((2 * n + d) / (2 * d));                  // 等价 floor(N/D + 0.5)，全正数
  ```
- 单价 `unitPrice` 由 `LessonStateService.resolveDeductionUnitPrice(lesson)` 取得（§3.5.2）：已计费课次取所属收费单该学科明细行 `unit_price` 快照；未计费课次（`bill_id=null`）取该生该学科当前 `student_price.unit_price`；取不到抛 `42210`。
- 校验：`1 ≤ actualMinutes < plannedMinutes`，否则 `40001`；`planned_minutes` 必须 > 0（时段模板 `end > start` 保证）。

### 4.6 账单总额不为负

- `Bill.total_amount = max(0, Σ bill_item.subtotal − Σ bill_deduction.deduction_amount)`；新建、并入重算、退课重算、复活重算一律走同一私有方法 `recalcBillTotal(billId)`。
- 业务上不存在折价超过应付额（已确认口径），`max(0, ...)` 仅作防御，不产生余额/结转，不抛错。

### 4.7 数据隔离

- 所有写/查请求的教师身份只来自 JWT（`@CurrentTeacher LoginTeacher.id`）；任何请求参数、请求体中的教师/归属字段一律忽略（契约中也不存在）。
- 直接带 `teacher_id` 的表（`teacher` 自身除外）：`course`、`slot`、`lesson`、`bill`、`refund`、`refund_pending`、`operation_log`、`attachment` → 查询与更新条件必带 `teacher_id = 当前教师`。
- `student`、`student_price`、`lesson_note`、`bill_item`、`bill_deduction`、`refund_item` 无 `teacher_id`：先经 `course`/`lesson`/`bill`/`refund` 做归属校验（`assertOwned`），或 SQL 中 JOIN `course` 限定 `teacher_id`。
- 不存在与跨教师访问统一 `40401`（不区分提示）；列表接口跨教师自然为空。
- `assertOwned` 方法族（统一抛 `40401`）：`StudentService.assertOwned`、`SlotService.assertOwned`、`LessonService.assertOwned`、`BillService.assertOwned`、`RefundService.assertOwned`、`RefundPendingService.page/transfer` 前置查询、附件绑定（`attachmentMapper.bindToLog` 带 `teacher_id`）。

### 4.8 写请求来源端与附件

- 所有非 GET 请求必须带合法 `X-Source-Client`（`web-admin`/`web-workbench`/`miniapp`），`SourceClientFilter` 统一校验（含注册/登录）；`system` 只允许服务端内部构造（`SourceClientContext.current()` 无请求线程时返回 `SYSTEM`）。
- 请求体 `attachmentIds`：≤ 3 个、去重后绑定；只能绑定当前教师上传且 `log_id IS NULL` 的附件；绑定失败 → `40401` 且事务回滚。操作记录 `source_client` 取 `SourceClientContext.current()`（请求线程 = 请求头值；定时任务 = `system`）。

### 4.9 唯一性、幂等与并发

| 约束 | 位置 | 处理 |
|---|---|---|
| 手机号唯一 | `uk_teacher_phone` | 注册先查重 + 捕获 `DuplicateKeyException` → `40901` |
| 学生+学科单价唯一 | `uk_student_price` | 建档重复学科 `40902`；改价仅更新 |
| 课程轮次唯一 | `uk_course_student_subject_round` | 复课 `round = max+1` |
| 收费单每生每月唯一 | `uk_bill_student_month` | `generateForMonth` 先按 `(student_id, month)` 查现单再分支 |
| 折价只入账一次 | `uk_bill_deduction_lesson` + 条件更新 `WHERE deduction_state='PENDING'` | 条件更新影响 0 行则跳过 |
| 折价只转一次未挂账 | `uk_refund_pending_lesson` + 条件更新 `WHERE deduction_state='PENDING'` | 同上（D8 互斥） |
| 每单一张退费单 | `uk_refund_bill` | 退课结算每张原收费单最多生成一张 |
| 每课次一条课后记录 | `uk_lesson_note_lesson` | 补录先查重 `40903` |
| 收费单幂等 | `bill_id IS NULL` 筛选 | 重复调用 `generateForMonth` 不再扫到已计费课次，无副作用（`SKIPPED_PAID` 除外） |
| 业务校验幂等 | 条件更新 + 单实例单线程约定 | `BillService.markPaid/revokePaid`、`RefundService.markRefunded`、`RefundPendingService.transfer` 均以当前状态判断抛 `42205` |

---

## 5. 关键流程算法步骤

### 5.1 `BillingService.generateForMonth(Long teacherId, YearMonth month)`（D7 完整分支）

前置：`@Transactional(rollbackFor = Exception.class)`（由排课保存事务加入，或独立事务）；`SourceClient src = SourceClientContext.current()`；`monthStr = month.toString()`；`monthStart = month.atDay(1)`、`monthEnd = month.atEndOfMonth()`。

**步骤 1 取候选（当月未计费课次，确定学生集合）**
```sql
SELECT * FROM lesson
WHERE teacher_id = #{teacherId} AND bill_id IS NULL
  AND belong_month = #{month} AND status IN ('PENDING','COMPLETED','PARTIAL','DEFERRED_PENDING')
ORDER BY id;
```
记为 `currentUnbilled`。为空 → 直接返回空 `entries`（幂等）。

**步骤 2 准备映射**：批量加载 `currentUnbilled` 涉及学生的 `course`（`id → course`，取 `subject_id`）；`studentIds = distinct(student_id)` 升序。

**步骤 3 逐学生处理**（`studentIds` 升序）：先查 `existingBill = billMapper.selectOne(student_id, month)`。

- **分支 C：`existingBill != null && status == PAID`**（跳过该月）
  - 不修改 bill / bill_item / lesson；`currentUnbilled` 保持 `bill_id IS NULL`（等待该生下一张账单成为往月补计）。
  - 不写操作记录；加入 `entries`：`{studentId, studentName, billId=existingBill.id, month, action=SKIPPED_PAID, totalAmount=existingBill.total_amount, status=PAID}`。`continue`。

- **分支 A：`existingBill == null`**（新建收费单）
  1. 插入 `bill(teacher_id, student_id, month, total_amount=0, status=UNPAID, paid_date=NULL, remark="")` 得 `billId`。
  2. **当月明细**：`currentUnbilled`（本学生）按 `subject_id` 分组，每组 `n` 节；`unitPrice = currentPrice(studentId, subjectId)`（查 `student_price`，缺失抛 `42210`）；插入 `bill_item(bill_id, subject_id, NORMAL, source_month=month, lesson_count=n, unit_price, subtotal=n×unitPrice)`。
  3. **往月补计明细**：查 `priorLessons`：
     ```sql
     SELECT * FROM lesson WHERE teacher_id=#{t} AND student_id=#{s} AND bill_id IS NULL
       AND belong_month < #{monthStr} AND status IN ('PENDING','COMPLETED','PARTIAL','DEFERRED_PENDING') ORDER BY id;
     ```
     按 `(subject_id, belong_month)` 分组（每组 `n` 节）；`unitPrice = currentPrice(studentId, subjectId)`（生成时当前单价）；插入 `bill_item(bill_id, subject_id, PRIOR_MONTH, source_month=belong_month, lesson_count=n, unit_price, subtotal=n×unitPrice)`。
  4. **少上折价扣减**：查 `deductions`：
     ```sql
     SELECT * FROM lesson WHERE teacher_id=#{t} AND student_id=#{s}
       AND deduction_state='PENDING' AND deduction_amount > 0 AND status='PARTIAL'
       AND belong_month < #{monthStr} ORDER BY id;
     ```
     逐条 `consumeDeduction(lesson, billId, src)`：条件更新 `UPDATE lesson SET deduction_state='BILLED' WHERE id=#{id} AND deduction_state='PENDING'`；影响 1 行才插入 `bill_deduction(bill_id, lesson_id, student_id, subject_id, source_month=lesson.belong_month, short_minutes, planned_minutes, deduction_amount)`；影响 0 行跳过。
  5. **总额**：`total = max(0, Σbill_item.subtotal − Σbill_deduction.deduction_amount)`；`UPDATE bill SET total_amount=total WHERE id=billId`。
  6. **回写计费归属**：对本次纳入的全部课次（`currentUnbilled` + `priorLessons`）逐条 `UPDATE lesson SET bill_id=#{billId} WHERE id=#{id} AND bill_id IS NULL`。
  7. **操作记录**：`BILL_GENERATE`（`objectType=BILL`，`objectId=billId`，`studentId`，`from=null`，`to=UNPAID`，`remark="生成 {month} 收费单：当月 {a} 节，往月补计 {b} 节，折价扣减 {c} 分"`，`extra={"totalAmount":total,"normalLessons":a,"priorLessons":b,"deductionAmount":c}`，`sourceClient=src`，无附件）。
  8. `entries += {studentId, studentName, billId, month, action=CREATED, totalAmount=total, status=UNPAID}`。

- **分支 B：`existingBill != null && status == UNPAID`**（并入原单重算）
  1. **当月明细并入**：`currentUnbilled`（本学生）按 `subject_id` 分组；查 `bill_item(bill_id, subject_id, item_type=NORMAL, source_month=month)`：
     - 存在 → `lesson_count += n`，`subtotal = lesson_count × 原 unit_price`（沿用已锁定快照，不改单价），update；
     - 不存在 → 以 `currentPrice(studentId, subjectId)` 新建 NORMAL 行。
  2. **往月补计并入**：`priorLessons` 按 `(subject_id, belong_month)` 分组；查同 `(subject_id, PRIOR_MONTH, source_month)` 行：存在则在原行累加（沿用原 `unit_price`）；不存在则以当前单价新建 PRIOR_MONTH 行。
  3. **折价扣减**：同分支 A 步骤 4，逐条 `consumeDeduction`。
  4. **总额**：`recalcBillTotal(billId)`（Σ全部 `bill_item.subtotal` − Σ全部 `bill_deduction.deduction_amount`，`max(0,...)`）；记 `oldTotal` 更新。
  5. **回写**：同分支 A 步骤 6。
  6. **操作记录**：`BILL_RECALCULATE`（`from=UNPAID`，`to=UNPAID`，`remark="并入新排课次 {a} 节、往月补计 {b} 节、折价 {c} 笔，总额 {oldTotal} → {newTotal}"`，`extra={"oldTotalAmount":old,"newTotalAmount":new,...}`）。
  7. `entries += {..., action=UPDATED, totalAmount=new, status=UNPAID}`。

- **分支 D：`existingBill != null && status == CANCELLED`**（复活重算，默认口径见待确认 P4）
  1. 物理删除该 bill 的 `bill_item` 与 `bill_deduction` 行；
  2. `UPDATE bill SET status=UNPAID, paid_date=NULL, remark=''`；
  3. 明细/补计/折价/总额/回写按分支 A 步骤 2–6（bill 已存在，不重复 insert）；
  4. 操作记录 `BILL_REVIVE`（`from=CANCELLED`，`to=UNPAID`，`remark="复活已取消账单并重建明细，总额 {total}"`）；
  5. `entries += {..., action=REVIVED, totalAmount=total, status=UNPAID}`。

**步骤 4** 返回 `BillGenerateResultVO(entries)`。

边界说明：
- 折价只在 `belong_month < month` 时进入本月账单（「次月扣减」）：同月发生的部分上课不顺带扣进同月账单，而进入下一个月生成的账单。
- 已计费（`bill_id != null`）课次永不被扫描重算；`PAID` 账单永不被修改。
- 单价取值：`NORMAL`/`PRIOR_MONTH` 新行取生成时当前 `student_price`；并入已有行沿用行内 `unit_price` 快照；`PARTIAL` 折价金额在部分上课时已按 `resolveDeductionUnitPrice` 固化在 `lesson.deduction_amount`，生成账单时只搬运不再重算。

### 5.2 `SettlementJob.settleDeductions(YearMonth deductionMonth)`（D8）

`@Scheduled(cron = "0 0 1 1 * ?", zone = "Asia/Shanghai")` 的 `runMonthly()` 取 `deductionMonth = YearMonth.now(ZoneId.of("Asia/Shanghai")).minusMonths(1)` 并调用 `settleDeductions`（`runMonthly` 自身也标 `@Transactional`，保证同类内部调用仍有事务；测试直接调 `settleDeductions(month)` 走代理事务）。

步骤（单事务）：
1. `billingMonth = deductionMonth.plusMonths(1)`。
2. 扫描：`SELECT * FROM lesson WHERE deduction_state='PENDING' AND deduction_amount > 0 AND status='PARTIAL' AND belong_month = #{deductionMonth} ORDER BY id`（不限教师，定时任务覆盖全部教师）。
3. 逐条：
   - 若该学生已存在 `billingMonth` 的收费单（任意状态，`SELECT COUNT(*) FROM bill WHERE student_id=? AND month=?`）→ 跳过（防御：正常情况下该单生成时已消费折价）；
   - 否则 `refundPendingService.createForLesson(lesson, SourceClient.SYSTEM, "月初结算：少上折价（来源月份 " + deductionMonth + "）转未挂账退款")`：条件更新 `deduction_state='PENDING' → 'UNBILLED_REFUND'`，成功才插入 `refund_pending(teacher_id=lesson.teacherId, student_id, source_lesson_id=lesson.id, source_month=lesson.belong_month, amount=lesson.deduction_amount, status=PENDING, remark="")` 并写 `REFUND_PENDING_GENERATE`（`objectType=REFUND_PENDING`，`objectId=新 id`，`from=null → to=PENDING`，`sourceClient=system`，`teacherId=lesson.teacherId`）。
4. 返回 `SettlementResultVO{deductionMonth, scannedCount, createdCount, createdIds}`；`runMonthly` 记录 info 日志。
5. 幂等：重跑时 `PENDING` 已全部变为 `BILLED`（被账单消费）或 `UNBILLED_REFUND`（被本任务消费），扫描为空；`uk_refund_pending_lesson` 与条件更新双保险。

### 5.3 `ScheduleService.save` 编排步骤（D6）

入口：`@Transactional(rollbackFor = Exception.class)`；参数 `teacherId, source, req(subjectId, month, changes)`。

1. **请求级校验**（失败整单抛错、整体回滚）：
   - `subject = subjectService.getEnabledOrThrow(req.subjectId)`（`40401`/`42201`）；
   - `month = MonthUtil.parse(req.month)`（`40002`）；
   - `today = DateTimeUtil.today()`，`cur = YearMonth.from(today)`；`month` 必须 ∈ `{cur, cur.plusMonths(1)}`，否则 `42203`；
   - `changes != null`（空数组合法）；每条按 `type` 校验必填字段与类型（缺失/非法 → `40001`），`clientId` 非空且请求内唯一（重复 → `40001`）；
   - 对带目标日期的变更（`ADD.date`、`MOVE.toDate`、`UPDATE.date`（若有）、`DEFER_MAKEUP.date`）：日期必须落在 `month` 内（否则 `40001`）；若 `month == cur && date < today` → 整单 `42203`。
2. **预加载内存态**：
   - `slots = slotService.list(teacherId)` → `slotById`（当前时段模板，用于列定位、快照生成、冲突区间）；
   - `existingLessons = lessonMapper.selectList(teacher_id, lesson_date BETWEEN monthStart AND monthEnd, status IN DATED_ACTIVE)`（全部学科）→ 构建 `ScheduleState`：`cells[(date, slotId)] = occupant`（同格多条异常数据取 `id` 最大者）、`studentIntervals[studentId]`（区间按 §4.2 规则取模板当前时间/快照回退）；
   - `poolCourse = courseMapper.selectList(teacher_id, subject_id=req.subjectId, status=ACTIVE)` 且 `student.status=ACTIVE` → `Map<studentId, Course>`（学生池/资格校验用）；
   - `deferredBefore = lessonMapper.selectList(teacher_id, status=DEFERRED_PENDING ORDER BY id)`（保存前顺延待排快照，用于校验与 `deferredSummary.items`）；
   - `coursesById`：批量加载相关课次（已有课次 + deferredBefore）的 `course`；跨教师 `lessonId` 查不到即 `LESSON_NOT_FOUND` 冲突。
3. **逐条处理 `changes`**（按下标顺序；每条产生 `SavedChangeVO` 或 `ScheduleConflictVO`）：
   - 先查重：`lessonId`（`MOVE/REMOVE/UPDATE`）或 `originLessonId`（`DEFER_MAKEUP`）已在本请求被引用过 → `DUPLICATE_CHANGE`。
   - `ADD`：`poolCourse.get(studentId)` 不存在 → `STUDENT_NOT_AVAILABLE`；`slot = slotById.get(slotId)` 不存在 → `SLOT_NOT_FOUND`；`checker.checkCellOccupied(state, date, slotId, null)` → `CELL_OCCUPIED`；`checker.checkStudentOverlap(state, studentId, date, slot, null)` → `TIME_OVERLAP`；通过 → `created = lessonStateService.createOnSchedule(teacherId, poolCourse.get(studentId), date, slot, source, "排课新增")` → 更新内存态 → `SavedChangeVO(clientId, "ADD", lessonId=created.id, newLessonId=null, originLessonId=null)`。
   - `MOVE`：加载 `lesson`（不存在/非本人 → `LESSON_NOT_FOUND`）；`course.subjectId != req.subjectId` → `SUBJECT_MISMATCH`；源日期不可编辑 → `LESSON_DATE_READONLY`；`status != PENDING || paused` → `LESSON_NOT_MOVABLE`；目标格 = `(toDate, slotId=toSlotId)`，`slotById.get(toSlotId)` 不存在 → `SLOT_NOT_FOUND`；目标格 == 原格 → `INVALID_CHANGE`；`YearMonth.from(toDate) != YearMonth.from(lesson.lessonDate)` → `CROSS_MONTH_NOT_ALLOWED`；`checkCellOccupied(state, toDate, toSlotId, lesson.id)` → `CELL_OCCUPIED`；`checkStudentOverlap(state, lesson.studentId, toDate, slot, lesson.id)` → `TIME_OVERLAP`；通过 → `r = lessonStateService.reschedule(lesson, toDate, slot, source, OpMeta.empty())` → 内存态：移除原 `(原date, 原slotId)` 与学员原区间，加入新记录 → `SavedChangeVO(clientId, "MOVE", lessonId=lesson.id, newLessonId=r.newLesson().id, originLessonId=null)`。
   - `REMOVE`：加载并校验（同 `MOVE` 的查找/学科/源日期/状态）；`lesson.billId != null` → `BILLED_CANNOT_REMOVE`；通过 → `lessonStateService.cancelUnbilled(lesson, source, new OpMeta("取消排课", null))` → 内存态移除 → `SavedChangeVO(clientId, "REMOVE", lessonId=lesson.id, null, null)`。
   - `UPDATE`：加载并校验（查找/学科/源日期/状态同 `MOVE`）；`studentId` 非空且 ≠ 原学生：`billId != null` → `BILLED_CANNOT_CHANGE_STUDENT`，且新学生须在池内（否则 `STUDENT_NOT_AVAILABLE`）；`targetDate = date != null ? date : lesson.lessonDate`；`targetSlot = slotId != null ? slotById.get(slotId)（缺则 SLOT_NOT_FOUND） : slotById.get(lesson.slotId)（缺则回退原快照，视作同格）`；`date/slot` 均未变且学生未变 → `INVALID_CHANGE`；
     - 学生未变（或未传 `studentId`）：按 `MOVE` 校验（目标格与原格相同则 `INVALID_CHANGE`；`checkCellOccupied(..., exclude=lesson.id)`、`checkStudentOverlap(..., exclude=lesson.id)`），通过 → `reschedule`；
     - 学生变更（`billId == null`）：`checkCellOccupied(state, targetDate, targetSlot.id, lesson.id)`（原格若为同一格则排除自身，不冲突）、`checkStudentOverlap(state, newStudentId, targetDate, targetSlot, lesson.id)`；通过 → 先 `cancelUnbilled(lesson, source, new OpMeta("取消排课（更换学生）", null))`，再 `createOnSchedule(teacherId, newCourse, targetDate, targetSlot, source, "修改课次更换学生，自课次 " + lesson.id)`；更新内存态（移除旧占格/旧学生区间，加入新占格/新学生区间）；`SavedChangeVO(clientId, "UPDATE", lessonId=lesson.id, newLessonId=新 id, null)`。
   - `DEFER_MAKEUP`：`origin = lessonMapper.selectById` 且 `teacher_id` 匹配（否则 `LESSON_NOT_FOUND`）；`origin.status != DEFERRED_PENDING` → `DEFERRED_NOT_PENDING`；`originCourse.subjectId != req.subjectId` → `SUBJECT_MISMATCH`；`activeCourse = poolCourse.get(origin.studentId)`（不存在 → `STUDENT_NOT_AVAILABLE`）；`slotById.get(slotId)` 不存在 → `SLOT_NOT_FOUND`；`checkCellOccupied(state, date, slotId, null)` → `CELL_OCCUPIED`；`checkStudentOverlap(state, origin.studentId, date, slot, null)` → `TIME_OVERLAP`；通过 → `mk = lessonStateService.makeupFromDeferred(origin, date, slot, activeCourse, source, new OpMeta("顺延补课", null))` → 更新内存态（加入新记录占格与区间）→ `SavedChangeVO(clientId, "DEFER_MAKEUP", lessonId=mk.newLesson().id, newLessonId=null, originLessonId=origin.id)`；记录 `placedOriginIds.add(origin.id)`。
   - 冲突：统一 `ScheduleConflictVO(clientId, type, reason, reasonLabel, date, slotId, lessonId, originLessonId, studentId, occupant)`（字段尽量按变更回填；`reasonLabel = reason.getLabel()`）；若为 `DEFER_MAKEUP` 记录 `conflictOriginIds.put(originLessonId, reason)`。
4. **触发生成收费单**：`billResult = billingService.generateForMonth(teacherId, month)`；`bills = billResult.entries()`（含 `SKIPPED_PAID`）。
5. **顺延汇总**：`totalCount = deferredBefore.size()`；`placedCount = placedOriginIds.size()`；`leftCount = lessonMapper.selectCount(teacher_id, status=DEFERRED_PENDING)`（保存后重查，等价于 `totalCount − placedCount`）；`items` 遍历 `deferredBefore` 生成：`placedOriginIds` 含 → `PLACED` + `newLessonId/date/slotId`（取对应 saved 变更）；`conflictOriginIds` 含 → `CONFLICT` + `reason/reasonLabel`；否则 → `NOT_PLACED`。
6. **返回** `ScheduleSaveResultVO(saved, conflicts, bills, deferredSummary)`。单条冲突只是不落库该条，其他已接受变更与账单生成照常提交（D6 部分成功）。

---

## 6. tasks.md → 文件/方法对照（派活锚点）

| 任务 | 落点文件 / 方法 | 说明 |
|---|---|---|
| 1.1 | `course-scheduling-server/pom.xml`、`src/main/resources/application.yml`、`com.css.CssApplication`、`common/web/*`、`common/config/*` | 统一响应 `ApiResponse`/`PageResult`/`ErrorCode`/`BizException`/`GlobalExceptionHandler` |
| 1.2 | `db/migration/V1__init_schema.sql`（= `docs/design/schema.sql`）、`db/migration/V2__seed_subject.sql` | 16 张表（tasks 文字「15 张」为笔误，见 P1） |
| 1.3 | `common/enums/*`、`common/meta/MetaController#enums`、`common/meta/MetaService#dictionary/#items` | 单测 `MetaEnumsTest` |
| 1.4 | 前端工程（`course-scheduling-web/`，非后端） | 接口 `POST /api/meta/enums` 见契约 §3.1 |
| 2.1 | `auth/service/AuthService#register/#login`、`auth/controller/AuthController`、`common/security/JwtTokenProvider#generate`、`auth/mapper/TeacherMapper` | 密码 BCrypt |
| 2.2 | `auth/service/TeacherService#getMe/#updateProfile`、`auth/controller/TeacherController`、`teacher.profile_completed` | 首次登录标记与清除 |
| 2.3 | `common/config/SecurityConfig`、`JwtAuthenticationFilter`、`RestAuthenticationEntryPoint`、`CurrentTeacherArgumentResolver`、`SourceClientFilter`、`SourceClientContext` + 各 `assertOwned` | 无令牌 401 + 跨教师 40401 |
| 2.4 | 前端工程 | `LoginResultVO.profileCompleted` 见契约 §2.1–2.2 |
| 3.1 | `subject/controller/SubjectController#list`、`subject/service/SubjectService#list`、`SubjectMapper` | 只读，无写接口 |
| 3.2 | `student/service/StudentService#page/#create/#update/#detail/#updatePrice`、`StudentController`、`StudentMapper/StudentPriceMapper/CourseMapper` | 建档生成 `round=1 ACTIVE` 课程 |
| 3.3 | `student/service/StudentStateService#close/#pause/#resume/#reopen`、`StudentService#withdraw`、`LessonStateService#markPausePending/#resumePausedToDeferred/#voidForWithdraw`、`StudentController` | 每次流转写 `OperationLogger` |
| 3.4 | `slot/service/SlotService#list/#create/#update/#delete/#sort`、`SlotController`、`SlotMapper` | 删除/改模板不动快照 |
| 3.5 | 前端工程 | 学生/学科页接口见契约 §4、§5 |
| 4.1 | `common/log/OperationLogger#write`、`common/file/FileService#upload`、`FileController#upload`、`OperationLogMapper`、`AttachmentMapper#bindToLog` | `Propagation.MANDATORY` 保证回滚不残留 |
| 4.2 | `common/log/OperationLogService#listByObject/#pageByStudent`、`StudentController#operationLogs`；`LessonService/BillService/RefundService#detail` 内嵌 `operationLogs` | 对象维度并入详情；学生维度独立分页接口 |
| 5.1 | `lesson/service/LessonService#page/#detail`、`LessonMapper`（分页 SQL）、`LessonController` | 默认排除死记录 |
| 5.2 | `lesson/service/LessonStateService`（§3.5.2 流转表 1–14）、`lesson/service/LessonStateService#resolveDeductionUnitPrice`、`common/util/MoneyUtil#deduction`、`lesson/service/LessonQuery` | 单测覆盖合法/非法流转、活记录唯一、折价取整 |
| 5.3 | `LessonService#assertOperableNow/#complete/#partial/#leave/#correct`、`LessonStateService#correctToLeave/#correctToCompleted/#correctToPartial` | 时间范围 + 纠错规则（§4.3/§4.4） |
| 5.4 | `LessonService#createNote/#updateNote`、`LessonNoteMapper`、`LessonNote`、`LessonNoteCommand` | 每课次一条 |
| 5.5 | 前端工程 | 课次/纠错接口见契约 §7 |
| 6.1 | `schedule/service/ScheduleService#getGrid/#save`（步骤 1–3）、`ScheduleConflictChecker`、`ScheduleController#getGrid/#save` | 部分成功；冲突列表返回 |
| 6.2 | `ScheduleService#save` 的 `DEFER_MAKEUP` 分支（步骤 3）、`LessonStateService#makeupFromDeferred`、`DeferredSummaryVO/DeferredSummaryItemVO` | 原记录 `DEFERRED_SCHEDULED` + 新 `PENDING` |
| 6.3 | `ScheduleService#save` 的 `MOVE/REMOVE/UPDATE` 分支、`LessonStateService#reschedule/#cancelUnbilled` | 调课留痕；已计费不可取消 |
| 6.4 | `billing/service/BillingService#generateForMonth`（§5.1）、`BillMapper/BillItemMapper/BillDeductionMapper` | 全分支 + 幂等 |
| 6.5 | `billing/service/BillService#page/#detail/#markPaid/#revokePaid`、`BillController` | 三态 + 操作记录 |
| 6.6 | `billing/service/SettlementJob#runMonthly/#settleDeductions`（§5.2）、`RefundPendingService#createForLesson` | 条件更新防重复 |
| 6.7 | `billing/service/RefundPendingService#page/#transfer`、`RefundPendingController` | 待处理跨月显示 |
| 6.8 | `student/service/StudentService#withdraw`（§3.3.1）、`billing/service/RefundService#createRefund` | 退课整退单事务 |
| 6.9 | `billing/service/RefundService#page/#detail/#markRefunded`、`RefundController` | 原收费单金额不改 |
| 6.10 | 前端工程 | 排课接口见契约 §8；`useScheduleDraft` 属于前端 |
| 7.1 | 前端工程 | 账务接口见契约 §9–§11 |
| 7.2 | `dashboard/service/DashboardService#stats`、`DashboardController#stats`、`DashboardMapper`（4 条 SQL） | `month` 必填/空月全 0 |
| 7.3 | `workbench/service/WorkbenchService#overview/#monthLessons/#missedLessons`、`WorkbenchController`；工作台操作复用 `LessonController` 的 complete/partial/leave 与 `RefundPendingController#transfer` | 见契约 §14 |
| 7.4 | 前端工程 | 工作台接口见契约 §14 |
| 8.1 | 测试 `integration/FullBusinessFlowIT`（§7.2） | 建学生→排课→账单→已收→完成+部分→次月折价→退课→退费→标记已退 |
| 8.2 | 测试 `integration/IsolationBoundaryIT`（§7.2） | 跨教师 40401、已计费取消拒绝、已收后加课往月补计、跨学科重叠 |
| 8.3 | 部署验证：`mvn package` 产 jar、`application.yml` 配置、`V1/V2` 迁移自动执行；前端 `pnpm build` + Nginx 托管（`/api`、`/uploads` 反代到 127.0.0.1:8080） | 非代码任务 |
| 8.4 | `README.md` 补充本地运行步骤（MySQL 建库 `course_scheduling`、后端、前端、Nginx） | 非代码任务 |

---

## 7. 测试落点

### 7.1 测试数据库选型与配置

- **选型：本机 MySQL 独立测试库 `course_scheduling_test`，不使用 H2。** 原因：DDL 使用 `utf8mb4_unicode_ci`（MySQL 5.7/8.0 均可用的排序规则）、`year` 无关的 `month` 列名、`TIME`/`DATE`/`DATETIME`、MySQL 方言 SQL（`DATE_FORMAT`、`COALESCE(SUM(...),0)` 等），H2 MySQL 兼容模式无法保证与 MySQL 行为一致；D13 已假定 MySQL。
- 连接：`127.0.0.1:3306`，`root/123456`；初始化：
  ```sql
  CREATE DATABASE IF NOT EXISTS `course_scheduling`      DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; -- 开发库
  CREATE DATABASE IF NOT EXISTS `course_scheduling_test` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; -- 测试库
  ```
- `course-scheduling-server/src/test/resources/application-test.yml`：datasource 指向 `course_scheduling_test`；`spring.flyway.clean-disabled: false`；`app.upload.dir: ./target/test-uploads`；`app.jwt.secret` 固定测试值；`logging.level.com.css: DEBUG`。
- 测试基类 `com.css.support.AbstractApiIT`：`@SpringBootTest`、`@AutoConfigureMockMvc`、`@ActiveProfiles("test")`、`@Transactional`（默认每个测试方法回滚，MockMvc 与测试同线程，控制器写入参与同一事务）；对需要真实提交/跨事务的场景（`SettlementJob` 独立事务、定时任务）使用 `@Commit` 或 `TransactionTemplate` + `@Sql(scripts = "/test/clean.sql", executionPhase = BEFORE_TEST_METHOD)`（`clean.sql` 按依赖顺序 `TRUNCATE` 全部 16 张表并重置种子 `subject`）。工具方法：`registerAndLogin()` 返回 JWT、`mockUser(phone)` 注入 `Authorization` 与 `X-Source-Client`、JSON 断言辅助。
- 单测（纯 JUnit 5，不起 Spring）：`MoneyUtilTest`、`LessonQueryTest`、`ScheduleConflictCheckerTest`、`MetaEnumsTest`、`JwtTokenProviderTest`；其余为 `@SpringBootTest` 集成测试（命名 `*IT`，`mvn test` 全量执行，surefire 默认包含 `*Test` 与 `*IT` 需在 pom 配置 `<includes>` 或统一命名 `*Test`，实现时统一为 `*Test` 亦可）。

### 7.2 测试文件清单（`course-scheduling-server/src/test/java/com/css/...`）

| 文件 | 覆盖（tasks 对应） |
|---|---|
| `common/util/MoneyUtilTest` | 折价公式：30/120×20000=5000 分、90/120×20000=15000 分、1/3、恰好 .5 进位、大数不溢出（5.2） |
| `common/enums/MetaEnumsTest` | 枚举 code/label 一一对应、字典键完整、`PAUSED_PENDING` derived 项（1.3） |
| `common/security/JwtTokenProviderTest` | 签发/解析/过期/篡改（2.1、2.3） |
| `lesson/LessonQueryTest` | LIVE/DATED_ACTIVE/TAUGHT/UNTAUGHT/DEAD 组合、暂停待排（5.2） |
| `schedule/ScheduleConflictCheckerTest` | 同格跨学科占用、同学生跨学科区间相交、端点相邻不重叠、模板删除回退快照、顺序增量（6.1） |
| `auth/AuthApiTest` | 注册成功/重复 40901/密码错误 40102/哈希落库/无令牌 401（2.1、2.3） |
| `auth/TeacherApiTest` | `profileCompleted` 首次登录标记、保存画像清除、改密错误 40103（2.2） |
| `common/FileUploadApiTest` | 上传成功、类型/大小 40005、绑定附件、操作日志回滚不残留（4.1） |
| `subject/SubjectApiTest` | 语文种子返回、只读无写接口（3.1） |
| `student/StudentApiTest` | 建档生成课程与收费、重复学科 40902、筛选/分页、改价不改旧账单（3.2） |
| `student/StudentStateApiTest` | 结课/暂停/恢复/复课全部合法与非法流转、暂停标记与恢复转顺延、每次写日志（3.3） |
| `slot/SlotApiTest` | CRUD、排序、删除/修改后课次快照不变（3.4） |
| `common/OperationLogApiTest` | 多附件关联、学生维度合并倒序、对象详情内嵌（4.1、4.2） |
| `lesson/LessonApiTest` | 列表筛选/死记录默认排除、详情、完成/部分上课/请假、未来日期 42202、上月放行、暂停待排拒绝（5.1–5.3） |
| `lesson/LessonCorrectionApiTest` | 6 条合法纠错、PENDING 直跳 42207、折价已入账 42208、顺延已补 42209（5.3） |
| `lesson/LessonNoteApiTest` | 完成时跳过、补录、重复 40903、修改、状态限制（5.4） |
| `schedule/ScheduleSaveApiTest` | 网格数据、可编辑范围（当月已过日期/历史月 42203）、ADD/MOVE/REMOVE/UPDATE/DEFER_MAKEUP、部分成功冲突高亮、跨学科重叠、已计费不可取消、已收账单后加课 SKIPPED_PAID、顺延汇总计数与跨月剩余、保存后自动出账单（6.1–6.3） |
| `billing/BillingServiceTest` | `generateForMonth` 全分支：新建、未收并入重算、已收跳过、已取消复活、往月补计、折价负向明细、重复调用幂等、改价后快照不变、总额不为负（6.4） |
| `billing/BillApiTest` | 列表筛选/详情、标记已收/撤销、状态 42205、收款日期清空、操作记录（6.5） |
| `billing/SettlementJobTest` | 上月 PENDING 折价转 `refund_pending`、重跑幂等、`BILLED` 不再生成、次月已有账单跳过（6.6） |
| `billing/RefundApiTest` | 退课各分支（已收退费、未收 0 节取消、未收 >0 重算、跨月逐张、未计费线下收取提示、折价转未挂账）、退费单列表/详情、标记已退、原账单不改（6.8、6.9） |
| `billing/RefundPendingApiTest` | 待办列表、跨月仍显示、标记已转账后消失并留痕、重复处理 42205（6.7） |
| `dashboard/DashboardApiTest` | 缺 `month` 40001、格式错 40002、空月全 0、排课/完成口径（含顺延待排、部分上课）、实收口径与撤销扣减、在读学生数（7.2） |
| `workbench/WorkbenchApiTest` | overview 指标/今日课表/待办、本月排课学科筛选、上月漏点、未来日期 `operable=false`（7.3） |
| `integration/FullBusinessFlowIT` | 8.1 全链路闭环集成（断言金额、节数、状态） |
| `integration/IsolationBoundaryIT` | 8.2 跨教师 40401（学生/课次/收费单/退费单/未挂账/时段/附件/操作记录）、已计费取消拒绝、已收后加课进下张账单、同学生同日跨学科重叠拦截 |

---

## 8. 配置项清单

### 8.1 `course-scheduling-server/src/main/resources/application.yml`（开发默认值）

```yaml
server:
  port: 8080

spring:
  application:
    name: course-scheduling
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    url: jdbc:mysql://127.0.0.1:3306/course_scheduling?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true
    username: root
    password: "123456"
  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: false
    encoding: UTF-8
  jackson:
    time-zone: Asia/Shanghai
    date-format: yyyy-MM-dd HH:mm:ss
    serialization:
      write-dates-as-timestamps: false
  servlet:
    multipart:
      max-file-size: 5MB
      max-request-size: 20MB

mybatis-plus:
  mapper-locations: classpath*:/mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
  global-config:
    banner: false
    db-config:
      id-type: auto

app:
  timezone: Asia/Shanghai
  jwt:
    secret: "change-me-to-a-random-secret-at-least-32-bytes-long!!"
    expire-minutes: 10080          # 7 天
  upload:
    dir: ./data/uploads            # 本机磁盘目录（相对后端工作目录）；启动时确保存在
    max-file-size: 5242880         # 5 MB
    allowed-extensions: jpg,jpeg,png,webp,gif
```

要点：
- **端口** 8080；开发期前端 Vite 代理 `/api`、`/uploads` 到 `http://127.0.0.1:8080`；生产 Nginx 同源反代，无需 CORS 配置。
- **数据源**：开发库 `course_scheduling`；`serverTimezone=Asia/Shanghai`；`allowPublicKeyRetrieval=true` 兼容 MySQL 8 默认认证。
- **Flyway**：启动自动执行 `V1__init_schema.sql`（原样复制 `docs/design/schema.sql`）与 `V2__seed_subject.sql`（`INSERT INTO subject (name, enabled, sort_order) VALUES ('语文', 1, 1);`）。
- **时区**：`CssApplication` `@PostConstruct` 设 JVM 默认 `Asia/Shanghai`；Jackson `spring.jackson.time-zone`；所有 `LocalDate.now()/LocalDateTime.now()` 直接取东八区；`@Scheduled(zone = "Asia/Shanghai")`。
- **上传目录** `./data/uploads`（相对后端启动目录）；`WebMvcConfig` 将 `/uploads/**` 映射到 `file:{绝对路径}/`；`spring.servlet.multipart.max-file-size=5MB` 与 `app.upload.max-file-size` 保持一致；上传目录需加入 `.gitignore`、部署时持久化。
- **MyBatis-Plus**：下划线转驼峰开启；主键自增；分页插件 `PaginationInnerInterceptor(DbType.MYSQL)`；枚举以字符串存库（实体字段 `String`）。
- **JWT**：`app.jwt.secret` 部署时必须替换为随机长密钥（≥32 字节）；`expire-minutes` 默认 10080；载荷 `sub=teacherId`、`phone`。
- **日志**：默认 Spring Boot logback；`SettlementJob`、`BillingService` 记录关键 info 日志。

### 8.2 `course-scheduling-server/src/test/resources/application-test.yml`

```yaml
spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/course_scheduling_test?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true
    username: root
    password: "123456"
  flyway:
    enabled: true
    clean-disabled: false
app:
  jwt:
    secret: "test-secret-test-secret-test-secret-0123456789"
    expire-minutes: 120
  upload:
    dir: ./target/test-uploads
logging:
  level:
    com.css: DEBUG
```

---

## 9. 待确认项（业务口径未覆盖/表述冲突，本文采用的默认值）

> 以下默认值已贯穿 `schema.sql`、`api-contract.md` 与本文；如确认结果不同，按对应条目回改即可。

| 编号 | 问题 | 本文默认值 |
|---|---|---|
| P1 | `tasks.md 1.2` 写「建 15 张表」，但列出的表名为 16 个（多出 `bill_deduction`） | 按 **16 张表**建 DDL（含 `bill_deduction`） |
| P2 | `bill_id` 为空的课次（如已收账单后新加、尚未入账）做部分上课时，折价所用单价快照来源未定义 | 取该生该学科**当前** `student_price.unit_price`（`resolveDeductionUnitPrice` 分支） |
| P3 | `UNPAID` 账单并入新加课次（或往月补计）时，若该生单价已调整，并入部分用原单价快照还是当前单价未定义 | 并入已存在的同名明细行时**沿用行内已锁定 `unit_price` 快照**（不改已生成收费单快照）；新建行时用当前单价 |
| P4 | 退课后账单被置 `CANCELLED`，学生复课后在同一月份再次排课，受 `uk_bill_student_month` 限制无法新建账单 | **复活**该已取消账单（`CANCELLED → UNPAID`，重建明细并重算总额，写 `BILL_REVIVE`） |
| P5 | 纠错 `PARTIAL → LEAVE` 时，若折价已 `BILLED`（已进某张账单）或已 `UNBILLED_REFUND`（已转未挂账） | **拒绝纠错** `42208`；仅 `null`/`PENDING` 允许改判并清空折价 |
| P6 | 纠错 `LEAVE → COMPLETED/PARTIAL` 时，该请假已生成顺延待排且已被补课（`DEFERRED_SCHEDULED`） | **拒绝纠错** `42209`；仅子记录仍为 `DEFERRED_PENDING` 时撤销（→ `CANCELLED`） |
| P7 | 看板「本月排课节数」口径要求计入 `DEFERRED_PENDING`，但顺延待排无日期，归属月份未定义 | `lesson` 增加 `belong_month` 列：顺延待排按**来源月份**（原课次所在月）归属；顺延补课新生成的课次按**落点日期所在月**归属 |
| P8 | PRD 写课次「不存时段 ID 引用（存快照）」，但排课网格列定位与时段改名后对齐需要引用模板 | `lesson.slot_id` 仅作**网格列定位**保留；展示/计划时长以快照为准；冲突区间用当前模板时间（模板删除回退快照） |
| P9 | design D6 列出变更类型 `UPDATE` 但未定义语义 | 改 `date`/`slotId` 按 `MOVE`（调课）；改 `studentId` 仅 `bill_id` 为空允许（原课次取消 + 新学生新建）；已计费课次换学生拒绝（`BILLED_CANNOT_CHANGE_STUDENT`） |
| P10 | 同一教师不同时段列时间相交（如 09:00–11:00 与 10:00–12:00 同日各排一名学生）是否拦截未定义 | **不拦截**（严格按 D6：一格一人 + 同学生同日区间相交） |
| P11 | spec 把「暂停待排」列为课次状态，D2 规定为 `PENDING` + `paused_pending=1` | 落库不做第 9 个状态；字典追加派生展示码 `PAUSED_PENDING`（`derived:true`），列表 `status` 筛选支持该派生码，VO `statusLabel` 由后端给出「暂停待排」 |
| P12 | 系统任务（月初结算）写操作记录的 `source_client` 取值未定义 | 枚举新增 `system`（仅服务端使用，禁止作为请求头） |
| P13 | 学生「结课」时仍存在的未上/顺延待排课次如何处理未定义 | 保持原状态不自动作废（仅学生→`CLOSED`、ACTIVE 课程→`CLOSED`） |
| P14 | 未计费课次（`bill_id` 为空）且 `PARTIAL` 的课次退课时，按 D9 字面既提示「按当前单价线下全额收取」又把折价转未挂账退款，可能不一致 | 按 D9 字面同时执行（线下收取提示 + 折价转 `refund_pending`）；建议确认是否改为仅按实上比例线下收取或不转未挂账 |

（另：`bill.remark` 存最近一次收款/撤销备注、撤销后清空 `paid_date`；上月漏点补点复用 `/api/lessons/{id}/complete|partial|leave` 并由服务端按日期规则放行上月 `PENDING`——均为实现口径，已写入契约与本文，不另列编号。）

---

## 10. 智能体助手基础层（teacher-agent-assistant 1.1–1.5）

> 本节只描述后端基础数据/配置/审计层；运行循环、工具、动作、Service/Controller、前端与 Nginx 由 `openspec/changes/teacher-agent-assistant/design-detail.md` 的后续任务实现。

### 10.1 包边界与依赖方向

- 新增 `com.css.agent`，只允许 `agent → 既有业务包 / common`；既有业务包和 `common` 不 import `com.css.agent`。共享执行上下文 `common.trace.TraceContext`（以及 C1 泳道负责的 `common.lock.TeacherWriteLock`）放在 `common`，不带 agent 语义。
- 基础层新增：`com.css.agent.config.AgentProperties`、`com.css.agent.entity` 下 6 个实体、`com.css.agent.mapper` 下 6 个 Mapper。
- 运行态配置类（`AgentConfiguration`、`AgentAvailability`、`AgentExecutorConfig`）、运行循环、工具、动作、Service/Controller 不在 1.1–1.5 内；后续实现只能依赖既有业务 Service/查询组件，不直接写业务表、不回调 HTTP。
- agent 的运行时代码不得让既有业务包反向依赖；`common` 的 `OperationLogger` 仍只依赖 common 内类型。

### 10.2 增量表与迁移（V3）

- `V1__init_schema.sql`、`V2__seed_subject.sql` 不变；新增 `V3__agent_assistant.sql`（由已通过的 `openspec/.../ddl/agent-assistant.sql` 原样落地）。迁移后测试库为 **22 张业务表**（原 16 + 6 助手表）加 `flyway_schema_history`，Flyway 版本 1/2/3。
- 新增 6 张表（InnoDB / utf8mb4 / utf8mb4_unicode_ci，无物理外键）：
  - `agent_conversation`：会话；字段含 `teacher_id, area, title, summary, summary_until_message_id, summary_updated_at, purged_at, created_at, updated_at`。
  - `agent_message`：消息；含 `conversation_id, run_id, teacher_id, role, content, meta_json, action_id, created_at`。
  - `agent_run`：运行；含 `conversation_id, teacher_id, area, status, client_request_id, context_json, model, prompt_version, tool_schema_version, prompt_tokens, completion_tokens, total_tokens, reserved_tokens, model_calls, step_count, cancel_requested, error_code, error_message, final_message_id, started_at, finished_at, created_at, updated_at`，以及数据库生成列 `running_conversation_id`。
  - `agent_run_event`：事件；含 `run_id, seq, event_type, payload_json, created_at`。
  - `agent_tool_call`：工具审计；含 `run_id, provider_call_id, tool_name, tool_type, tool_group, status, arguments_digest, object_ids_json, data_categories, duration_ms, error_code, created_at, finished_at`。
  - `agent_action`：动作；含 `run_id, conversation_id, teacher_id, area, mode, kind, target_type, target_id, payload_json, preview_json, revision, impact_digest, status, expires_at, confirmed_at, executed_at, result_json, error_code, error_message, trace_id, created_at`。
- 3 个唯一键：`agent_run.uk_agent_run_client_request(teacher_id, client_request_id)`、`agent_run.uk_agent_run_running_conversation(running_conversation_id)`、`agent_run_event.uk_agent_event_run_seq(run_id, seq)`；19 个普通索引（清单见 V3/design-detail §3.1）含 `operation_log.idx_oplog_trace(trace_id)`。
- `operation_log` 仅新增可空 `trace_id VARCHAR(64) NULL DEFAULT NULL` 与索引；不回填旧数据（旧行保持 NULL）。
- `agent_run.running_conversation_id` 是 `GENERATED ALWAYS AS (IF(status='RUNNING', conversation_id, NULL)) STORED`，只供数据库唯一约束兜底；`AgentRun` 实体**不映射**该字段，`AgentRunMapper` 的 insert/update 不包含该列。
- 兼容 MySQL 5.7/8.0；不使用 JSON/CHECK/ADD COLUMN IF NOT EXISTS/外键/`SKIP LOCKED`。详情与保留清理见 design-detail §3、§7。

### 10.3 trace_id 与 TraceContext

- `com.css.common.trace.TraceContext`（纯 ThreadLocal，无 agent 依赖）：`set(String)`（null 等价清理）、`get()`（未设置为 null）、`clear()`、`with(String, Supplier<T>)`（finally 恢复执行前的旧值，包括异常路径与嵌套调用）。
- `OperationLog` 新增 `traceId`（`operation_log.trace_id`，`@TableField(insertStrategy = FieldStrategy.ALWAYS)`）；`OperationLogger.write` 在构建日志时执行 `log.setTraceId(TraceContext.get())`，经 Mapper 插入；普通请求也会显式写入 `trace_id = NULL`。
- 普通请求或不带 `TraceContext` 的调用写 NULL；助手确认执行器用 `TraceContext.with(action.traceId, …)` 包裹整个业务写事务，finally 自动恢复，异常/回滚不泄漏到线程池复用线程。
- `OperationWriteCommand.sourceClient()` 仍优先于 `SourceClientContext`；`trace_id` 只由服务端动作生成，不接受外部请求参数指定，既有查询接口不新增该字段暴露。

### 10.4 配置：`app.agent.*`（`AgentProperties`，默认关闭）

- 配置类：`com.css.agent.config.AgentProperties`，`@ConfigurationProperties(prefix="app.agent")`、`@Validated`；`@EnableConfigurationProperties` 由后续运行态配置类接入（本基础层不注册运行 Bean）。
- 全部字段与默认值（`application.yml` 同步提供；`APP_AGENT_*` 环境变量按 Spring 宽松绑定覆盖，白名单用逗号分隔）：

| 配置键（`app.agent.*`） | 默认值 |
|---|---|
| enabled | false |
| base-url / api-key / model | "" / "" / "" |
| allowed-base-urls | [] |
| connect-timeout-ms / model-timeout-ms | 5000 / 30000 |
| max-steps / max-run-seconds | 8 / 90 |
| max-output-tokens / temperature | 1024 / 0.2 |
| max-retries / retry-backoff-ms | 1 / 300 |
| circuit-failure-threshold / circuit-open-seconds | 5 / 60 |
| action-ttl-seconds / retention-days | 600 / 30 |
| daily-run-quota / daily-token-quota | 100 / 200000 |
| max-concurrent-runs-per-teacher / max-concurrent-runs / run-queue-capacity | 1 / 4 / 20 |
| max-sse-subscribers-per-run / sse-timeout-ms / heartbeat-ms / expiry-scan-ms | 3 / 180000 / 15000 / 60000 |
| max-message-chars | 4000 |
| history-recent-messages / history-trigger-messages / history-max-chars / history-message-max-chars | 12 / 30 / 24000 / 4000 |
| summary-max-chars / summary-max-tokens / summary-max-calls-per-run / summary-chunk-messages / summary-input-max-chars | 2000 / 512 / 2 / 40 / 16000 |
| max-tool-calls-per-model-response / max-tool-calls-per-run | 8 / 24 |
| tool-result-max-chars / tool-result-max-items / max-guide-links | 12000 / 30 / 50 |
| prompt-version / summary-prompt-version / tool-schema-version / preview-schema-version | teacher-agent-v1 / teacher-agent-summary-v1 / teacher-tools-v1 / agent-preview-v1 |

- 校验/可用性：基础层在 `AgentProperties` 提供 `normalizedBaseUrl()`、`normalizedAllowedBaseUrls()`、`modelConfigIssue()`、`isModelConfigured()`；原因码为 `MODEL_CONFIG_INCOMPLETE`、`ENDPOINT_NOT_ALLOWED`（另有 `REASON_DISABLED` 常量）。`baseUrl` 必须为 http/https、无 userinfo/query/fragment；规范化采用 trim + 小写 scheme/host + 去默认端口 + 去末尾斜杠；白名单精确匹配（不做前缀匹配）。缺失密钥/模型或端点不在白名单时 `modelConfigIssue()` 返回非 null，运行态不得调用模型（创建运行返回 `AGENT_MODEL_UNAVAILABLE`）；绑定本身不失败，不因缺密钥阻止主应用启动。`AgentConfiguration/AgentAvailability` 由后续泳道按同一规则接入状态与原因。
- 密钥：`apiKey` 仅用于 `Authorization: Bearer`；`AgentProperties.toString()` 排除 `apiKey`，状态/日志/异常/原因码不得输出密钥。`application.yml` 只有 `${APP_AGENT_API_KEY:}` 空占位；`course-scheduling-server/.env.example` 仅列键名/空占位；根与后端 `.gitignore` 忽略 `.env`、`.env.*`、`application-*.local.yml`、`application-local.yml` 并保留 `.env.example`，真实密钥只从部署环境注入，禁止写入前端或 `VITE_*`。

### 10.5 错误码（`ErrorCode`，42401–42413，全部 HTTP 200）

`AGENT_DISABLED(42401 助手未启用)`、`AGENT_RUN_BUSY(42402)`、`AGENT_QUOTA_EXCEEDED(42403)`、`AGENT_MODEL_UNAVAILABLE(42404)`、`AGENT_ACTION_STALE(42405)`、`AGENT_ACTION_EXPIRED(42406)`、`AGENT_ACTION_INVALID(42407)`、`AGENT_EXECUTION_RETRYABLE(42408)`、`AGENT_RUN_STEP_LIMIT(42409)`、`AGENT_RUN_TIMEOUT(42410)`、`AGENT_RUN_INTERRUPTED(42411)`、`AGENT_CLIENT_REQUEST_CONFLICT(42412)`、`AGENT_CONVERSATION_AREA_MISMATCH(42413)`。默认中文文案与使用规则见 design-detail §6.6；不重编号既有错误码，只有 40101 使用 HTTP 401。

### 10.6 基础层测试落点

- `MigrationTest` / `MigrationRerunTest`：22 张业务表、Flyway 1/2/3、重跑无操作。
- `AgentSchemaMigrationTest`：6 表列、必填/可空/默认值、生成列、3 唯一键 + 19 普通索引、`operation_log.trace_id` 可空且旧式插入为 NULL。
- `AgentPropertiesBindingTest` / `AgentPropertiesValidationTest`：默认关闭与默认值、`application.yml` 键名完整、环境变量覆盖、缺密钥/端点不在白名单不启用、密钥不进 toString/原因码。
- `TraceContextTest` / `OperationLoggerTraceTest`：普通请求 NULL、指定 trace 落库、嵌套恢复、异常/回滚不泄漏、显式 sourceClient 优先。
- `MapperSmokeTest` / `AgentMapperTest`：22 个 Mapper、六实体 CRUD、教师过滤、关联查询、RUNNING 生成列唯一、事件 `(run_id, seq)` 唯一、清理工具 `AgentTestDataCleaner` 先子后父删除且不触碰业务表/operation_log。

### 11. 增量：公共字典与月度上课情况实现（data-dictionary-and-attendance-grid）

- 公共字典：`common/dict/DictType` 仅 `GRADE("grade")`、`ATTENDANCE_REASON("attendance_reason")`；`DictItem` / `DictItemMapper` 读取 `dict_item`（类型+code 唯一，排序、启用、说明、时间）；`DictService` 提供 `items/options/labelOf/isEnabled/require...` 校验与停用项历史 label 解析；`DictController` 仅暴露需登录的 `POST /api/meta/dicts`，返回全部项按 `sortOrder` 排序。课次/学生状态等固定枚举仍由 `/api/meta/enums` 提供，不入字典。
- 年级：`student.grade_code` 为业务字段；`StudentService` 建档/编辑用 `DictService` 校验启用 grade code，列表/详情/批量展示解析 `gradeLabel`，未知值回退 code；`ScheduleService` 学生池和导出使用 label 快照。助手 `StudentCreatePayload`/`StudentUpdatePayload`、`StudentReadToolProvider` 已切到 `gradeCode`/`gradeLabel`。旧 `grade` 列为历史兼容，不再由应用写入/比较；本轮无需迁移回填或演练。
- 结构化原因：`LessonLeaveRequest`、`StudentStateRequest`、`LessonCorrectRequest` 扩展原因字段并有兼容构造器（仅服务旧调用，API 新增字段必填）；`LessonService.leave` 与 `correct` 的 LEAVE 分支先校验 1–500 trim 说明和启用 code，成功后写 `operation_log.reason_type/reason_detail`；`StudentStateService.pause` 写主记录并在每条暂停待排/恢复日志复制快照及 `reason_source_log_id`。其他状态动作不要求原因。`OperationLogVO` 扩展 `reasonType/reasonTypeLabel/reasonDetail/reasonSourceLogId`，`OperationLogMapper.selectRowsByObjectIds` 与 `selectByLogIds` 分别批量加载日志和附件。
- 原日期：`lesson.deferred_from_date` 由 `LessonStateService` 的请假生成 pending、暂停恢复在清空日期前、createDeferredFrom、补课转换链路保存；`LessonListItemVO`/`LessonDetailVO` 可空暴露，不猜历史未知日期。
- 月度聚合：`workbench/service/AttendanceService` + `AttendanceController` 实现 `POST /api/workbench/attendance`；一次请求内按教师/学生读取 `LessonMapper.selectRows`（有日期课次）、`belong_month` 顺延（PENDING/SCHEDULED）、沿 `originLessonId` 解析链、补课子记录，批量日志 `selectRowsByObjectIds` 与附件 `selectByLogIds`，避免逐课次 N+1；返回 `AttendanceMonthVO`（slots/lessons/deferrals/summary）。原因解析优先级：教师原结构化 LEAVE/CORRECT_TO_LEAVE 或暂停快照引用 → 历史用户手填非自动 remark 为 LEGACY → 应填未填 MISSING → 其它 NONE；自动 DEFER 留痕和系统生成说明不伪造原因。汇总只算有日期活课次，顺延补课按 originType=MAKEUP 计入已上中的顺延数；`historyPendingMonths` 按更早 `belong_month` 倒序给出待补月份入口。
- 验证落点：`DictionaryAndReasonRulesApiTest`（字典顺序/停用项返回、原因校验与主/子日志快照）、`WorkbenchAttendanceApiTest`（混合结果、汇总、结构化原因、补课链、排重、单学生/越权与历史月份入口）；另有既有学生/课次/暂停/改判/并发/助手动作回归已同步到新参数。
