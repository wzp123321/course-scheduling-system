# Design: miniapp-teacher-mobile

## Context

按 `docs/PRD.md` §10 / §13.3 / §13.5，三端共用后端 REST API 与 JWT，手机号是唯一主账号，小程序为教师自用移动入口。交互口径已落在 `docs/design/explorations/miniapp-prototype/index.html`（4 Tab：今日 / 月度 / 收费 / 我的）。

后端现状：`SourceClient.MINIAPP("miniapp")` 与 `SourceClientFilter` 已放行写请求来源端；今日概览、月度排课、月度上课情况、收费单、看板统计、点课与课后记录接口均已在 `docs/design/api-contract.md` 定义。差距只有一处：`docs/design/schema.sql` 的 `teacher` 表尚无 `openid` 列，也没有微信授权绑定接口；PRD §13.5 要求 `openid` 附属存教师表。

## Goals / Non-Goals

- Goals：以最小后端改动交付教师自用微信小程序；今日点课与月度 / 收费只读查询全部复用现有接口；保持与 Web 工作台同一套业务规则与数据口径。
- Non-Goals（设计层边界）：不复用 Web 端 Vue 组件或 Element Plus；不建家长端；不做消息通知 / 订阅消息授权；不在小程序实现任何排课、账务或退费写操作；不引入短信验证码服务。

## Decisions

### 1. 小程序工程形态：微信原生 + TypeScript
沿用 PRD 已定技术栈，新建独立工程 `course-scheduling-miniapp/`（WXML / WXSS + TypeScript，使用微信原生 tabBar）。
- 备选：uni-app / Taro 跨端复用 Web 组件 → 否决，PRD 已明确三端不跨端复用组件，且单人单机场景无需跨端框架成本。
- 视觉沿用主色 `#2b62e6`、灰底白卡片、无渐变装饰；今日 / 月度 / 收费 / 我的 4 Tab 与原型一致；不做 Web 端横向时段网格。

### 2. 账号绑定：`teacher.openid` 可空唯一列 + 绑定接口
- `teacher` 表新增 `openid VARCHAR(64) NULL COMMENT '微信 openid（附属标识，唯一）'`，建唯一索引 `uk_teacher_openid`（MySQL 允许多个 NULL，不影响既有教师）。
- 新增绑定接口 `POST /api/auth/wechat/bind`：入参 `code`（微信授权临时登录凭证）、`phone`、`password`；服务端以 `code` 换取 `openid`，按手机号查教师，校验密码，检查 `openid` 未被其他教师占用，写入 `teacher.openid` 后签发与 `POST /api/auth/login` 一致的 `LoginResultVO`。错误分支：手机号未注册返回 `40106`（仅本接口，前端单独提示「该手机号尚未注册，请先在电脑端注册教师账号」，并计入失败次数），密码错误或退避期统一 `40102`，`openid` 已被其他账号占用 `40904`；Web 端 `/api/auth/login` 仍统一 `40102` 不暴露账号是否存在。
- 新增解绑接口 `POST /api/auth/wechat/unbind`：清除当前教师 `openid`。
- 登录主流程不变：小程序绑定完成后本地持久化 JWT，后续复用 `/api/auth/refresh` 续期；手机号仍为唯一主账号，`openid` 仅作附属标识。
- 备选：短信验证码绑定 → 否决，当前无短信通道，需新增外部服务与费用；密码复用与 Web 端一致，代价最低。
- 备选：新增独立 `teacher_wechat` 表 → 否决，PRD 已明确 `openid` 附属存教师表，单人单机场景单列足够。

