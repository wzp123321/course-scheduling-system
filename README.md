# 独立教师课程管理系统（course-scheduling-system）

面向多教师的**一对一课程经营工具**：从学生建档、排课、上课确认，到按月收费单、少上折价、退课退费，形成一条可追溯的经营闭环。多教师之间数据隔离，所有写操作留痕（备注、图片）。

## 项目当前状态

- OpenSpec change `course-core-design` 已完成 W0–W5，任务清单 `39/39` 全部勾选。
- 后端 / 前端自动化测试与构建通过；当前自测：后端 **263 tests**、前端 **38 files / 326 tests**（以实际执行输出为准）。
- 浏览器运行时验证与问题修复记录见 `.sdd/runtime-verification*.md`；自动化测试与构建明细见 `.sdd/self-test-report.md`。

## 第一版范围

- **两个 Web 端（同一 Vue 工程的两个路由区）**
  - `/admin`：管理后台（看板、学生、排课、课次、时段、收费单、退费单、学科只读等）。
  - `/workbench`：Web 工作台（今日课表、本月排课、上月漏点、待办与完成 / 部分上课 / 请假操作）。
- **后端**：Spring Boot 3.4.5 单体服务（Java 21），REST API 统一前缀 `/api`，JWT 鉴权，MySQL 存储（建表脚本按模块拆分在 `db/v1.0/`，表统一 `css_` 前缀，不做迁移）。
- **第一版数据**：学科字典只读，仅内置一条「语文」；数据模型已按多学科预留。
- **不做**：见文末「第一版不做边界」。

## 教师助手（teacher-agent-assistant）前端入口

管理后台（`/admin`）与工作台（`/workbench`）页头都提供「教师助手」入口，点击打开右侧抽屉；入口与抽屉由 `course-scheduling-web/src/components/agent/*` 提供，状态在 `src/stores/agent.ts`，接口封装在 `src/api/agent.ts`。主要约定：

- 助手只生成**预览**；涉及写操作必须由教师点击卡片上的「确认执行」，请求体只带 `expectedRevision`。模型回复中出现的“确认/执行”等文字不会触发任何写入。确认结果未知时先 `GET` 对账，不会自动重放；只有明确可重试错误才出现「重试同一动作」。
- 引导类建议只做站内跳转与定位（学生、排课、课次、账单、退费、工作台课次），不会自动提交或代填原页面表单；跳转后保持原页面自己的校验与权限。
- 抽屉/事件流只在本地区域内生效；关闭抽屉、切换区域或离开页面只停止本地订阅，不会取消服务端正在执行的动作。页面上下文快照只发送白名单字段（见 `docs/design/api-contract.md` §17）。
- 助手默认关闭；连接配置按 profile 分开：`dev` / `prod` 使用 `APP_AGENT_ENABLED`、`APP_AGENT_BASE_URL`、`APP_AGENT_API_KEY`、`APP_AGENT_MODEL`、`APP_AGENT_ALLOWED_BASE_URLS`；`test` 使用独立的 `APP_AGENT_TEST_ENABLED`、`APP_AGENT_TEST_BASE_URL`、`APP_AGENT_TEST_API_KEY`、`APP_AGENT_TEST_MODEL`、`APP_AGENT_TEST_ALLOWED_BASE_URLS`。**同一个进程只注入当前环境对应的那一组变量**——Spring 的环境变量优先级高于 profile yml，若同一进程同时存在生产的 `APP_AGENT_*`，仍会覆盖 `test` 下的占位配置。超时、限额、提示词版本等公共参数仍在 `application.yml`，统一用不带前缀的 `APP_AGENT_*` 覆盖；完整键名见 `course-scheduling-server/.env.example`。未启用或模型配置不完整时，原页面所有功能不受影响。API Key 只配置在后端进程环境变量中，前端不保存、不展示任何模型密钥或 baseUrl。
- 工具按需下发（v2）：每轮模型请求只带按区域/页面/意图选出的工具子集，跨领域或拒答后可二阶段补发（上限 `APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS`，默认 2）；模型若调用未下发工具直接返回 `TOOL_NOT_ALLOWED`。每次模型调用的阶段与工具清单写入 `css_agent_run.tool_route_json`（可空列）。设置 `APP_AGENT_TOOL_ROUTING_MODE=full` 可一键回退为 v1 全量下发。
- 澄清候选生命周期（v2）：带候选的助手消息在 `meta_json.clarification` 写入 `createdAt`/`turnIndex`/`topicGroup`；超过 `APP_AGENT_CLARIFICATION_TTL_SECONDS`（默认 600）、轮次间隔超过 `APP_AGENT_CLARIFICATION_MAX_TURNS`（默认 1）或切换话题后候选自动失效，失效候选不再注入提示，也不再拦截后续写操作引用（旧格式缺生命周期字段的消息按失效处理）。
- 生产经 Nginx 反代时，`/api/agent/` 需对 SSE 关闭代理缓冲/缓存/压缩并设置足够长的读超时（`deploy/nginx.conf` 已提供 `proxy_buffering off`、`proxy_cache off`、`gzip off`、180s 超时；后端同时返回 `X-Accel-Buffering: no`）。Nginx 若重新压缩或缓冲事件流，助手进度可能延迟或断流。

