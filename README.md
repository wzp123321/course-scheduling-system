# 独立教师课程管理系统（course-scheduling-system）

面向独立中小学教师的**一对一课程经营工具**：从学生建档、排课、上课确认，到按月收费单、少上折价、退课退费，形成一条可追溯的经营闭环。多教师之间数据隔离，所有写操作留痕（备注、图片）。

三端共用一套后端：**Web 工作台 + 管理后台**（同一 Vue 工程的两个路由区）+ **教师自用微信小程序** + **Spring Boot 单体服务**。架构与运行方式见各子工程 README：

- 后端 → [course-scheduling-server/README.md](course-scheduling-server/README.md)
- 前端 → [course-scheduling-web/README.md](course-scheduling-web/README.md)
- 小程序 → [course-scheduling-miniapp/README.md](course-scheduling-miniapp/README.md)

## 项目效果

### 工作台 · 驾驶舱

进入工作台的第一屏：本月排课 / 已完成 / 实际收入 / 在读学生四个指标，今日课表与「需要处理」待办（资金待办、上月漏点、顺延待补、停课待复课）并排，下方是课次状态分布与近 6 个月课量趋势。左侧视图可切到今日课程、月度概况、月度明细、学生与课程。

![工作台驾驶舱](docs/screenshots/workbench-cockpit.png)

### 工作台 · 月度概况

已上节数与实收按不同口径归月（已上按课程日期、实收按收款日期），近 6 个月节数与收入横向对比，切换月份即可回看历史。

![工作台月度概况](docs/screenshots/workbench-month.png)

### 管理后台 · 首页

按月汇总的教务首页：指标卡、近 6 个月排课与完成趋势、实际收入趋势、课次状态分布、学生课时排行、最近课次。首次登录会显示「新手指引」四步清单（添加学生 → 排课 → 标记完成 → 登记收款），完成后可随时回看。

![管理后台首页](docs/screenshots/admin-dashboard.png)

### 排课管理

整月月历排课：左侧是学生清单与顺延待补池，拖入格子即排课；支持「复制上月课表」「按周重复」「导出模板 / 导出课表」，保存时统一校验冲突并同步收费单。暂停待排、调课、顺延补课都落在同一份月历草稿里，保存前只确认顺延清单。

![排课管理](docs/screenshots/admin-schedule.png)

### 学生档案

学生列表按状态筛选（在读 / 暂停 / 结课 / 退课），点开「详情」是右侧抽屉：档案、收费标准、课程轮次、已上 / 顺延 / 有效课次汇总，以及课次、收费单、退费单、操作记录四个 Tab；改价、变更状态都从档案发起并留痕。

![学生档案](docs/screenshots/admin-student-profile.png)

### 课次管理

按时间、学生、学科、状态筛选全部课次；已完成 / 部分上课 / 请假可互改纠错，支持补录课后记录，上月的顺延待补在列表顶部单独提示。

![课次管理](docs/screenshots/admin-lessons.png)

### 收费单与退费单

收费单每生每月一张、内部分学科明细行；金额按「节数 × 单价快照 − 上月少上折价」预生成，支持标记已收 / 撤销收款 / 导出。退费单分「未挂账退款」与「退课退费」两块，退课整退结算。

![收费单](docs/screenshots/admin-bills.png)

![退费单](docs/screenshots/admin-refunds.png)

## 功能一览

| 端 / 模块 | 能力 |
| --- | --- |
| 工作台（`/workbench`） | 驾驶舱、今日课程（点完成 / 部分上课 / 请假）、月度概况、月度明细、学生与课程 |
| 教务（`/admin`） | 学生管理、停课与待复课、排课管理、课次管理、时段模板 |
| 账务（`/admin`） | 收费单（收款 / 撤销收款 / 导出）、退费单（退课退费 + 未挂账退款） |
| 数据（`/admin`） | 操作记录：按时间、学生、对象与动作追溯全部业务留痕 |
| 设置（`/admin`） | 学科管理（只读展示，当前仅语文）、开发者收件箱（使用反馈） |
| 微信小程序 | 今日、月度、收费、我的四个 Tab；手机号登录 + 微信授权绑定 |
| 教师助手（可选） | 管理后台与工作台的右侧抽屉，只生成预览，写操作须教师确认后才执行；默认关闭，未接入模型时不影响原页面 |

