# 教师助手后端部署配置

本文只说明后端包部署时教师助手（智能体）相关的配置与校验，完整的前后端部署步骤见根 `README.md`。

## 默认行为

- 教师助手默认关闭：`APP_AGENT_ENABLED=false`。
- 开关、端点、密钥、模型、白名单属于环境专属配置，放在 `application-dev.yml` / `application-test.yml` / `application-prod.yml`；公共的超时、限额、SSE 心跳、提示词版本等在 `application.yml`，全部可用同名 `APP_AGENT_*` 环境变量覆盖。
- 缺少模型配置不会让主应用启动失败，只在调用模型前拒绝；原页面所有功能不受影响。
- API Key 只配置在后端进程环境变量中，用于 `Authorization: Bearer <key>`；不写入配置文件、仓库或前端 `VITE_*`，不输出到日志与异常（`AgentProperties.toString()` 已排除 `apiKey`）。

## 启用所需的 5 个环境变量

| 环境变量 | 对应配置 | 说明 |
|---|---|---|
| `APP_AGENT_ENABLED` | `app.agent.enabled` | 总开关，设为 `true` 启用，默认 `false` |
| `APP_AGENT_BASE_URL` | `app.agent.base-url` | OpenAI 兼容端点前缀，仅允许 http/https；适配器自动拼接 `/chat/completions`，不要自己带上该后缀 |
| `APP_AGENT_API_KEY` | `app.agent.api-key` | 模型 API 密钥，只放服务端进程环境 |
| `APP_AGENT_MODEL` | `app.agent.model` | 请求体中的 `model`，必须非空 |
| `APP_AGENT_ALLOWED_BASE_URLS` | `app.agent.allowed-base-urls` | 逗号分隔的精确端点白名单，必须包含 `APP_AGENT_BASE_URL` 规范化后的值 |

`APP_AGENT_BASE_URL` 与白名单项的规范化规则：trim、scheme/host 转小写、去掉默认端口（80/443）与末尾斜杠；拒绝非 http/https、带 userinfo/query/fragment、缺少 host 或非法端口的 URL。请求不跟随重定向，也不访问模型响应中给出的 URL。

其余可选调优参数（连接/读取超时、最大步数、每 run 时限、每日 run/token 配额、并发、SSE 超时与心跳、消息与历史长度、工具调用上限、提示词/schema 版本等）均有默认值，完整键名见 `course-scheduling-server/.env.example`。

流式输出聚合参数（均可选，默认已配好）：`APP_AGENT_STREAM_FLUSH_CHARS`（默认 `32`，增量文本达到该字符数推送一次）与 `APP_AGENT_STREAM_FLUSH_INTERVAL_MS`（默认 `80`，距上次推送超过该毫秒数推送一次），先到者触发。回答文本以 `message.delta` 事件逐段推送，最终仍由 `message.completed` 定稿；无需修改 Nginx 或数据库表结构。

Spring Boot 不会自动读取 `.env` 文件。`.env.example` 只用于列出键名和空占位；真实值需由进程管理器或容器注入，例如 systemd `EnvironmentFile=`、Docker `--env-file`，或启动脚本中 `export`。根与后端 `.gitignore` 已忽略 `.env`、`.env.*`、`application-*.local.yml`、`application-local.yml`，且保留 `.env.example`。

## 工具路由与澄清候选配置（可选）

以下 4 项均有默认值，通常无需显式配置；越界值或非法路由模式会在启动时校验失败（fail-fast）。

| 环境变量 | 对应配置 | 默认值 | 取值/校验 | 作用 |
|---|---|---|---|---|
| `APP_AGENT_TOOL_ROUTING_MODE` | `app.agent.tool-routing-mode` | `selective` | `selective` / `full`（大小写不敏感）；其他值启动绑定失败 | `selective` 按需下发工具（基础只读集 + 分组扩展 + 写意图门控，最多补发）；`full` 恢复 v1 全量下发，用于上线等价验证与故障回退 |
| `APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS` | `app.agent.tool-route-max-expansions` | `2` | 整数 `0..2`，越界启动校验失败 | 每次运行二阶段补发次数上限；`0` 关闭补发 |
| `APP_AGENT_CLARIFICATION_TTL_SECONDS` | `app.agent.clarification-ttl-seconds` | `600` | 整数 `1..86400`，越界启动校验失败 | 澄清候选有效期（秒）；超期后候选失效，不再注入提示、不拦截新动作 |
| `APP_AGENT_CLARIFICATION_MAX_TURNS` | `app.agent.clarification-max-turns` | `1` | 整数 `0..20`，越界启动校验失败 | 候选可沿用的最大轮次差；`1` 表示仅紧邻下一轮，`0` 表示禁用候选复用 |