接口与字段、SSE 事件/重连、错误码、19 个引导意图映射见 `docs/design/api-contract.md` §17；前端 store/组件/交互口径与测试落点见 `docs/design/frontend-design.md` §9。前端验证命令不变：在 `course-scheduling-web/` 执行 `pnpm typecheck`、`pnpm test`、`pnpm build`。

### 真实模型评估（可选，手动运行）

`tasks.md` 6.3 的真实模型评估脚手架在 [`scripts/agent-eval/`](scripts/agent-eval/README.md)：固定中文金标清单（9 类、23 条，含 `tool_routing` 3 条与候选生命周期多轮用例）、轮询式脚本与报告说明。无模型环境可先执行 `node scripts/agent-eval/run-agent-eval.mjs --dry-run` 离线校验清单；真实运行需要已启用模型的后端和隔离教师 JWT（`AGENT_EVAL_BASE_URL`、`AGENT_EVAL_TOKEN`）。默认安全模式只产生预览、不确认；只有 `AGENT_EVAL_ALLOW_WRITES=1` 才可能在 `confirm_execution` 用例调用确认并修改隔离环境的真实数据。评估报告只写入本地的 `scripts/agent-eval/reports/`（已忽略），不属于 `mvn test`/`pnpm test` 的前置，仓库不包含真实模型评估通过结论，`--dry-run` 通过也不代表评估通过。2026-12-28 在隔离库 `course_scheduling_eval` 用真实 `deepseek-chat` 跑过 6 条无夹具依赖用例（R01/R02/R03/G02/I01/T02），6/6 通过；其余 17 条需补齐隔离夹具后再跑，不能据此宣称全量通过。

## 目录结构

```text
course-scheduling-system/
├─ course-scheduling-server/                         Spring Boot 单体后端
│  ├─ src/main/java/com/css/        业务代码（auth、student、schedule、lesson、billing 等）
│  ├─ src/main/resources/
│  │  ├─ application.yml            公共配置（端口、MyBatis、Jackson、助手调优默认值等）
│  │  ├─ application-dev.yml        本机开发 profile：本机 MySQL、开发占位 JWT、上传目录
│  │  ├─ application-prod.yml       生产 profile：只读环境变量，无默认口令 / 密钥
│  │  └─ db/v1.0/                   建表脚本（v1.0，按模块拆分：01_auth.sql ~ 09_agent.sql）
│  ├─ src/test/                     单元 / 集成测试（application-test.yml 指向测试库）
│  └─ pom.xml
├─ course-scheduling-web/                        Vue 3 + Vite + Element Plus 前端
│  ├─ src/                          路由、页面、API、状态管理等（/admin、/workbench）
│  ├─ .env.development              开发环境 VITE_API_BASE=/api
│  ├─ .env.production               生产环境 VITE_API_BASE=/api
│  ├─ vite.config.ts                开发端口 19399，代理 /api、/uploads 到后端 8080；build 时 base 切到 /web/courseSchedulingWeb/
│  ├─ package.json
│  └─ pnpm-lock.yaml
├─ deploy/
│  └─ nginx.conf                    生产 Nginx 示例（静态托管 + /api、/uploads 反代）
├─ docs/                            PRD、流程图与设计文档
├─ openspec/changes/archive/  已归档变更（提案、设计、任务清单）
├─ prototype/                       UI 原型
└─ README.md
```

