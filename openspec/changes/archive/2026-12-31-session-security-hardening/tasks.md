# Tasks

## 1. 会话与令牌

- [x] 1.1 `TeacherService.changePassword` 同事务自增 `token_version` 并签发新令牌，`POST /api/teachers/me/password` 返回 `LoginResultVO`；同步 `docs/api-contract.md`。
- [x] 1.2 `JwtTokenProvider` 增加会话起始时间 `sst` claim 与绝对期限校验（`app.jwt.max-session-days`，默认 30，旧令牌以 `iat` 兜底），`AuthService` 登录/注册/刷新适配。
- [x] 1.3 `AuthService.login` 增加进程内失败退避（手机号 + 来源地址两维度，60 秒 5 次后 60 秒退避，返回 40102）。
- [x] 1.4 `AuthApiTest` 补用例：改密后旧令牌 401、新令牌可用、超期拒绝换发、连续失败退避。

## 2. 输入校验与上传

- [x] 2.1 查询关键字长度上限（学生列表/学生筛选/课次列表/反馈收件箱四个入口，超限 40001）；`LoginRequest`、`DeleteTeacherRequest` 密码加 `@Size(max = 20)`，`RefreshTokenRequest.token` 加 `@Size(max = 2048)`；`FeedbackController.assist` 挂 `@Valid`。
- [x] 2.2 `FileService.upload` 增加图片文件头魔数校验，`FileServiceTest` 补伪造扩展名用例。
- [x] 2.3 前端：`api/auth.ts` 改密返回 `LoginResultVO`、`ChangePasswordDialog` 保存新令牌；4 个搜索框加 `maxlength="20"`，同步受影响的类型与测试。

## 3. 部署与验证

- [x] 3.1 `deploy/nginx.conf` 增加安全响应头，并检查带 `add_header` 的 location 不丢失头继承。
- [x] 3.2 运行与本次改动直接相关的单个测试类（`AuthApiTest`、`FileServiceTest`）各一次并报告结果。
