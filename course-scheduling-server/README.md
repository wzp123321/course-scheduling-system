# course-scheduling-server — 后端技术架构

Spring Boot 3.4.5 单体后端（Java 21），REST API 统一前缀 `/api`，JWT 鉴权，MySQL 存储。包根 `com.css`，打包产物 `target/course-scheduling-server-1.0.0.jar`。部署、运行、测试命令沿用根目录历史说明，已并入本文。

## 技术栈

| 关注点 | 选型 | 说明 |
| --- | --- | --- |
| 运行时 | JDK 21 / Spring Boot 3.4.5 | 单机单体，不引入 MQ、定时任务框架等中间件 |
| Web | spring-boot-starter-web + validation | 统一响应体 `ApiResponse {code, message, data}`，参数校验走 Bean Validation |
| 安全 | spring-boot-starter-security + JJWT 0.12.6 | 无状态会话；HS256，载荷 `sub=teacherId`、`phone`、`tv`（令牌版本）、`sst`（会话起始时间）；默认 7 天有效、绝对会话上限 30 天 |
| 持久层 | MyBatis-Plus 3.5.9（含 mybatis-plus-jsqlparser 分页插件） + MySQL Connector/J | 下划线转驼峰、自增主键、`/mapper/**/*.xml` 自定义 SQL |
| 测试 | spring-boot-starter-test + spring-security-test | 测试库 `course_scheduling_test`，测试上下文启动时重建 |
| 工具 | Lombok、Jackson（`Asia/Shanghai`、`yyyy-MM-dd HH:mm:ss`） | 上传大小 5MB/文件、20MB/请求，白名单扩展名 `jpg,jpeg,png,webp,gif` |

## 分层与请求链路

```text
HTTP 请求
  └─ Spring Security 过滤链（无状态、关 csrf/formLogin/httpBasic）
       ├─ JwtAuthenticationFilter  解析 Bearer → 校验教师存在 / 未注销 / token 版本一致 → LoginTeacher 进上下文
       └─ SourceClientFilter       写请求校验 X-Source-Client ∈ {web-admin, web-workbench, miniapp}
  └─ Controller（@RestController，/api/**）
       ├─ @CurrentTeacher LoginTeacher   当前登录教师（参数解析器注入，业务层只拿 teacherId 做数据隔离）
       └─ Service  @Transactional 写事务
            ├─ TeacherWriteLock.lock(teacherId)   SELECT ... FOR UPDATE 锁教师行，同一教师写入串行化
            ├─ Mapper（MyBatis-Plus BaseMapper / XML）
            └─ OperationLogger.append(...)       写 css_operation_log + 绑定 css_attachment，传播级别 MANDATORY（业务回滚留痕不残留）
  └─ GlobalExceptionHandler    BizException(ErrorCode) → ApiResponse 统一错误码；字段错误 → fieldErrors
```

- **鉴权**：仅 `POST /api/auth/register`、`/login`、`/refresh`、`/wechat/bind`、`GET /uploads/**`、`/error` 放行，其余 `/api/**` 需 JWT；缺失或失效统一由 `RestAuthenticationEntryPoint` 输出 HTTP 401 + `{"code":40101,...}`。
- **数据隔离**：所有业务表带 `teacher_id`；教师账号注销为软删除（置 `deleted_at` 并自增 `token_version`，旧令牌立即失效）。
- **锁序**：`teacher 行 → (确认时) agent_action 行 → 业务行/资源行`，任何事务不得反向取锁。
- **来源端**：`SourceClient` 枚举一套定义（`web-admin` / `web-workbench` / `miniapp` / `system`），Web 与小程序请求头必须带前三个之一，`system` 仅服务端内部使用。

## 模块划分

| 包 | 职责 |
| --- | --- |
| `auth` | 教师注册 / 登录 / 刷新 / 改密 / 注销、微信绑定、画像与引导已读（guide-ack） |
| `student` | 学生档案、学生状态机（在读 / 暂停 / 结课 / 退课）、复课、按学科定价 `student_price` |
| `subject` | 学科字典（只读，内置语文，模型层按多学科建模） |
| `slot` | 时段模板与默认时段，月历列头使用；已排课次保留时间快照 |
| `schedule` | 整月排课草稿、冲突校验、复制上月 / 按周重复、保存时同步收费单、顺延待补 |
| `lesson` | 课次状态流转（完成 / 部分上课 / 请假 / 暂停待排 / 顺延待补）、课后记录、纠错 |
| `billing` | 收费单（每生每月一张 + 学科明细 + 少上折价）、退费单（退课整退 / 未挂账退款）、收款与撤销收款 |
| `dashboard` | 管理后台首页统计：按月指标、6 个月趋势、状态分布、学生排行、最近课次 |
| `workbench` | 工作台：驾驶舱、今日课程、月度概况 / 明细、待办（漏点、顺延、停课待复课、未挂账退款） |
| `onboarding` | 新手上手清单四项完成态（是否有学生 / 排课 / 已完成课次 / 已收账单） |
| `feedback` | 使用反馈与开发者收件箱（JSON 文件落盘，口令保护） |
| `region` | 行政区划字典（省市区查询与地址解析） |
| `agent` | 教师助手：会话、运行、工具调用、预览-确认动作、SSE 事件流（见下文） |
| `common` | 安全（JWT / 来源端 / 参数解析）、统一响应与错误码、枚举、字典、操作日志、文件上传、教师写锁、配置、追踪、金额 / 月份 / 时间工具 |