> 工程命名：后端工程目录 `course-scheduling-server`（Maven artifactId 同名，打包产物 `course-scheduling-server-1.0.0.jar`）；前端工程目录 `course-scheduling-web`（`package.json` 的 `name` 为 `course-scheduling-web`）。原 `backend/`、`frontend/` 目录已重命名。

## 环境要求

| 组件    | 版本         | 说明                                            |
| ------- | ------------ | ----------------------------------------------- |
| JDK     | 21           | 后端编译与运行                                  |
| Maven   | 3.9+         | 后端构建、测试                                  |
| MySQL   | 5.7 或 8.0   | 库与表统一使用 `utf8mb4` / `utf8mb4_unicode_ci` |
| Node.js | 22           | 前端构建与开发                                  |
| pnpm    | 10           | 前端包管理（仓库使用 `pnpm-lock.yaml`）         |
| Nginx   | 生产环境需要 | 生产静态托管与反向代理；仅本地开发可不装        |

## 数据库初始化

默认连接：`127.0.0.1:3306`，用户名 `root`，密码 `123456`。默认使用开发库 `course_scheduling`；自动化测试使用独立测试库 `course_scheduling_test`。**两个库都需要先建好。**

```sql
CREATE DATABASE IF NOT EXISTS `course_scheduling`      DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS `course_scheduling_test` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

也可用命令行一次创建：

```bash
mysql -h127.0.0.1 -P3306 -uroot -p123456 -e "CREATE DATABASE IF NOT EXISTS course_scheduling DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; CREATE DATABASE IF NOT EXISTS course_scheduling_test DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
```

- 建表脚本在 `course-scheduling-server/src/main/resources/db/v1.0/`（当前 v1.0，按模块拆分为多个 `.sql`，表统一 `css_` 前缀），不做迁移，需按文件名顺序手工导入：
  ```bash
  for f in course-scheduling-server/src/main/resources/db/v1.0/*.sql; do
    mysql -h127.0.0.1 -P3306 -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < "$f"
  done
  ```
- 脚本是全新库建表脚本，库里已有同名 `css_` 前缀表时需先删库重建再导入。
- 不要改动连接信息以外的其他初始内容。
- 如本机连接不是上述默认值，改 `course-scheduling-server/src/main/resources/application-dev.yml` 的 `spring.datasource.*`，或按「配置覆盖」用环境变量覆盖。
- 测试会自动清理并重建 `course_scheduling_test`，请勿把测试库指向真实业务库。

### 本地演示数据

空库按上面脚本建表后，可导入新表（`css_`）演示数据：

```bash
mysql -h127.0.0.1 -P3306 -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < docs/seed/demo_teacher.sql
mysql -h127.0.0.1 -P3306 -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < docs/seed/demo_data.sql
```

- 演示账号：`13800138000` / `password1`（仅本地开发库）。
- 演示数据归属 `css_teacher.id = 1`，覆盖学生、课程、时段、课次、账单、退费、操作记录等场景；导入会先删除 `id >= 100` 的同表演示数据（时段为 `id >= 200`）。
- 修改场景日期或数据量后可重新生成：`python docs/seed/generate_demo_data.py 1 > docs/seed/demo_data.sql`。

## 配置覆盖

后端按 Spring Profile 区分环境，**同一份 jar，启动时用 `SPRING_PROFILES_ACTIVE` 选择**：

| Profile | 配置文件                                  | 用途 / 数据源                                                                | 激活方式                                                                        |
| ------- | ----------------------------------------- | ---------------------------------------------------------------------------- | ------------------------------------------------------------------------------- |
| `dev`   | `src/main/resources/application-dev.yml`  | 本机开发：`127.0.0.1:3306/course_scheduling`，开发占位 JWT，`./data/uploads` | 启动参数 `--spring.profiles.active=dev` 或环境变量 `SPRING_PROFILES_ACTIVE=dev` |
| `test`  | `src/test/resources/application-test.yml` | 仅自动化测试：`course_scheduling_test`，测试上下文启动时重建                 | 测试类上的 `@ActiveProfiles("test")`，不要用于部署                              |
| `prod`  | `src/main/resources/application-prod.yml` | 生产：所有基础配置都来自环境变量，**无默认值**                               | `SPRING_PROFILES_ACTIVE=prod`                                                   |

公共配置（端口、MyBatis、Jackson、教师助手调优默认值等）在 `application.yml`；环境专属的数据源、JWT 密钥、上传目录放在各自 profile 文件。未显式指定 profile 时默认使用 `dev`（本机开发），所以本机直接点运行也能启动；**生产必须显式设置 `SPRING_PROFILES_ACTIVE=prod`**，否则会回落到本机开发默认值。

教师助手的**连接配置**（开关、base-url、api-key、model、allowed-base-urls）同样按 profile 拆分：`dev` / `prod` 读取 `APP_AGENT_*`，`test` 读取独立的 `APP_AGENT_TEST_*`（`application-test.yml`）；连接配置不在公共 `application.yml` 中。超时、限额、提示词/schema 版本等与 env 无关的参数仍留在公共配置。

`dev` / `test` / `prod` 的差异项都可用环境变量覆盖（Spring Boot 宽松绑定）；`prod` 不提供任何默认口令或密钥，缺任一项启动即失败：

| 环境变量                     | 对应配置                     | 默认值 / 说明                                            |
| ---------------------------- | ---------------------------- | -------------------------------------------------------- |
| `SERVER_PORT`                | `server.port`                | `8080`                                                   |
| `SPRING_DATASOURCE_URL`      | `spring.datasource.url`      | dev 默认本机 `course_scheduling`；**prod 必填**          |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | dev 默认 `root`；**prod 必填**                           |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | dev 默认 `123456`；**prod 必填**                         |
| `APP_JWT_SECRET`             | `app.jwt.secret`             | dev 为占位值；**prod 必填**，≥ 32 字节随机长密钥         |
| `APP_UPLOAD_DIR`             | `app.upload.dir`             | dev 默认 `./data/uploads`；**prod 必填**，持久化绝对路径 |

本机若需要覆盖但不想设置环境变量，可新建 `course-scheduling-server/config/application-local.yml`（已被 `.gitignore` 忽略，也不会打进 jar），然后用 `--spring.profiles.active=dev,local` 启动，`local` 中的值优先于 `dev`。

## 后端：本地运行

在仓库根目录执行：

```bash
cd course-scheduling-server
mvn -B test          # 运行单元 / 集成测试，连 course_scheduling_test（会清理并重建该库）
mvn -B package       # 打包，产物 target/course-scheduling-server-1.0.0.jar
java -jar target/course-scheduling-server-1.0.0.jar --spring.profiles.active=dev
```

- 未指定 profile 时默认走 `dev`（本机 MySQL 默认值）；也可以显式加 `--spring.profiles.active=dev`，或在 IDEA 里设置环境变量 `SPRING_PROFILES_ACTIVE=dev`。
- 启动前确保 MySQL 已运行、`course_scheduling` 已创建并已按 `db/v1.0/*.sql` 建表；启动日志会显示 8080 端口监听。
- 本地 `mvn -B test` 与 `mvn -B package` 均需可用的 MySQL；测试库缺失会导致测试失败。
- `java -jar` 建议在 `course-scheduling-server/` 目录执行，默认上传目录 `./data/uploads` 将落在该目录下。
- 启动后先登录（`POST /api/auth/login`，写请求需带 `X-Source-Client`，如 `web-admin`）取得 `data.token`，再带 `Authorization: Bearer <token>` 访问 `http://127.0.0.1:8080/api/meta/enums`，应返回 `code = 0` 的枚举 JSON；匿名仅允许注册 / 登录接口，未带令牌访问该接口会返回 401。
- 生产启动前请先替换 JWT 密钥（见「生产部署」与「生产必改项」）。

## 前端：本地运行

```bash
cd course-scheduling-web
pnpm install --frozen-lockfile   # 按 lockfile 安装依赖
pnpm dev                         # 开发服务器 http://127.0.0.1:19399
pnpm test                        # Vitest 单元测试
pnpm build                       # 类型检查 + 构建，产物在 course-scheduling-web/dist/
```

- 开发端口固定 `19399`（`strictPort`）；开发期 base 为 `/`，`/api`、`/uploads` 由 Vite 代理到 `http://127.0.0.1:8080`，因此需先启动后端。
- 生产构建（`pnpm build`）时 base 自动切为 `/web/courseSchedulingWeb/`，产物资源与路由均带该前缀；开发构建不受影响。
- 构建优化：`manualChunks` 将 vue / element-plus / axios 独立分包（业务入口约 21KB，依赖包可长缓存）；生产 `esbuild` 去除 `console`/`debugger`；`target: es2020`、CSS 分包、≤4KB 资源内联、hash 文件名。配合 Nginx `gzip`（见 `deploy/nginx.conf`），element-plus 包 929KB → gzip 约 300KB 传输。
- 浏览器打开 `http://127.0.0.1:19399/`（跳转 `/admin`），未登录会进入 `/login`；登录页可切换「立即注册」创建教师账号。工作台地址为 `http://127.0.0.1:19399/workbench`。
- 前端只请求同源相对路径 `/api/**`、`/uploads/**`，不配置后端绝对地址；生产由 Nginx 同源反代。

## 测试与自测

自动化命令：

```bash
# 后端（仓库根目录）
cd course-scheduling-server
mvn -B test            # 单元 / 集成测试；测试库 course_scheduling_test 会被清理并重建
mvn -B package         # 打包；产物 target/course-scheduling-server-1.0.0.jar

# 前端
cd ../course-scheduling-web
pnpm test              # Vitest 单元测试
pnpm build             # vue-tsc --noEmit && vite build
```

覆盖范围概览：

- 后端：认证 / 教师画像、学生与状态机、排课保存与冲突、课次与部分上课折价、收费单 / 退费 / 未挂账退款、工作台与看板、操作日志、文件上传、跨教师数据隔离，以及 8.1/8.2 完整业务闭环与边界集成。
- 前端：API 请求层与 401 处理、auth/enums/subjects stores、路由守卫、排课棋盘 / 拖拽 / 草稿与选择持久化、工作台与课次操作、账务页、公共组件、金额 / 时长 / 日期 / 表单等工具函数与文案边界。

结果记录：

- [.sdd/self-test-report.md](.sdd/self-test-report.md) — 自动化测试、构建结果、已修复问题与已知限制。
- [.sdd/runtime-verification.md](.sdd/runtime-verification.md) — 首轮浏览器运行时验证（6.10 / 7.1 / 7.4 / 8.3）。
- [.sdd/runtime-verification-after-rename.md](.sdd/runtime-verification-after-rename.md) — 目录重命名后的聚焦回归。
- [.sdd/runtime-verification-fixes.md](.sdd/runtime-verification-fixes.md) — 本轮 3 项修复后的聚焦浏览器复测。
- `.sdd/e2e/`、`.sdd/e2e-after-rename/` 等 `.sdd/e2e*/` 目录是本地截图 / Playwright 脚本证据，仅本地留存、不提交；根 `.gitignore` 已忽略本地 e2e 证据目录（新增证据目录时请同步忽略项）。

## 生产部署

以下以 Linux 为例，部署目录 `/opt/course-scheduling` 为**示例**，可按实际环境替换；仓库不依赖任何本机盘符路径。

**一键部署脚本**：Linux 服务器执行 `DB_NAME=course_scheduling DB_USER=css DB_PASSWORD='<密码>' bash scripts/deploy.sh`（自动构建、建库/增量升级、部署 jar 与 dist、生成随机 JWT secret、安装 systemd 与 Nginx 并做健康检查；支持 `--dry-run` / `--skip-build`，可选注入 `APP_AGENT_*`）。Windows 本机联调可执行 `powershell -ExecutionPolicy Bypass -File scripts/deploy-local.ps1`（支持 `-WithAgent -AgentApiKey '...'`）。密钥只进进程环境或权限 600 的 env 文件，不写入仓库。

### 1. 构建制品

在仓库根目录执行：

```bash
(cd course-scheduling-server && mvn -B package)
(cd course-scheduling-web && pnpm install --frozen-lockfile && pnpm build)
```

产出：

- 后端：`course-scheduling-server/target/course-scheduling-server-1.0.0.jar`
- 前端：`course-scheduling-web/dist/`（`index.html` 与 `assets/`）

### 2. 准备部署目录并拷贝

```bash
sudo mkdir -p /opt/course-scheduling/server \
              /opt/course-scheduling/data/uploads \
              /usr/share/nginx/html/web

