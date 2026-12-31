# security-hardening Specification

## Purpose
为系统建立最小安全防护基线：所有接收文本输入的接口在服务端限制字段长度（查询关键字、密码、令牌等），上传图片校验内容真实类型，HTTP 响应附带安全响应头，避免超长输入、伪装扩展名上传与常见浏览器侧风险。

## Requirements

### Requirement: 文本输入长度上限
所有接收文本输入的接口 SHALL 在服务端对长度设限：列表查询关键字去空白后 MUST 不超过 20 个字符；登录密码与注销账号校验密码 MUST 不超过 20 个字符；令牌换发请求携带的令牌 MUST 不超过 2048 个字符。超过上限的请求 MUST 返回参数校验失败（40001），不得进入业务处理。前端对应的搜索输入框 SHALL 将可输入长度限制为同一上限。

#### Scenario: 超长关键字被拒绝
- **WHEN** 学生列表或课次列表查询的 keyword 去空白后超过 20 个字符
- **THEN** 系统返回 40001，并在字段错误中指出 keyword

#### Scenario: 超长密码被拒绝
- **WHEN** 登录请求的密码超过 20 个字符
- **THEN** 系统返回 40001，不进行密码比对

#### Scenario: 搜索框限制输入长度
- **WHEN** 教师在任一列表搜索框粘贴超过 20 个字符
- **THEN** 输入框只保留前 20 个字符

### Requirement: 反馈辅助接口字段校验
使用反馈的 AI 辅助提问接口 SHALL 对请求体应用字段长度约束（类别 ≤20、标题 ≤100、描述 ≤2000）；超限请求 MUST 返回参数校验失败（40001）。

#### Scenario: 超长标题请求辅助提问
- **WHEN** 客户端以超过 100 个字符的标题调用 AI 辅助提问接口
- **THEN** 系统返回 40001，不调用模型

### Requirement: 上传图片文件头校验
上传接口 SHALL 在校验扩展名与 Content-Type 之外，校验文件头魔数与声明格式一致（JPEG、PNG、GIF、WEBP）；不一致时 MUST 拒绝并返回上传不合规（40005）。允许的扩展名集合保持不变（jpg/jpeg/png/webp/gif）。

#### Scenario: 伪造扩展名被拒绝
- **WHEN** 上传扩展名为 .png 但文件内容不是图片的文件
- **THEN** 系统返回 40005，文件不落盘

#### Scenario: 合法图片通过
- **WHEN** 上传文件头为合法 PNG 魔数的 .png 文件且大小合规
- **THEN** 系统保存文件并返回访问地址

### Requirement: HTTP 安全响应头
生产部署的前端与接口响应 SHALL 附带 `X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy: same-origin` 与 `Content-Security-Policy`；CSP SHALL 限制脚本与连接为同源，仅允许同源样式与内联样式，图片允许 data/blob 预览地址，不得放开脚本 `unsafe-eval`。

#### Scenario: 响应携带安全头
- **WHEN** 客户端请求前端页面或接口
- **THEN** 响应包含上述四个响应头，脚本策略为同源且不含 unsafe-eval
