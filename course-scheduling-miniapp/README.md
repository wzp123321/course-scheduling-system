# course-scheduling-miniapp — 小程序技术架构

教师自用的微信原生小程序（WXML / WXSS + TypeScript），复用同一套后端 REST API。手机号为主账号，登录后可再绑定微信授权（`openid` 作为 `css_teacher` 的附属标识）。

## 技术栈与工程配置

| 关注点 | 说明 |
| --- | --- |
| 语法 | 微信原生小程序页面结构，TS 由开发者工具编译（`project.config.json` 的 `useCompilerPlugins: ["typescript"]`） |
| 基础库 | `libVersion: 3.0.0`，样式 `style: v2` |
| 测试 | Jest 29 + ts-jest，测试在 `tests/*.test.ts`，`npm test` 执行 |
| 类型 | `miniprogram-api-typings` |
| 打包忽略 | `node_modules/`、`tests/`、`jest.config.js` 不上传 |

## 目录结构

```text
course-scheduling-miniapp/
├─ app.ts / app.json / app.wxss   应用入口、页面与 tabBar 配置、全局样式
├─ pages/
│  ├─ auth/      登录与注册（手机号 + 密码），未登录统一落到此页
│  ├─ today/     今日课程：今日课次列表 + 完成 / 部分上课 / 请假操作（helpers.ts 纯函数）
│  ├─ month/     月度视图：本月课次与月度概况（helpers.ts 纯函数）
│  ├─ bills/     收费：按月账单列表与收款状态
│  └─ mine/      我的：教师信息、微信绑定、改密 / 退出等
├─ components/
│  └─ guide-overlay/   新手上手指引浮层（与 Web 共用后端 guide-ack 已读状态）
├─ api/        auth、bills、lessons、meta、teachers、workbench 的接口封装
├─ utils/      request.ts 统一请求层、auth.ts 令牌存取、list-query.ts 列表查询、month-view.ts 月度换算
├─ tests/      bind-form、guide-ack、lesson-detail、list-query、month-view、today-helpers
└─ project.config.json
```

## 架构约定

- **入口与登录**：`app.ts` 只保留教师信息缓存，不在 `onLaunch` 做全局跳转；tabBar 页面各自在 `onShow` 校验登录态，未登录由请求层 401 分支或页面守卫带去 `pages/auth/index`。
- **请求层**（`utils/request.ts`）：`BASE_URL` 是网关地址常量，`SOURCE_CLIENT = 'miniapp'`，全部请求（含 GET）都带 `X-Source-Client` 与 `Authorization: Bearer <token>`；统一响应体 `{code, message, data}`（字段是 `code`，不是 `errcode`）；`401` 清本地会话并回授权页，`40003`（来源端缺失 / 非法）单独提示；并发失败只弹一次 toast（`showErrorOnce`），轮询 / 刷新类请求可声明静默。
- **接口对应**：`api/` 下文件与后端模块一一对应，日历 / 课次 / 收费的字段口径与 Web 端一致（见 [docs/design/api-contract.md](../docs/design/api-contract.md)），不在小程序侧另造枚举或映射表。
- **纯函数拆分**：`pages/today/helpers.ts`、`pages/month/helpers.ts`、`utils/month-view.ts`、`utils/list-query.ts` 把状态文案、日期与列表查询逻辑从页面里抽出，供 Jest 直接覆盖。

## 运行与测试

- 打开方式：微信开发者工具导入 `course-scheduling-miniapp/` 目录（`project.config.json` 已含 `appid` 与 TS 编译插件）；真机调试需在开发工具中勾选不校验合法域名，或先把 `utils/request.ts` 的 `BASE_URL` 改为已备案的 HTTPS 域名并在微信公众平台配置为合法域名。
- 微信登录：后端 `app.wechat.appid` / `secret` 由环境变量注入，任一为空时绑定接口返回 `40105`，小程序退化为手机号密码登录，不影响已有功能。
- 单元测试：在本目录执行 `npm install && npm test`（Jest，不依赖后端与开发者工具）。

## 相关文档

- 小程序变更提案与设计：[openspec/changes/miniapp-teacher-mobile](../openspec/changes/miniapp-teacher-mobile)
- 页面原型：[docs/design/explorations/miniapp-prototype/index.html](../docs/design/explorations/miniapp-prototype/index.html)
- 微信绑定后端实现：`course-scheduling-server` 的 `auth` 模块（见 [后端 README](../course-scheduling-server/README.md)）
