# Design

## Context

- 会话：无状态 JWT（HS256，`sub=teacherId`、`phone`、`tv=tokenVersion`，有效期 7 天）。过期后前端 `POST /api/auth/refresh` 带旧令牌换发新令牌（`parseExpired` 验签 + 账号状态 + `tv` 校验）。`token_version` 只在注销账号时自增，改密码不动。`changePassword` 返回 `null`。
- 登录无失败计数与退避。
- 查询 DTO（`StudentQuery`、`StudentFilterQuery`、`LessonQueryParam`、`FeedbackInboxQuery`）是手动组装的 record，不走 `@Valid` 绑定；`LoginRequest`、`DeleteTeacherRequest`、`RefreshTokenRequest` 只有 `@NotBlank`；`FeedbackController.assist` 未挂 `@Valid`。
- 上传：`FileService.upload` 校验大小、扩展名白名单、`Content-Type` 前缀，落盘名为 UUID + 白名单扩展名。
- 部署：`deploy/nginx.conf` 未设安全响应头；前端越权、无 `v-html`，令牌存 localStorage。

## Goals / Non-Goals

**Goals:**

- 改密后其他设备旧令牌不可用且不可刷新；当前设备不被迫重新登录。
- 会话最长 30 天，到期需重新登录。
- 登录失败有基本退避；输入有长度上限；上传内容有魔数校验；响应带基础安全头。

**Non-Goals:**

- 不做服务端登出、不做令牌黑名单/白名单表、不引入 Redis。
- 不做 `/uploads/**` 鉴权改造与签名 URL。
- 不做登录验证码、账号锁定与告警。

## Decisions

### D1 改密吊销：令牌版本自增 + 返回新令牌

`changePassword` 在同一事务内 `token_version = token_version + 1` 并签发携带新版本号的 JWT，`POST /api/teachers/me/password` 返回 `LoginResultVO`（token + teacher），与登录/刷新同构。前端 `changePassword` 改为返回 `LoginResultVO`，`ChangePasswordDialog` 成功后 `authStore.setToken(res.token)`。

备选：改密成功后前端清会话跳登录。改动更小但体验差，且改密成功后本次操作还要重新登录。不采用。

### D2 会话绝对期限：会话起始时间 claim + 30 天上限

登录/注册签发令牌时写入 `sst`（会话起始时间，epoch 秒），刷新时原样带入新令牌；刷新校验 `now - sst <= 上限`，超限视为未认证（40101）。上限配置 `app.jwt.max-session-days`，默认 30，可用环境变量覆盖。旧令牌无 `sst` 时退回用 `iat` 作为会话起始时间，避免上线即强制全员重新登录。

备选：引入 refresh token 表持久化会话。能精细吊销但需要新表与新流程，单人单机场景过重。不采用。

### D3 登录失败退避：进程内计数

按手机号与来源地址两个维度各自计数，窗口 60 秒、失败 5 次后进入 60 秒退避；退避期间直接返回 `LOGIN_FAILED`（40102，文案不区分退避与密码错误）；成功登录清零。数据存于进程内 `ConcurrentHashMap`，定时清理过期项。来源地址取 `remoteAddr`，不信任 `X-Forwarded-For`（反向代理后为 127.0.0.1，以手机号维度为主）。

备选：落库失败记录。需要写库与清理任务，收益不匹配。不采用。

### D4 输入长度：Service 层校验 + DTO 注解

查询关键字在对应 Service 入口统一校验（关键字去空白后长度 ≤20，超限 40001，字段名 `keyword`）。`LoginRequest.password`、`DeleteTeacherRequest.password` 加 `@Size(max = 20)`；`RefreshTokenRequest.token` 加 `@Size(max = 2048)`；`FeedbackController.assist` 挂 `@Valid`（`FeedbackAssistRequest` 字段上已有 `@Size`）。前端 4 个搜索框（`PausedStudentsView`、`DeferredPendingDrawer`、`LegacyPendingDrawer`、`StudentsDirectory`）加 `maxlength="20"`。

### D5 上传魔数校验

`FileService.upload` 在扩展名与 `Content-Type` 校验后读取文件头若干字节比对魔数：JPEG `FF D8 FF`、PNG `89 50 4E 47`、GIF `GIF87a`/`GIF89a`、WEBP `RIFF....WEBP`；不符抛 `UPLOAD_INVALID`（40005）。用流读取并在读取后仍正常落盘。

### D6 安全响应头

在 `deploy/nginx.conf` 的 server 块加 `add_header`：`X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy: same-origin`、`Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; font-src 'self' data:; frame-ancestors 'self'; base-uri 'self'; form-action 'self'`（均带 `always`）。注意 nginx `add_header` 继承规则：子 location 若自带 `add_header` 会丢掉上级头，需在带 `add_header` 的 location 内重复或收敛到 server 级。

## Risks / Trade-offs

[CSP 可能挡住内联样式或 blob 预览] → 首版放开 `style-src 'unsafe-inline'` 与 `img-src data: blob:`；实现后在浏览器验证登录页、表格、图片上传预览与导出。

[30 天绝对期限使长期设备需重新登录] → 产品接受；期限配置化，可按需调整。

[代理后来源地址恒为 127.0.0.1，IP 维度退避退化为全局] → 以手机号维度为主，IP 维度仅作补充；单教师部署时全局退避也符合预期。

[旧令牌无 `sst` claim] → 以 `iat` 兜底，不产生上线强退。

[既有前端测试断言改密返回 `null`] → 同步更新类型与用例。