sudo cp course-scheduling-server/target/course-scheduling-server-1.0.0.jar /opt/course-scheduling/server/
sudo cp -r course-scheduling-web/dist /usr/share/nginx/html/web/courseSchedulingWeb

sudo chown -R <运行用户>:<运行用户> /opt/course-scheduling/data/uploads
```

说明：

- 前端以子路径对外提供，访问入口为 `/web/courseSchedulingWeb/`。整个构建产物文件夹放到 `/usr/share/nginx/html/web/courseSchedulingWeb/`（索引为 `/usr/share/nginx/html/web/courseSchedulingWeb/index.html`），Nginx 用 `root /usr/share/nginx/html` + `location ^~ /web/` 映射（见 `deploy/nginx.conf`）。
- `/opt/course-scheduling/data/uploads` 是上传目录，需对后端运行用户可写；建议纳入备份，且不要放在前端静态目录中。
- 上面 `chown` 中的 `<运行用户>` 是占位符，请替换为实际运行后端的系统用户（专用账号或 Nginx 运行用户均可）。
- 若 Nginx html 根目录不同，替换 `root`（即 `__FRONTEND_ROOT__`）并使用对应的拷贝目标；后端部署目录不同则同步调整 `APP_UPLOAD_DIR`。

### 3. 安装 Nginx 配置

`deploy/nginx.conf` 是一个完整 conf.d 文件（含 `map` + `server` 块，示例监听 `8081`），放入 Nginx 的 http 上下文（如 `/etc/nginx/conf.d/`）：

```bash
sudo cp deploy/nginx.conf /etc/nginx/conf.d/course-scheduling.conf
sudo sed -i 's|__FRONTEND_ROOT__|/usr/share/nginx/html|' /etc/nginx/conf.d/course-scheduling.conf
sudo nginx -t
sudo systemctl reload nginx
```

- 必须把 `root __FRONTEND_ROOT__;` 中的占位符替换为 Nginx html 根目录（默认 `/usr/share/nginx/html`，其下含 `web/courseSchedulingWeb/`，可用上面的 `sed`）。
- 访问地址为 `http://<服务器地址>:<listen>/web/courseSchedulingWeb/`，根路径 `/` 会 302 到该入口。
- 配置已包含：`try_files $uri $uri/ /web/courseSchedulingWeb/index.html =404`（子路径 SPA 回退）、`/api/` 与 `/uploads/` 反代到后端（示例 `http://127.0.0.1:8080`，按实际后端端口调整）、`client_max_body_size 20m`、Host / X-Real-IP / X-Forwarded-For / X-Forwarded-Proto 代理头。
- 示例监听 `8081`：若前后端同机且后端也是 8080，用示例端口即可；若后端另占端口（如线上实际后端 18080、Nginx 对外 10097），改 `listen` 与 `proxy_pass` 即可，前端子路径不变。确保防火墙 / 安全组放行对外端口。
- 本 README 不要求在本机安装 Nginx；仅生产部署需要。

