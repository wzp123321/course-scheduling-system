# session-security-hardening 详设（实现细节）

> 依据：`openspec/changes/session-security-hardening/design.md`（D1–D6，决策与理由只看它）。本文件只写改哪个文件、哪个方法、签名与校验口径。
> 无表结构变更（`teacher.token_version` 已存在）。
> **亿赛通提示**：下列标注「密」的 `.java` 文件在工作区磁盘上是密文（`Read`/`Grep` 读不到）。用 `git show HEAD:<path> > /tmp/x.java` 看明文；编辑前先 `git show "HEAD:<path>" > "<path>"` 恢复明文（或 `git show ":<path>"` 取索引版），再用 Edit；改完 `tr -dc '\0' < "<path>" | wc -c` 必须为 0。

后端根：`course-scheduling-server/src/main/java/com/css/`；测试根：`course-scheduling-server/src/test/java/com/css/`

## D1 改密吊销并返回新令牌

| 文件 | 改动 |
|---|---|
| `auth/service/TeacherService.java`（密） | 构造参数加 `JwtTokenProvider`（字段 + 唯一构造器自动注入）。`changePassword(Long teacherId, ChangePasswordRequest req)`：加 `@Transactional(rollbackFor = Exception.class)`；返回值 `LoginResultVO`。校验不变；`int newVersion = (teacher.getTokenVersion()==null?0:teacher.getTokenVersion()) + 1;` update 时额外 `.set(Teacher::getTokenVersion, newVersion)`；置 `teacher.setTokenVersion(newVersion)` / `setUpdatedAt(now)`；`String token = jwtTokenProvider.generate(teacherId, teacher.getPhone(), newVersion);` 返回 `new LoginResultVO(token, TeacherVO.from(teacher))` |
| `auth/controller/TeacherController.java`（密） | `changePassword` 返回 `ApiResponse<LoginResultVO>`，`return ApiResponse.ok(teacherService.changePassword(teacher.id(), request));`；方法注释与类注释同步（响应 = 新令牌 + 教师信息） |
| `docs/design/api-contract.md`（密，md） | `PUT/POST /api/teachers/me/password` 响应体由 `data=null` 改为 `LoginResultVO`（`token` + `teacher`），并说明成功即吊销该账号其他设备的旧令牌 |
| `auth/service/AuthService.java`（密） | refresh 注释已与实现一致（改密后 `tv` 不符一律拒），保持不变 |

## D2 会话绝对期限（`sst` claim）

| 文件 | 改动 |
|---|---|
| `common/config/JwtProperties.java` | 加 `private long maxSessionDays = 30L;` + getter/setter（跟随现有写法） |
| `resources/application.yml` | `app.jwt` 下加 `max-session-days: ${JWT_MAX_SESSION_DAYS:30}` |
| `common/security/JwtTokenProvider.java`（密） | 加常量 `CLAIM_SESSION_START = "sst"`；字段 `maxSessionSeconds = maxSessionDays * 86400L`（构造时 >0 校验）；新增 `generate(Long teacherId, String phone, int tokenVersion, long sessionStartEpochSecond)` 写入 `sst`；既有 3 参 `generate` 委派为 `sst = 当前 epoch 秒`（新会话）。新增 `public long sessionStartEpochSecond(String token)`：与 `parseExpired` 同一解析路径（允许过期），返回 `sst` claim，缺失时回落 `iat`。`parse` 与 `parseExpired` 共用校验：`now - sst > maxSessionSeconds` 抛 `MalformedJwtException`（上层统一映射未认证） |
| `auth/service/AuthService.java`（密） | `login`/`register` 保持用 3 参 `generate`（新会话起点）；`refresh`：`tv` 校验通过后取 `long sst = jwtTokenProvider.sessionStartEpochSecond(expiredToken);` 用 4 参 `generate(id, phone, currentVersion, sst)` 透传 `sst`；该调用放进既有 `try/catch (RuntimeException)` 内，异常 → `UNAUTHENTICATED` |

## D3 登录失败退避

| 文件 | 改动 |
|---|---|
| 新增 `auth/service/LoginAttemptGuard.java` | `@Component`；窗口 60s / 阈值 5 / 退避 60s（构造可传入，默认构造用常量）；`assertNotBlocked(String phone, String remoteAddr)`、`recordFailure(String phone, String remoteAddr)`、`clear(String phone, String remoteAddr)`、`reset()`（测试用）。两维度 key：`"p:"+phone`、`"ip:"+addr`，null/空白跳过。内部 `ConcurrentHashMap` + 惰性清理（不启定时线程）。被阻止时抛 `BizException.of(ErrorCode.LOGIN_FAILED)`（40102，文案不区分原因） |
| `auth/service/AuthService.java`（密） | 新增 `login(LoginRequest req, SourceClient source, String remoteAddr)`：入口 `guard.assertNotBlocked`；账号不存在/密码不符 → `guard.recordFailure` 后抛 `LOGIN_FAILED`；成功 → `guard.clear`。保留 2 参 `login(req, source)` 委派 `remoteAddr=null` |
| `auth/controller/AuthController.java`（密） | `login` 方法加 `jakarta.servlet.http.HttpServletRequest request` 参数，传 `request.getRemoteAddr()`；注释写明不信任 `X-Forwarded-For` |