## 数据模型

建表脚本在 `src/main/resources/db/v1.0/`，按模块拆成 `01_auth.sql` ~ `10_region.sql`，表统一 `css_` 前缀，不做迁移脚本，全新库按文件名顺序手工导入。

| 领域 | 表 |
| --- | --- |
| 账号 | `css_teacher` |
| 学生 | `css_subject`、`css_student`、`css_student_price`、`css_course` |
| 排课 | `css_slot`、`css_default_slot`、`css_lesson`、`css_lesson_note` |
| 账务 | `css_bill`、`css_bill_item`、`css_bill_deduction`、`css_refund`、`css_refund_item`、`css_refund_pending` |
| 留痕 | `css_operation_log`、`css_attachment` |
| 字典 | `css_dict_item`、`css_region` |
| 助手 | `css_agent_conversation`、`css_agent_message`、`css_agent_run`、`css_agent_run_event`、`css_agent_tool_call`、`css_agent_action` |

完整 DDL 见 [docs/design/schema.sql](../docs/design/schema.sql)，字段口径见 [docs/design/backend-design.md](../docs/design/backend-design.md)。

## 配置与环境

配置按 Spring Profile 拆分，同一份 jar 启动时用 `SPRING_PROFILES_ACTIVE` 选择；公共配置在 `application.yml`，环境专属的数据源、JWT 密钥、上传目录在各自 profile 文件。未显式指定时默认 `dev`，**生产必须显式 `SPRING_PROFILES_ACTIVE=prod`**。

| Profile | 配置文件 | 用途 / 数据源 |
| --- | --- | --- |
| `dev` | `src/main/resources/application-dev.yml` | 本机开发：`127.0.0.1:3306/course_scheduling`、开发占位 JWT、`./data/uploads` |
| `test` | `src/test/resources/application-test.yml` | 自动化测试：`course_scheduling_test`，上下文启动时重建，不要用于部署 |
| `prod` | `src/main/resources/application-prod.yml` | 生产：全部基础配置来自环境变量，**无默认值，缺项启动失败** |

环境变量（键名与空示例见 [`.env.example`](.env.example)，Spring Boot 不自动读 `.env`，需注入进程环境）：

| 环境变量 | 对应配置 | 说明 |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | — | `dev` / `prod` |
| `SERVER_PORT` | `server.port` | 默认 `8080` |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | `spring.datasource.*` | dev 有本机默认值；**prod 必填** |
| `APP_JWT_SECRET` | `app.jwt.secret` | ≥ 32 字节随机串；**prod 必填** |
| `APP_UPLOAD_DIR` | `app.upload.dir` | 持久化绝对路径；**prod 必填** |
| `APP_SCHEDULE_*` | `app.schedule.*` | 排课可编辑窗口（默认当月今天及之后 + 下月整月） |
| `APP_FEEDBACK_DIR` / `APP_FEEDBACK_DEVELOPER_TOKEN` | `app.feedback.*` | 反馈文件目录与收件箱口令；口令为空时收件箱不可用 |
| `APP_WECHAT_APPID` / `APP_WECHAT_SECRET` | `app.wechat.*` | 小程序登录；任一为空时绑定接口返回 40105，小程序退化为手机号密码登录 |
| `APP_AGENT_*` | `app.agent.*` | 教师助手连接与调优参数，按 profile 分命名空间（见下节） |

本机临时覆盖：新建 `config/application-local.yml`（已忽略、不打进 jar），用 `--spring.profiles.active=dev,local` 启动，`local` 优先于 `dev`。

## 数据库初始化与演示数据

默认连接 `127.0.0.1:3306`，`root` / `123456`；开发库 `course_scheduling` 与测试库 `course_scheduling_test` **都要先建好**：

