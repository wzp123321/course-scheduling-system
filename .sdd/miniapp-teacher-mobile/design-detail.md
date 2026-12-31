# 详设 · miniapp-teacher-mobile

决策与边界见 `openspec/changes/miniapp-teacher-mobile/design.md`（本文只列文件、方法、字段类型，引用其章节号）。

## 1. 后端改动锚点（对应 tasks 1.1–1.4）

| 文件 | 改动 | 类型 / 签名 |
|---|---|---|
| `course-scheduling-server/src/main/resources/db/v1.0/01_auth.sql` | `teacher` 建表语句加列与唯一索引 | `openid VARCHAR(64) NULL COMMENT '微信 openid（附属标识，唯一）'`、`UNIQUE KEY uk_teacher_openid (openid)` |
| `docs/design/schema.sql` | 同上，保持与迁移脚本一致 | 同上 |
| `course-scheduling-server/src/main/java/com/css/auth/entity/Teacher.java` | 增字段 | `private String openid;` |
| `course-scheduling-server/src/main/java/com/css/auth/vo/TeacherVO.java` | record 增分量 | `String openid`；`from(Teacher)` 透传 |
| `course-scheduling-server/src/main/java/com/css/auth/mapper/TeacherMapper.java` | 保持 `extends BaseMapper<Teacher>`，查询走 `LambdaQueryWrapper` | 无新增 XML |
| `course-scheduling-server/src/main/java/com/css/auth/dto/WechatBindRequest.java` | 新增 record | `WechatBindRequest(@NotBlank String code, @NotBlank String phone, @NotBlank String password)` |
| `course-scheduling-server/src/main/java/com/css/auth/service/WechatAuthService.java` | 新增服务 | `resolveOpenid(String code): String`、`bind(WechatBindRequest req, SourceClient source): LoginResultVO`、`unbind(Long teacherId): void` |
| `course-scheduling-server/src/main/java/com/css/auth/service/AuthService.java` | 复用 JWT 签发 | `login(LoginRequest, SourceClient, String)` 现有签发逻辑抽为可复用方法供 `WechatAuthService.bind` 调用，不改 `register` / `login` / `refresh` 对外签名 |
| `course-scheduling-server/src/main/java/com/css/auth/controller/AuthController.java` | 新增两个端点 | `@PostMapping("/wechat/bind")` `bind(@Valid @RequestBody WechatBindRequest, @RequestHeader SourceClient)` → `ApiResponse<LoginResultVO>`；`@PostMapping("/wechat/unbind")` `unbind(@CurrentTeacher LoginTeacher, @RequestHeader SourceClient)` → `ApiResponse<Void>` |
| `course-scheduling-server/src/main/java/com/css/common/config/SecurityConfig.java` | 放行绑定端点 | 公开 `/api/auth/wechat/bind`；`/api/auth/wechat/unbind` 保持鉴权；`SourceClientFilter` 不变 |
| `docs/design/api-contract.md` | 补 §2.2b / §2.2c 与 `teacher.openid` 字段 | 入参 `code/phone/password`、出参 `LoginResultVO`、错误码沿用现有账号与来源端错误码 |
| `course-scheduling-server/src/test/java/com/css/auth/...` | 新增 `WechatAuthServiceTest` | 覆盖绑定成功、密码错误、`openid` 已占用、解绑后重绑 |

DDL 见同目录 `ddl.sql`，单独确认后执行。

## 2. 小程序工程（对应 tasks 2.1–6.1）

新建 `course-scheduling-miniapp/`（微信原生 WXML / WXSS + TypeScript），接口映射见 `design.md` §3，页面结构见 `docs/design/explorations/miniapp-prototype/index.html`。

| 路径 | 职责 / 关键符号 |
|---|---|
| `app.json` | 4 Tab：今日 / 月度 / 收费 / 我的 |
| `utils/request.ts` | `request<T>(path, method, data)`：注入 `Authorization`、写请求注入 `X-Source-Client: miniapp`；`40003` 提示客户端缺陷，401 清令牌跳授权页；列表请求序号防竞态 |
| `api/auth.ts` | `wechatBind(code, phone, password)`、`wechatUnbind()`、`refreshToken()` |
| `api/workbench.ts` | `fetchOverview()`、`fetchMonthLessons(month, subjectId?, page)`、`fetchAttendance(month)` |
| `api/bills.ts` | `fetchBills(month, status?, page)`、`fetchBillDetail(id)` |
| `api/lessons.ts` | `completeLesson(id, payload)`、`partialLesson(id, payload)`、`leaveLesson(id, payload)`、`saveLessonNote(id, payload)`、`uploadImage(filePath)` |
| `types/index.ts` | `Lesson`、`LessonStatus`、`AttendanceSummary`、`StudentAttendance`、`Bill`、`BillItem`、`LoginResult` |
| `pages/auth/index.*` | 微信授权 `code` → 手机号密码绑定表单 |
| `pages/today/index.*` | 今日课表与统计；一键完成 / 部分上课 / 请假 / 课后记录半屏面板 |
| `pages/month/index.*` | 单一 `month` 状态驱动「排课」「实际上课」双视图；分页 size≤100 |
| `pages/bills/index.*` | 独立 `month` 状态、实际收费汇总、已收 / 未收筛选、收费单详情抽屉 |
| `pages/mine/index.*` | 教师信息、绑定状态、解绑、Web 后台引导、退出登录 |
| `tests/*.test.ts` | 纯函数单测：折价计算、状态文案、月份切换、请求序号防竞态 |

## 3. 不改动范围

Web 工程 `course-scheduling-web/` 不改；后端除第 1 节锚点外不改；`SourceClient` / `SourceClientFilter` 已支持 `miniapp`，不改。