## D4 输入长度

| 文件 | 改动 |
|---|---|
| `auth/dto/LoginRequest.java`（已明文） | `password` 加 `@Size(max = 20, message = "密码不能超过 20 个字符")` |
| `auth/dto/DeleteTeacherRequest.java`（密） | `password` 加 `@Size(max = 20, message = "密码不能超过 20 个字符")` |
| `auth/dto/RefreshTokenRequest.java`（密） | `token` 加 `@Size(max = 2048, message = "token 过长")` |
| `feedback/controller/FeedbackController.java` | `assist` 加 `@Valid`：`assist(@Valid @RequestBody(required = false) FeedbackAssistRequest req)` |
| `student/service/StudentService.java`（密） | `page(Long teacherId, StudentQuery q)` 入口校验 `q.keyword()`：`trim` 后 `length() > 20` → `BizException.param("keyword", "搜索关键字不能超过 20 个字符")` |
| `student/service/StudentFilterService.java` | `page(Long teacherId, StudentFilterQuery q)` 同上 |
| `lesson/service/LessonService.java` | `page(Long teacherId, LessonQueryParam p)` 入口同上（`p.keyword()`） |
| `feedback/service/FeedbackService.java` | `inbox(String token, FeedbackInboxQuery query)` 入口同上（`query.keyword()`） |

校验写法：`if (kw != null && kw.trim().length() > 20) throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");`

## D5 上传魔数

`common/file/FileService.java`（已明文）`upload(MultipartFile file, Long teacherId)`：在扩展名 + Content-Type 校验之后、落盘之前，读文件头 <=12 字节校验：
- `jpg`/`jpeg`：`FF D8 FF`
- `png`：`89 50 4E 47`
- `gif`：前 6 字节 `GIF87a` 或 `GIF89a`
- `webp`：字节 0-3 `RIFF` 且 8-11 `WEBP`
不符或长度不足 → `throw BizException.of(ErrorCode.UPLOAD_INVALID, "文件内容与文件类型不符")`。用 `try (InputStream in = file.getInputStream())` 读头，后续写盘重新取流。

## D6 nginx 安全响应头

`deploy/nginx.conf`：server 块（现第 39 行 `add_header Cache-Control ... always;` 旁）追加 4 头（均带 `always`）：`X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy: same-origin`、`Content-Security-Policy`（值见 design D6）。`location ^~ /api/agent/` 已有 `add_header X-Accel-Buffering no always;`，nginx 规则下该 location 会丢继承 → 在该 location 内重复这 4 个安全头。加完 grep `add_header` 确认每个自带 `add_header` 的 location 都带全 4 个安全头。

## 前端

| 文件 | 改动 |
|---|---|
| `course-scheduling-web/src/api/auth.ts` | `changePassword(req: ChangePasswordReq): Promise<LoginResultVO>` |
| `src/components/ChangePasswordDialog.vue` | `submit()` 取返回 `const res = await changePassword(...)`，成功后调用 auth store 的 `setToken(res.token)`（确认 `stores/auth.ts` 现有方法名），再走原有成功提示与关闭 |
| `src/views/admin/PausedStudentsView.vue`、`src/views/admin/lessons/DeferredPendingDrawer.vue`、`src/views/admin/lessons/LegacyPendingDrawer.vue`、`src/views/workbench/components/StudentsDirectory.vue` | 各自搜索 `<el-input>` 加 `maxlength="20"`（保留原有 clearable/placeholder/style） |

## 测试

- `AuthApiTest.java`（密）：改密后旧 token 调 `GET /api/teachers/me` 401/40101；改密响应返回新 token 且新 token 可用；连续 5 次错密码后（含正确密码）仍 40102；用例间用 `LoginAttemptGuard.reset()` 隔离。
- `JwtTokenProviderTest.java`（明文）：`sst` 写读往返；`max-session-days` 设 0/极小值时 `parse`/`parseExpired` 拒绝；无 `sst` 的旧令牌回落 `iat`。
- `FileServiceTest.java`（明文）：伪造扩展名返回 40005；jpg/png/gif/webp 正常通过；过短文件拒绝。
- 前端：`ChangePasswordDialog` 相关 spec（如 `layouts.spec.ts` 或独立 spec）若 mock `changePassword` 返回 `null` 需同步；搜索框测试断言 `maxlength` 若已有同类断言可参照。