### 4. 启动后端（启动前先按 db/v1.0 建表）

```bash
cd /opt/course-scheduling/server

export SPRING_PROFILES_ACTIVE=prod
export APP_JWT_SECRET='<替换为至少 32 字节的随机长密钥>'
export APP_UPLOAD_DIR='/opt/course-scheduling/data/uploads'
export SPRING_DATASOURCE_URL='jdbc:mysql://<host>:3306/course_scheduling?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true'
export SPRING_DATASOURCE_USERNAME='<最小权限用户名>'
export SPRING_DATASOURCE_PASSWORD='<强密码>'

java -jar course-scheduling-server-1.0.0.jar
```

- `prod` profile 不提供默认口令或密钥：上面 `SPRING_PROFILES_ACTIVE`、`APP_JWT_SECRET`、`APP_UPLOAD_DIR`、`SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` 少任意一项都会启动失败（fail fast），不会退回本机开发库或占位 JWT。教师助手默认仍关闭，启用时再按上文注入 `APP_AGENT_*`（`APP_AGENT_API_KEY` 只放服务端进程环境，不写入配置文件）。
- 启动前先确保目标库已创建，并按文件名顺序导入 `course-scheduling-server/src/main/resources/db/v1.0/*.sql`（含学科与字典种子）。
- 上述为前台启动示例；生产建议由 systemd 等进程管理器托管，并保证环境变量随服务注入。
- 后端默认监听 `8080`，应与 Nginx 配置中的反代地址一致；如需改端口，同时调整 `deploy/nginx.conf` 的 `proxy_pass`。