## 快速体验

| 组件 | 版本 |
| --- | --- |
| JDK / Maven | 21 / 3.9+ |
| MySQL | 5.7 或 8.0（统一 `utf8mb4_unicode_ci`） |
| Node.js / pnpm | 22 / 10 |

```bash
# 1. 建库、建表、导入演示数据（详见后端 README）
mysql -uroot -p123456 -e "CREATE DATABASE IF NOT EXISTS course_scheduling DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
for f in course-scheduling-server/src/main/resources/db/v1.0/*.sql; do
  mysql -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < "$f"
done
mysql -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < docs/seed/demo_teacher.sql
mysql -uroot -p123456 --default-character-set=utf8mb4 course_scheduling < docs/seed/demo_data.sql

# 2. 启动后端（默认 dev profile，监听 8080）
cd course-scheduling-server && mvn -B package && java -jar target/course-scheduling-server-1.0.0.jar --spring.profiles.active=dev

# 3. 启动前端（http://127.0.0.1:19399；Vite 默认把 /api 反代到远程，本机联调需指定本地后端）
cd course-scheduling-web && pnpm install --frozen-lockfile
VITE_PROXY_TARGET=http://127.0.0.1:8080 pnpm dev
```

- 演示账号：`13800138000` / `password1`（仅本地开发库，数据归属 `css_teacher.id = 1`）。
- 工作台地址：`http://127.0.0.1:19399/workbench`；根路径跳 `/admin`，未登录进 `/login`。

## 目录结构

```text
course-scheduling-system/
├─ course-scheduling-server/    Spring Boot 3.4 后端（Java 21、MyBatis-Plus、MySQL）
├─ course-scheduling-web/       Vue 3 + Vite + TypeScript 前端（/admin、/workbench）
├─ course-scheduling-miniapp/   微信小程序（原生 WXML/WXSS + TypeScript）
├─ deploy/                      Nginx 生产示例、部署说明与种子数据
├─ scripts/                     部署脚本与助手评估脚本
├─ docs/                        PRD、流程图、设计文档、截图与演示数据
├─ openspec/                    变更提案、设计、任务清单（已归档）
└─ README.md
```

## 文档

- [产品需求文档](docs/PRD.md) — 产品定位、概念模型、功能范围、状态机、账务规则。
- [业务流程图](docs/flowchart.md)
- [接口契约](docs/design/api-contract.md) — 统一响应体、错误码、全部 `/api` 端点。
- [后端设计](docs/design/backend-design.md)
- [前端设计](docs/design/frontend-design.md)
- [数据库结构](docs/design/schema.sql)
- [变更提案](openspec/changes/archive/2026-12-28-course-core-design/proposal.md) / [设计说明](openspec/changes/archive/2026-12-28-course-core-design/design.md) / [任务清单](openspec/changes/archive/2026-12-28-course-core-design/tasks.md)
- [Nginx 生产示例](deploy/nginx.conf) / [服务器部署手册](deploy/README-server.md)

## 第一版不做边界

- 家长端、师生撮合 / 师资搜索、班级课与小班插班。
- 消息通知、课前提醒、订阅消息、短信、站内通知。
- 支付网关、自动对账、部分收款、欠费统计 / 提醒 / 清单（无「欠费」概念）。
- 签到定位、课堂录像、到课自动置状态（课次由老师手动点完成 / 部分上课 / 请假）。
- 周期规则自动生成排课、跨月调课。
- 学科增删改（第一版仅只读展示）、给学生增加第二门课的入口。
- 语音识别、安全-国密。