> 路由模式只切换工具下发，不改变澄清候选生命周期：`full` 模式下候选的 TTL/轮次/话题失效判定照常生效。

## 生产启动示例

```bash
export SPRING_PROFILES_ACTIVE=prod

# prod 必填的基础配置（缺任一项启动即失败）
export SPRING_DATASOURCE_URL='jdbc:mysql://<host>:3306/course_scheduling?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true'
export SPRING_DATASOURCE_USERNAME='<最小权限用户名>'
export SPRING_DATASOURCE_PASSWORD='<强密码>'
export APP_JWT_SECRET='<至少 32 字节的随机长密钥>'
export APP_UPLOAD_DIR='/opt/course-scheduling/data/uploads'

# 教师助手：不启用时以下 5 项全部省略
export APP_AGENT_ENABLED=true
export APP_AGENT_BASE_URL='<供应商 OpenAI 兼容端点前缀>'
export APP_AGENT_API_KEY='<模型密钥>'
export APP_AGENT_MODEL='<模型名>'
export APP_AGENT_ALLOWED_BASE_URLS='<与 BASE_URL 相同的规范化值>'

java -jar course-scheduling-server-1.0.0.jar
```

建表脚本在 `course-scheduling-server/src/main/resources/db/v1.0/*.sql`（统一 `css_` 前缀，按文件名顺序导入，含 `agent_run.tool_route_json` 可空列），后端启动不再执行 Flyway 迁移。已有库升级按 `db/upgrade/*.sql` 中的增量脚本执行（如 `2026-12-28-teacher-security.sql` 为 `css_teacher` 增加 `token_version` 与 `deleted_at`），脚本幂等，升级前先备份数据。

## 验证是否生效

先登录取得 JWT（`POST /api/auth/login`，写请求带 `X-Source-Client`），再带令牌调用：

```bash
curl -s http://127.0.0.1:8080/api/agent/status?area=admin \
  -H 'Authorization: Bearer <token>'
```

关注 `enabled`、`modelConfigured`、`disabledReason` 三个字段：

| `disabledReason` | 含义 | 处理 |
|---|---|---|
| `null` | 配置可用 | 可发起助手对话 |
| `DISABLED_BY_CONFIG` | `APP_AGENT_ENABLED` 未设为 `true` | 打开开关并重启 |
| `MODEL_CONFIG_INCOMPLETE` | `apiKey` / `model` / `baseUrl` 缺失或 URL 非法 | 补齐 5 项，检查 `baseUrl` 格式 |
| `ENDPOINT_NOT_ALLOWED` | `baseUrl` 规范化后不在白名单 | 把规范化后的 `baseUrl` 加入 `APP_AGENT_ALLOWED_BASE_URLS` |

## 部署注意点

1. **测试环境隔离**：`test` profile 使用独立的 `APP_AGENT_TEST_ENABLED` / `APP_AGENT_TEST_BASE_URL` / `APP_AGENT_TEST_API_KEY` / `APP_AGENT_TEST_MODEL` / `APP_AGENT_TEST_ALLOWED_BASE_URLS`。Spring 环境变量优先级高于 profile yml，同一进程不要同时注入生产的 `APP_AGENT_*`，否则会覆盖 `test` 的占位配置。
2. **Nginx SSE**：助手事件流走 `POST /api/agent/runs/{runId}/events`。`deploy/nginx.conf` 已对 `^~ /api/agent/` 关闭 `proxy_buffering`、`proxy_cache`、`gzip`，设置 180s 读超时并透传 `X-Accel-Buffering: no`；调整反代时保留这段配置，否则进度可能延迟或断流。
3. **回滚**：把 `APP_AGENT_ENABLED` 设回 `false` 并重启即可关闭助手，已有业务数据与表结构无需删除。若仅需回退工具路由行为，把 `APP_AGENT_TOOL_ROUTING_MODE` 设为 `full` 并重启即恢复 v1 全量下发，无需回滚数据库列。