### 5. 访问验证

1. 浏览器访问 `http://<服务器地址>:8080/web/courseSchedulingWeb/`（8080 为示例线上对外端口；根路径 `/` 会自动 302 到该入口），未登录会跳转 `/web/courseSchedulingWeb/login`，登录页可正常打开；首次可切换「立即注册」。
2. 登录后进入工作台（`/web/courseSchedulingWeb/workbench`）；直接刷新 `/web/courseSchedulingWeb/admin/students` 等深链接也应正常（SPA 回退生效）。
3. 登录后携带 `Authorization: Bearer <token>` 访问 `http://<服务器地址>:8080/api/meta/enums`，返回 `{"code":0,...}` 的枚举 JSON；未登录直接访问会返回 401（匿名仅允许注册 / 登录接口）。
4. 上传一张图片后，列表 / 详情中的 `/uploads/...` 链接应能正常显示（经 Nginx 反代到后端）。
5. 任务 8.3 的完整验收：按上述步骤从零启动，能访问登录页并完成登录。
6. 核对线上版本：访问 `http://<服务器地址>:8080/web/courseSchedulingWeb/about.json`，返回 `commitId`（构建时的 git HEAD）与 `date`（构建时间），与本地 `git rev-parse HEAD` 比对即可确认是否为最新代码。每次 `pnpm build` 会自动重新生成该文件（见 `course-scheduling-web/scripts/genCommitId.js`）。