### 3. 接口复用映射（不新增业务接口）
| 小程序页面 | 复用接口 | 关键入参 / 口径 |
|---|---|---|
| 今日课表与统计 | `POST /api/workbench/overview` | 今日课次 + 今日统计，一次取齐 |
| 一键完成 | `POST /api/lessons/{id}/complete` | 可带备注与 ≤3 张图 |
| 部分上课 | `POST /api/lessons/{id}/partial` | 实上时长 + 少上折价由服务端计算 |
| 请假 | `POST /api/lessons/{id}/leave` | `reasonType` + `reasonDetail`（1–500 字）必填 + ≤3 张图 |
| 课后记录补录 / 修改 | `POST /api/lessons/{id}/note`、`/note/update` | 课后记录长度按表结构上限 |
| 图片上传 | `POST /api/files/upload` | 单课次 ≤3 张 |
| 月度·排课 | `POST /api/workbench/month-lessons` | `month=YYYY-MM`，按学科筛选，分页 size≤100 |
| 月度·实际上课 | `POST /api/workbench/attendance` | `month=YYYY-MM`，汇总 + 按学生明细 + 逐节明细 |
| 收费列表与详情 | `POST /api/bills`、`POST /api/bills/{id}` | `month=YYYY-MM`，已收 / 未收筛选；汇总取已收金额，与 `/api/dashboard/stats` 的 `actualIncome` 一致 |
| 枚举与教师信息 | `POST /api/meta/enums`、`POST /api/teachers/me` | 请假原因类目、课次状态文案、教师画像 |
| 令牌续期 | `POST /api/auth/refresh` | JWT 过期时引导重新授权登录 |

### 4. 请求封装与来源端留痕
统一请求层在每次请求注入 `Authorization: Bearer <token>`；所有写请求额外注入 `X-Source-Client: miniapp`，由后端 `SourceClientFilter` 校验并落 `operation_log.source_client`。错误码 `40003` 表示来源端缺失 / 非法，属客户端缺陷，直接提示；401 清除本地令牌并回到授权页。列表查询统一带请求序号防竞态，失败清空列表与总数，查询条件变化重置分页。

### 5. 月份状态与视图边界
「月度」页维护单一月份状态，驱动「排课」与「实际上课」两个视图，避免两处月份漂移；「收费」页独立维护自己的月份状态。三处只读页面均不渲染任何写操作按钮，直接引导到 Web 后台处理重操作。

### 6. 部署与配置
小程序请求域名指向现有 Nginx 网关（HTTPS），`request` 合法域名需在微信公众平台配置；后端 SecurityConfig 放行 `/api/auth/wechat/bind`（写请求仍由 `SourceClientFilter` 校验来源端），登录与刷新端点保持公开。

## Risks / Trade-offs

- [Risk] 微信 `code` 换取 `openid` 依赖 AppID / AppSecret 与服务器域名配置，开发期尚未取得 → Mitigation：接口层抽象 `WechatAuthService`，联调前用可切换的本地测试实现跑通绑定流程；未配置时小程序仍可用手机号密码登录查看数据。
- [Risk] `teacher.openid` 新增列需要改表结构 → Mitigation：新系统无独立 DDL 迁移，直接修改建表语句新增该列与可空唯一索引即可，不影响既有教师数据。
- [Risk] 后端列表接口分页上限 100，整月课次可能超限 → Mitigation：按 `size≤100` 分页拉取并在客户端合并到月份视图，禁止一次请求 `size=500`。
- [Risk] 请假接口必填 `reasonType` + `reasonDetail`，与口语化「一键请假」有落差 → Mitigation：按原型做半屏表单，文案统一为「请假」，不引入「一键请假」承诺。
- [Risk] 透明加密环境下部分 `.java` 源码落盘为密文，直接编辑会失败 → Mitigation：实施前按明文通道读取并复验 `tr -dc '\0'`，写入后再次复验，不凭工具成功返回判断落盘正确。

## Migration Plan

1. 直接在建表语句新增 `teacher.openid` 列与唯一索引（无独立 DDL 迁移），同步 `docs/design/schema.sql` 与 `docs/design/api-contract.md` 的绑定接口说明。
2. 后端实现 `WechatAuthService`、`POST /api/auth/wechat/bind`、`POST /api/auth/wechat/unbind` 与对应单测。
3. 新建 `course-scheduling-miniapp/`，实现请求封装、授权绑定、今日点课、月度双视图、收费只读页与「我的」。
4. 与现有后端联调，核对今日点课后月度汇总一致、跨月折价扣减链路与操作记录来源端 `miniapp`。
5. 在微信公众平台配置 HTTPS 请求合法域名，教师自用灰度启用；如需回滚，停用小程序入口即可，Web 端不受影响。

## Open Questions

- 微信小程序 AppID / AppSecret 与网关 HTTPS 域名由教师在配置阶段提供，不阻塞规格与任务拆分。