```sql
CREATE DATABASE IF NOT EXISTS `course_scheduling`      DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS `course_scheduling_test` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

```bash
# 建表：全新库，库里已有同名 css_ 表需先删库重建；不要改连接信息以外的初始内容
for f in src/main/resources/db/v1.0/*.sql; do
  mysql -h127.0.0.1 -P3306 -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < "$f"
done

# 本地演示数据（仓库根目录执行）：账号 13800138000 / password1，数据归属 css_teacher.id = 1
mysql -h127.0.0.1 -P3306 -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < ../docs/seed/demo_teacher.sql
mysql -h127.0.0.1 -P3306 -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < ../docs/seed/demo_data.sql
```

- 演示数据覆盖学生、课程、时段、课次、账单、退费、操作记录；导入会先删 `id >= 100` 的演示数据（时段 `id >= 200`）。
- 修改场景日期或数据量后可重新生成：`python ../docs/seed/generate_demo_data.py 1 > ../docs/seed/demo_data.sql`。
- 测试会自动清理并重建 `course_scheduling_test`，切勿把测试库指向真实业务库。

## 本地运行与测试

```bash
mvn -B test          # 单元 / 集成测试，连 course_scheduling_test（会清理并重建该库）
mvn -B package       # 打包，产物 target/course-scheduling-server-1.0.0.jar
java -jar target/course-scheduling-server-1.0.0.jar --spring.profiles.active=dev
```

- 启动前确保 MySQL 已运行、`course_scheduling` 已建表；在 `course-scheduling-server/` 目录执行 `java -jar`，默认上传目录 `./data/uploads` 落在此目录。
- 自测：`mvn -B test` 与 `mvn -B package` 均需可用 MySQL；启动后 `POST /api/auth/login`（写请求带 `X-Source-Client: web-admin`）取 `data.token`，再带 `Authorization: Bearer <token>` 访问 `POST /api/meta/enums` 应返回 `code = 0`，匿名访问返回 401。
- 覆盖范围：认证 / 教师画像、学生与状态机、排课保存与冲突、课次与部分上课折价、收费单 / 退费 / 未挂账退款、工作台与看板、操作日志、文件上传、跨教师数据隔离，以及完整业务闭环与边界集成。测试明细见 [`.sdd/self-test-report.md`](../.sdd/self-test-report.md)。

## 教师助手（agent 模块）

模型调用、会话、运行状态全部在服务端，前端只消费 SSE 事件与调用 REST。

- **预览-确认模型**：助手只生成预览；写操作必须教师点卡片「确认执行」，请求体只带 `expectedRevision`。模型回复里的「确认 / 执行」文字不触发任何写入；确认结果未知时先 `GET` 对账，不自动重放，只有明确可重试错误才出现「重试同一动作」。
- **引导类建议**只做站内跳转与定位，不会自动提交或代填原页面表单。
- **SSE**：`/api/agent/` 生产反代需关闭代理缓冲 / 缓存 / 压缩并设置长读超时（`deploy/nginx.conf` 已配 `proxy_buffering off`、`proxy_cache off`、`gzip off`、180s 超时；后端同时返回 `X-Accel-Buffering: no`）。
- **连接配置按 profile 分开**：`dev` / `prod` 用 `APP_AGENT_*`，`test` 用独立的 `APP_AGENT_TEST_*`；同一进程只注入当前环境对应的一组（Spring 环境变量优先级高于 profile yml）。超时、限额、提示词 / schema 版本等公共参数在 `application.yml`。API Key 只放服务端进程环境，前端不保存、不展示任何密钥或 baseUrl。未启用或模型配置不完整时，原页面功能不受影响。
- **工具按需下发（v2）**：每轮只带按区域 / 页面 / 意图选出的工具子集，跨领域或拒答后可二阶段补发（上限 `APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS`，默认 2）；模型调用未下发工具返回 `TOOL_NOT_ALLOWED`。每次模型调用的阶段与工具清单落 `css_agent_run.tool_route_json`。`APP_AGENT_TOOL_ROUTING_MODE=full` 可一键回退全量下发。
- **澄清候选生命周期（v2）**：带候选的助手消息在 `meta_json.clarification` 记 `createdAt` / `turnIndex` / `topicGroup`；超 `APP_AGENT_CLARIFICATION_TTL_SECONDS`（默认 600）、轮次差超 `APP_AGENT_CLARIFICATION_MAX_TURNS`（默认 1）或切换话题后候选失效，不再注入提示、不再拦截写操作引用。
- **真实模型评估**：脚手架在 [`scripts/agent-eval/`](../scripts/agent-eval/README.md)（9 类 23 条中文金标，含 `tool_routing` 与候选生命周期多轮用例）。离线校验 `node scripts/agent-eval/run-agent-eval.mjs --dry-run`；真实运行需已启用模型的后端与隔离教师 JWT（`AGENT_EVAL_BASE_URL`、`AGENT_EVAL_TOKEN`），默认只产预览不确认，`AGENT_EVAL_ALLOW_WRITES=1` 才会改动隔离环境数据。报告只写本地 `scripts/agent-eval/reports/`（已忽略）。

接口与字段、SSE 事件 / 重连、错误码、19 个引导意图映射见 [docs/design/api-contract.md](../docs/design/api-contract.md) §17。

## 生产部署

一键部署（Linux）：`DB_NAME=course_scheduling DB_USER=css DB_PASSWORD='<密码>' bash scripts/deploy.sh`，自动构建、建库 / 增量升级、部署 jar 与 dist、生成随机 JWT secret、安装 systemd 与 Nginx 并健康检查；支持 `--dry-run` / `--skip-build`，可选注入 `APP_AGENT_*`。脚本默认 `BACKEND_PORT=18080`、`NGINX_PORT=10097`、`DEPLOY_DIR=/opt/course-scheduling`、`ENV_FILE=/etc/default/course-scheduling`。Windows 本机联调可用 `scripts/deploy-local.ps1`。

手工部署（示例目录 `/opt/course-scheduling`，仓库不依赖本机盘符）：

```bash
(cd course-scheduling-server && mvn -B package)
(cd course-scheduling-web && pnpm install --frozen-lockfile && pnpm build)

sudo mkdir -p /opt/course-scheduling/server /opt/course-scheduling/data/uploads /usr/share/nginx/html/web
sudo cp course-scheduling-server/target/course-scheduling-server-1.0.0.jar /opt/course-scheduling/server/
sudo cp -r course-scheduling-web/dist /usr/share/nginx/html/web/courseSchedulingWeb
sudo chown -R <运行用户>:<运行用户> /opt/course-scheduling/data/uploads

# Nginx：deploy/nginx.conf 是完整 conf.d 文件（含 map + server，示例监听 8081）
sudo cp deploy/nginx.conf /etc/nginx/conf.d/course-scheduling.conf
sudo sed -i 's|__FRONTEND_ROOT__|/usr/share/nginx/html|' /etc/nginx/conf.d/course-scheduling.conf
sudo nginx -t && sudo systemctl reload nginx
```

```bash
cd /opt/course-scheduling/server
export SPRING_PROFILES_ACTIVE=prod
export APP_JWT_SECRET='<至少 32 字节的随机长密钥>'
export APP_UPLOAD_DIR='/opt/course-scheduling/data/uploads'
export SPRING_DATASOURCE_URL='jdbc:mysql://<host>:3306/course_scheduling?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true'
export SPRING_DATASOURCE_USERNAME='<最小权限用户名>'
export SPRING_DATASOURCE_PASSWORD='<强密码>'
java -jar course-scheduling-server-1.0.0.jar
```

- 前端对外入口 `/web/courseSchedulingWeb/`（`location ^~ /web/` + `root __FRONTEND_ROOT__;`，`try_files ... /web/courseSchedulingWeb/index.html =404` 子路径 SPA 回退，`/api/` 与 `/uploads/` 反代到后端，`client_max_body_size 20m`）。
- `prod` 无默认口令 / 密钥，上面六个变量少任意一项启动即失败；助手默认关闭，启用时再注入 `APP_AGENT_*`。
- 生产必改：**JWT secret**（dev 占位值不可用，更换后旧令牌全部失效）、**上传目录**（持久化、可写、已备份、不放静态目录）、**数据库连接**（最小权限账号 + 强密码，不暴露 MySQL 端口）。
- 核对线上版本：`/web/courseSchedulingWeb/about.json` 返回构建时的 `commitId` 与 `date`（`pnpm build` 自动生成），与 `git rev-parse HEAD` 比对。
- 更多服务器操作（域名备案、HTTPS、systemd 单元）见 [`deploy/README-server.md`](../deploy/README-server.md)。

## 常见问题 / 排错

- **MySQL 排序规则**：建库建表统一 `utf8mb4_unicode_ci`，不要改回 MySQL 8 专属的 `utf8mb4_0900_ai_ci`。
- **接口返回 401**：先登录取 `data.token`；匿名仅允许注册 / 登录 / 刷新 / 微信绑定（写请求仍带 `X-Source-Client`）。
- **`mvn -B test` 失败**：先查 `course_scheduling_test` 是否存在、连接信息是否一致、是否误指向开发 / 生产库。
- **上传失败或重启后图片丢失**：`app.upload.dir` 默认相对启动目录，生产用 `APP_UPLOAD_DIR` 指持久化绝对路径。
- **Nginx 404 / 深链接刷新失败**：替换 `root __FRONTEND_ROOT__;`，确认 `dist` 已放到 `web/courseSchedulingWeb/`，`nginx -t` 后 reload。
- **端口对应**：后端默认 `8080`（部署脚本默认 `18080`），前端 Vite 开发 `19399`，Nginx 对外示例 `8081`（部署脚本默认 `10097`）；改端口同步改 `listen` / `proxy_pass` / 访问地址。