### 6. 生产必改项

- **JWT secret**：`application-dev.yml` 中的 `change-me-to-a-random-secret-at-least-32-bytes-long!!` 仅为本地占位。生产必须通过 `APP_JWT_SECRET` 注入 ≥ 32 字节的随机密钥（`prod` profile 无默认值）；更换后已签发令牌全部失效。
- **上传目录**：dev 默认 `./data/uploads` 相对启动目录；生产必须通过 `APP_UPLOAD_DIR` 指向持久化、可写、已备份的绝对路径。
- **数据库连接**：`root/123456` 仅是本机开发默认值；生产必须通过 `SPRING_DATASOURCE_*` 注入最小权限账号和强密码，`prod` profile 不会回退到本机库。
- 生产环境不要暴露 MySQL 端口，且不要直接使用默认端口 / 默认口令。

## 常用验证命令

```bash
# 匿名可调用的只有 POST /api/auth/register 与 POST /api/auth/login；
# 两者都是写请求，仍需带 X-Source-Client。下面登录后从 data.token 取令牌。
curl -s -X POST http://127.0.0.1:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -H 'X-Source-Client: web-admin' \
  -d '{"phone":"13800000000","password":"<你的密码>"}'

# /api/meta/enums 需要 JWT：未带令牌返回 401，携带后才返回枚举
curl -i http://127.0.0.1:8080/api/meta/enums \
  -H 'Authorization: Bearer <token>'

# 经 Nginx 访问枚举接口（生产示例对外端口 8080），同样需要 Bearer token
curl -i http://127.0.0.1:8080/api/meta/enums \
  -H 'Authorization: Bearer <token>'

# SPA 系统入口与深链接（应返回 200，根路径 302 到子路径）
curl -I http://127.0.0.1:8080/web/courseSchedulingWeb/
curl -I http://127.0.0.1:8080/web/courseSchedulingWeb/admin/students
curl -I http://127.0.0.1:8080/web/courseSchedulingWeb/workbench

# 查看数据库表
mysql -h127.0.0.1 -P3306 -uroot -p123456 -e "USE course_scheduling; SHOW TABLES;"
```

## 常见问题 / 排错

