# Proposal

## Why

会话与输入防护有几处缺口：改密码不吊销旧令牌，且旧令牌可用过期令牌不断换发新令牌而无绝对期限；登录没有失败退避；查询关键字、登录/注销密码等文本输入缺少长度上限；上传图片只信扩展名与 Content-Type；HTTP 响应缺少安全头。

## What Changes

- 修改密码时递增令牌版本，此前签发的令牌（含过期换发）立即失效；改密接口返回新令牌，当前设备无感续用。
- 令牌过期换发增加 30 天绝对会话期限：登录时记录会话起始时间，换发时透传，超过期限拒绝刷新。
- 登录连续失败退避：同一手机号或来源地址 1 分钟内失败 5 次后进入 1 分钟退避（内存计数，无新增依赖）。
- 输入长度上限：列表查询关键字 ≤20、登录与注销校验密码 ≤20、刷新令牌 ≤2048；反馈 AI 辅助接口启用字段校验；前端对应搜索框限制输入长度。
- 上传图片增加文件头（魔数）校验，与扩展名不符即拒绝。
- 生产 Nginx 增加安全响应头：nosniff、X-Frame-Options、Referrer-Policy、CSP。
- 明确不做：服务端登出接口；`/uploads/**` 鉴权改造（UUID 文件名不可枚举，风险写入文档）。

## Capabilities

### New Capabilities

- `security-hardening`: 文本输入长度上限、上传图片文件头校验、HTTP 安全响应头。

### Modified Capabilities

- `teacher-account`: 会话鉴权补充刷新绝对期限与改密吊销语义；登录增加失败退避。

## Impact

- 后端：`AuthService`、`JwtTokenProvider`、`TeacherService`、`TeacherController`、`AuthController` 契约、`FileService`、`FeedbackController`、查询 DTO 与对应 Service；`docs/api-contract.md`；单测 `AuthApiTest`、`FileServiceTest`。
- 前端：`api/auth.ts` 的改密返回值、`ChangePasswordDialog.vue` 保存新令牌、4 个搜索框 `maxlength`。
- 部署：`deploy/nginx.conf`。