- **MySQL 版本与排序规则**：MySQL 5.7 / 8.0 均可，建库与建表统一使用 `utf8mb4_unicode_ci`；不要改回 MySQL 8 专属的 `utf8mb4_0900_ai_ci`。
- **`/api/meta/enums` 返回 401**：该接口需要 JWT；匿名只允许 `POST /api/auth/register`、`POST /api/auth/login`（写请求仍带 `X-Source-Client`）。先登录取得 `data.token`，再带 `Authorization: Bearer <token>`。
- **`mvn -B test` 失败先查测试库**：测试依赖 `course_scheduling_test`，且每次会清理重建；库不存在、连接信息不符或误指向开发 / 生产库都会出问题。
- **Nginx 访问 404 / 刷新深链接失败**：复制 `deploy/nginx.conf` 后必须把 `root __FRONTEND_ROOT__;` 替换为 Nginx html 根目录（默认 `/usr/share/nginx/html`，其下含 `web/courseSchedulingWeb/`），确认前端 `dist` 文件夹已放到该子目录，并执行 `nginx -t` 后 reload。
- **上传失败 / 重启后图片丢失**：`app.upload.dir` 默认 `./data/uploads` 相对启动目录；生产用 `APP_UPLOAD_DIR` 指向持久化绝对路径，并确保对后端运行用户可写、已备份。
- **JWT 失效或安全告警**：必须替换默认 `APP_JWT_SECRET` 占位值；更换后旧令牌会全部失效。
- **目录重命名后前端异常**：`backend/` → `course-scheduling-server/`、`frontend/` → `course-scheduling-web/` 后，需在 `course-scheduling-web/` 重新执行 `pnpm install --frozen-lockfile`，重建 `node_modules` 链接（不要只改目录名）。
- **端口与路径对应关系**：后端示例 `8080`（线上实际 18080）、Vite 开发 `19399`、Nginx 对外示例 `8081`（线上实际 10097）；前端统一通过子路径 `/web/courseSchedulingWeb/` 访问，改端口时同步调整 Nginx `listen`/`proxy_pass` 与访问地址。
- **测试数据与开发库隔离**：`course_scheduling` 是开发库、`course_scheduling_test` 是测试库；自动化测试会清理测试库，请勿让测试指向开发 / 生产库，也不要在开发库保存不可恢复的数据。

## 文档

- [产品需求文档](docs/PRD.md) — 产品定位、概念模型、功能范围、状态机、账务规则。
- [业务流程图](docs/flowchart.md)
- [接口契约](docs/design/api-contract.md) — 统一响应体、错误码、全部 `/api` 端点。
- [后端设计](docs/design/backend-design.md)
- [前端设计](docs/design/frontend-design.md)
- [数据库结构](docs/design/schema.sql)
- [变更提案](openspec/changes/archive/2026-12-28-course-core-design/proposal.md)
- [设计说明](openspec/changes/archive/2026-12-28-course-core-design/design.md)
- [任务清单](openspec/changes/archive/2026-12-28-course-core-design/tasks.md)
- [Nginx 生产示例](deploy/nginx.conf)
- [UI 原型](prototype/index.html)

## 第一版不做边界

- 小程序、家长端、师生撮合 / 师资搜索、班级课与小班插班。
- 消息通知、课前提醒、订阅消息、短信、站内通知。
- 支付网关、自动对账、部分收款、欠费统计 / 提醒 / 清单（无「欠费」概念）。
- 签到定位、课堂录像、到课自动置状态（课次由老师手动点完成 / 部分上课 / 请假）。
- 周期规则自动生成排课、跨月调课。
- 学科增删改（第一版仅只读展示）、给学生增加第二门课的入口。
- 教师注销与学生物理删除已支持：账号注销（`POST /api/teachers/me/delete`）为软删除并自增 `token_version` 使全部旧 JWT 失效；JWT 解析后校验账号存在、未注销与令牌版本，杜绝不存在账号凭有效签名访问。学生物理删除（`POST /api/students/{id}/delete`）级联清理名下课次、课后记录、收费单、退费单、未挂账退款与操作记录，不可恢复。已有库升级先执行 `course-scheduling-server/src/main/resources/db/upgrade/2026-12-28-teacher-security.sql`。
- 语音识别
- 安全-国密
