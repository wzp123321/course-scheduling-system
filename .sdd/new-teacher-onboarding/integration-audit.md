# new-teacher-onboarding 集成审计报告（Wave 2 / 只读静态比对）

- 审计范围：`new-teacher-onboarding` Wave 1 三路产出（后端 / Web / 小程序）与 `docs/design/api-contract.md`、`openspec/changes/new-teacher-onboarding/specs/onboarding-guide/spec.md` 的四方静态比对。
- 审计方式：静态读码与测试文件核对；未运行测试、未运行构建、未修改任何源码/测试/OpenSpec 产物。
- 审计日期：2026-12-31

---

## 1. 对齐矩阵

### 1.1 端点（路径 / method / 请求形态）

| 端点 | 后端实现 | 契约 | Web 调用 | 小程序调用 | 结论 |
|---|---|---|---|---|---|
| `GET /api/teachers/me/onboarding` | `OnboardingController` 类级 `/api/teachers/me` + `@GetMapping("/onboarding")`（`course-scheduling-server/src/main/java/com/css/onboarding/controller/OnboardingController.java:17,27-30`），只读，身份取 `@CurrentTeacher` | §2.7（`docs/design/api-contract.md:473-483`）、§1.8 #57（`:377`）：GET，无请求体/查询参数，不需 `X-Source-Client` | `request.get('/teachers/me/onboarding', { meta: { silentError: true } })`（`course-scheduling-web/src/api/auth.ts:40-45`）；`request.get` 为本轮新增（`src/api/request.ts:225-228`），`baseURL=/api`，GET 无 body/params | 无调用（小程序无此需求，不构成缺口） | ✅ 一致 |
| `POST /api/teachers/me/guide-ack` | `TeacherController` 类级 `/api/teachers` + `@PostMapping("/me/guide-ack")`（`com/css/auth/controller/TeacherController.java:28,58-62`），`@Valid @RequestBody GuideAckRequest` | §2.8（`docs/design/api-contract.md:485-491`）、§1.8 #58（`:378`）：POST，`X-Source-Client` 必填，body `{scene}`，响应 `TeacherVO` | `request.post('/teachers/me/guide-ack', { scene })`（`course-scheduling-web/src/api/auth.ts:47-50`）；请求拦截器统一注入 `Authorization` 与 `X-Source-Client`（`src/api/request.ts:135-153`） | `request('/api/teachers/me/guide-ack', 'POST', { scene }, { silent: true })`（`course-scheduling-miniapp/api/auth.ts:44-55`）；`utils/request.ts:85-93` 注入 `X-Source-Client: miniapp` 与 `Authorization`；`BASE_URL` 不含 `/api`，拼接后路径正确 | ✅ 一致 |
| `POST /api/teachers/me`（既有，回归） | `@PostMapping("/me")`（`TeacherController.java:38-41`） | §2.3（`api-contract.md:448-450`）：POST | `request.post('/teachers/me', undefined)`（`web/src/api/auth.ts:31-33`） | 小程序 `api/teachers.ts` 复用（未改动） | ✅ 一致（仅 `TeacherController.java:37` 注释误写 `GET`，见 🟡-6） |
| 错误/校验语义 | `GuideAckRequest` `@NotBlank` + `@Pattern(regexp="ADMIN_CHECKLIST\|WORKBENCH\|MINIAPP")`（`com/css/auth/dto/GuideAckRequest.java:10-16`）；`@Pattern` 为整串匹配，空值由 `@NotBlank` 拦截 | §2.8：非法/缺失 `scene`→`40001`（`fieldErrors.scene`）；缺 `X-Source-Client`→`40003`；未认证→`40101`；教师不存在→`40401` | 非法 scene 由 TypeScript 联合类型在编译期约束；`ackGuide` 失败由调用方 catch | 同上，`GuideScene` 联合类型约束 | ✅ 40001/40003 有后端测试（`GuideAckApiTest.java:133-175`）；`40401` 无测试（🟡-8） |

### 1.2 字段（`TeacherVO` 三端逐字段）

| 字段 | 后端 `TeacherVO` / `Teacher` | 契约 §2.1（`api-contract.md:398`） | Web `src/types/teacher.ts` | 小程序 `types/index.ts` | 结论 |
|---|---|---|---|---|---|
| `id` | `Long`（`TeacherVO.java:14`） | long | `number` | `number` | ✅ |
| `phone` | `String` | string | `string` | `string` | ✅ |
| `name` | `String`（null→`""`，`TeacherVO.java:35`） | string | `string` | `string` | ✅ |
| `city` | `String`（null→`""`，`:36`） | string | `string` | `string` | ✅ |
| `openid` | `String` 可空（`:18,37`） | `string\|null` | **缺失**（`web/src/types/teacher.ts:5-19`） | `string \| null`（`miniapp/types/index.ts:83`） | 🟡 既有遗漏（🟡-11），Web 未消费，不阻断 |
| `profileCompleted` | `Boolean`（`:38`） | boolean | `boolean` | `boolean` | ✅ |
| `lastLoginAt` | `LocalDateTime` 可空 | `datetime\|null` | `string \| null` | `string \| null` | ✅ |
| `createdAt` | `LocalDateTime`（`create_time`） | datetime | `string` | `string` | ✅ |
| `adminChecklistDismissedAt` | 新增 `LocalDateTime` 可空，`TeacherVO.from` 透传（`TeacherVO.java:22,41`；实体 `Teacher.java:42`） | 新增 `datetime\|null`（`:398`） | `adminChecklistDismissedAt?: string \| null`（`teacher.ts:14`） | `string \| null`（`miniapp/types/index.ts:88`） | ✅ 名称/可空一致（Web 用可选属性，语义兼容） |
| `workbenchGuideSeenAt` | 新增 `LocalDateTime` 可空（`TeacherVO.java:23,42`；`Teacher.java:45`） | 新增 `datetime\|null` | `workbenchGuideSeenAt?: string \| null`（`teacher.ts:16`） | `string \| null`（`types/index.ts:90`） | ✅ |
| `miniappGuideSeenAt` | 新增 `LocalDateTime` 可空（`TeacherVO.java:24,43`；`Teacher.java:48`） | 新增 `datetime\|null` | `miniappGuideSeenAt?: string \| null`（`teacher.ts:18`） | `string \| null`（`types/index.ts:92`） | ✅ |
| 枚举 `GuideScene` | 后端用正则校验字符串（`GuideAckRequest.java:13`） | §2.8 `ADMIN_CHECKLIST\|WORKBENCH\|MINIAPP`（`:488`） | `'ADMIN_CHECKLIST' \| 'WORKBENCH' \| 'MINIAPP'`（`teacher.ts:2`） | 同（`miniapp/api/auth.ts:10`） | ✅ |
| guide-ack 调用处 scene 实参 | 三分支写对应列（`TeacherService.java:132-143`） | 同上 | `OnboardingChecklist.vue:28` → `ADMIN_CHECKLIST`；`WorkbenchGuideDialog.vue:22` → `WORKBENCH` | `pages/today/index.ts:165` → `MINIAPP`；`mine` 重看不调用 ack（符合 D6） | ✅ |

### 1.3 onboarding 响应四布尔

| 字段 | 后端 | 契约 | Web 类型与消费 | 小程序 | 结论 |
|---|---|---|---|---|---|
| `hasStudent` / `hasLesson` / `hasCompletedLesson` / `hasPaidBill` | `OnboardingStatusVO` record 四 `boolean`（`com/css/onboarding/vo/OnboardingStatusVO.java:12-17`）；`OnboardingService.status` 真查库（见 §3） | §2.7（`api-contract.md:482`） | `OnboardingStatusVO` 四 `boolean`（`web/src/types/teacher.ts:22-27`）；`OnboardingSteps.vue:17-19` 按 `doneKey` 取布尔；`utils/onboarding.ts:50-52` 四项全完成判定；`OnboardingChecklist.vue`、`OnboardingGuideDialog.vue` 消费 | 无需求 | ✅ 一致 |

### 1.4 数据列与 SQL 一致性

| 项 | `01_auth.sql` | `docs/design/schema.sql` | `Teacher` 实体 | 结论 |
|---|---|---|---|---|
| 三列名/类型/可空 | `admin_checklist_dismissed_at` / `workbench_guide_seen_at` / `miniapp_guide_seen_at` 均 `DATETIME NULL DEFAULT NULL`（`course-scheduling-server/src/main/resources/db/v1.0/01_auth.sql:19-21`） | 同三列（`docs/design/schema.sql:43-45`） | 同名驼峰映射三字段（`Teacher.java:42,45,48`） | ✅ 一致 |

---

## 2. 非占位核查（真实实现确认）

| 位置 | 核查结论 |
|---|---|
| `OnboardingService.java:40-52` | 真实查库：`courseMapper` 按 `teacherId` 计数判 `hasStudent`；`lessonMapper` 计数判 `hasLesson`；`LessonQuery.taught(...)`（`COMPLETED`/`PARTIAL`，`LessonQuery.java:23,53-55`）计数判 `hasCompletedLesson`；`billMapper` 按 `teacherId` + `BillStatus.PAID.getCode()` 计数判 `hasPaidBill`。无 `return false` / 写死常量。 |
| `TeacherService.ackGuide`（`TeacherService.java:126-146`） | 按 `req.scene()` 三值 switch 写对应列；每分支 `.isNull(对应列)` 条件更新实现「仅空时写、已有值不覆盖」；写后重新 `requireTeacher` 返回最新 `TeacherVO`；`@Transactional(rollbackFor = Exception.class)`；无默认占位实现。 |
| Web `OnboardingChecklist.vue` / `OnboardingGuideDialog.vue` / `WorkbenchGuideDialog.vue` / `OnboardingSteps.vue` / `utils/onboarding.ts` / `DashboardView.vue` / `AccountMenu.vue` / `WorkbenchLayout.vue` | 均为真实数据接线：`DashboardView.vue:426-446` 按 `profileCompleted` + `adminChecklistDismissedAt` 门控请求 `getOnboardingStatus`，失败置 null；`OnboardingChecklist` 调 `auth.ackGuide('ADMIN_CHECKLIST')` 并用 store 写回；`OnboardingGuideDialog` 打开时重新拉状态、关闭/导航不写标记；`WorkbenchGuideDialog` 关闭（含右上角）调 `auth.ackGuide('WORKBENCH')`；`AccountMenu` 新增「新手指引」项；`WorkbenchLayout.vue:27-48` 以画像完成 + `workbenchGuideSeenAt` 为空 + `sessionStorage` 会话标记三重门控；`ONBOARDING_STEPS` 4 项标题/说明/直达路由真实定义（`utils/onboarding.ts:14-47`）。无占位/TODO。 |
| 小程序 `components/guide-overlay/*`、`pages/today/index.ts`、`pages/today/helpers.ts`、`pages/mine/index.*`、`pages/auth/index.wxml` | 原生 `view` 4 格遮罩真实实现（`guide-overlay/index.wxml:10-35`），右上 × 与「知道了」都触发 `close`；`today` 页 `shouldShowMiniappGuide(getTeacher())` 驱动首弹（`index.ts:146-153`），关闭调 `ackGuide('MINIAPP')`（`:159-169`）；`mine` 页新增「新手指引」行复用同一组件且关闭不 ack（`mine/index.ts:58-65`、`mine/index.wxml:17-20,37-38`）；两个页面 `index.json` 均正确注册 `guide-overlay`；绑定页提示文案已落位（`pages/auth/index.wxml:22`）。无占位。 |

---

## 3. 前端直达路由目标核对

| 清单项 | `utils/onboarding.ts` 目标 | 路由/视图实际支持 | 结论 |
|---|---|---|---|
| 添加第一个学生 | `/admin/students` | `routes.ts` `admin` 子路由 `students`（`course-scheduling-web/src/router/routes.ts:38-40`）→ `/admin/students` | ✅ |
| 排第一周课 | `/admin/schedule` | 子路由 `schedule`（`routes.ts:57-58`）→ `/admin/schedule` | ✅ |
| 标记一节完成 | `{ path: '/workbench', query: { view: 'today' } }` | `/workbench` 路由存在（`routes.ts:126-135`）；`WorkbenchView.vue:84-92` 对 `view=today` 落 `activeView='today'`；`WorkbenchLayout.vue:61-69` 显式映射 `today→today`，标题「今日课程」 | ✅ |
| 完成一笔收款 | `/admin/bills` | 子路由 `bills`（`routes.ts:84-85`）→ `/admin/bills` | ✅ |

---

## 4. 需求 → 测试覆盖映射（仅静态核对测试文件内容与断言实质，未执行）

| Spec Scenario（`spec.md` 行） | 实现落点 | 对应测试用例 | 覆盖判定 |
|---|---|---|---|
| 管理端：全新教师首次进入首页（`:8-10`） | `DashboardView.vue:426-446`、`OnboardingChecklist.vue:17-22`、`OnboardingSteps.vue` | 后端 `OnboardingApiTest.emptyLibraryReturnsAllFourFalse`（`:58-68`，四布尔空库全 false + 字段存在且为 boolean）；Web `OnboardingChecklist.spec.ts`「四项全未完成：展示 4 项清单、序号与直达按钮」（`:117-130`） | ✅（DashboardView 自身接线无测试，见 🟡-2） |
| 管理端：添加学生后第 ① 项自动完成（`:12-14`） | `OnboardingService.java:42-43` | 后端 `OnboardingApiTest.eachItemTurnsTrueIncrementallyAndDoesNotLeakAcrossTeachers`（`:71-107`，建 course 后仅 `hasStudent=true`）；Web `OnboardingChecklist.spec.ts`「已完成项打勾并弱化，但仍保留直达按钮可点」（`:132-144`） | ✅ |
| 管理端：已排课未完成课次（`:16-18`） | `OnboardingService.java:44-47` | 后端同用例（PENDING 课次 → `hasLesson=true` 且 `hasCompletedLesson=false`，`:85-91`）；`partialLessonCounts...` 中 CANCELLED 不计已完成（`:122-127`） | ✅ |
| 管理端：四项全部完成不再展示（`:20-22`） | `OnboardingChecklist.vue:17-22`、`isOnboardingAllDone`（`onboarding.ts:50-52`） | 后端 `eachItem...` 期末四 true（`:101-103`）；Web `OnboardingChecklist.spec.ts`「四项全部完成（且未关闭标记）时不渲染清单」（`:146-149`） | ✅ |
| 可关闭：手动关闭清单（`:27-29`） | `OnboardingChecklist.vue:24-35`、`auth.ts:91-95`、`TeacherService.ackGuide` | Web `OnboardingChecklist.spec.ts`「不再显示」成功隐藏+提示与失败保留（`:165-190`）；`auth.spec.ts` ackGuide 写回+持久化与失败不改本地（`:168-195`）；后端 `GuideAckApiTest.ackThreeScenes...`（`:59-99`）ADMIN 列落库 | ✅ |
| 可关闭：重看清单（`:31-33`） | `AccountMenu.vue:58`、`OnboardingGuideDialog.vue:16-35,46` | Web `AccountMenu.spec.ts` 菜单顺序+「点击新手指引打开弹窗」（`:99-131`）；`OnboardingGuideDialog.spec.ts` 打开拉取状态/4 项完成态/直达/关闭不改标记/失败降级/重新打开刷新（`:137-212`） | ✅ |
| 可关闭：新设备不重复弹出已读内容（`:35-37`） | `DashboardView` 门控 `adminChecklistDismissedAt` + 服务端持久化 | Web `OnboardingChecklist.spec.ts`「清单已关闭（adminChecklistDismissedAt 非空）时不渲染」（`:156-163`）；后端 `GuideAckApiTest.repeatedAckIsIdempotent...`（`:102-130`）持久化 + `ackOnlyWritesCurrentTeacher...`（`:178-197`） | ✅ |
| 工作台：首次进入弹出三条说明（`:42-44`） | `WorkbenchLayout.vue:27-48`、`WorkbenchGuideDialog.vue:29-46` | `layouts.spec.ts`「首次指引：画像已完善且 workbenchGuideSeenAt 为空时弹出，同一会话再次进入不再弹」（`:384-393`）；`WorkbenchGuideDialog.spec.ts`「展示三条说明与知道了按钮」（`:85-94`） | ✅（文案细节见 🟡-5） |
| 工作台：关闭后不再弹出（`:46-48`） | `WorkbenchGuideDialog.vue:15-25`、`TeacherService.ackGuide` WORKBENCH | `WorkbenchGuideDialog.spec.ts`「知道了」调 ack 写回 /「右上角关闭同样调 ack 且只调一次」/「失败静默关闭」（`:96-132`）；`layouts.spec.ts`「已读不弹」「画像未完成不弹」（`:395-407`）；后端 `GuideAckApiTest` WORKBENCH 列与幂等历史值回拨验证（`:77-86,117-129`） | ✅ |
| 小程序：首次绑定成功展示 4 格导览（`:53-55`） | `today/index.ts:146-169`、`guide-overlay/index.wxml` | 小程序 `today-helpers.test.ts`「首次 4 格导览展示判断」三条（`:253-266`）；`guide-ack.test.ts` scene=MINIAPP 请求契约+写回缓存（`:93-113`） | 🟡 部分：页面接线 `onGuideClose → ackGuide` 与遮罩 4 格内容/close 事件无自动化用例（🟡-3）；场景「我的」字面见 🟡-5 |
| 小程序：未注册手机号访客提示（`:57-59`） | `pages/auth/index.wxml:22` | `bind-form.test.ts`「40106 手机号未注册 → 引导先在电脑端注册」（`:44-48`）；wxml 静态文案已存在但无自动化断言 | 🟡 部分（静态落位正确，缺文案回归断言） |
| 小程序：重看小程序导览（`:61-63`） | `mine/index.ts:58-65`、`mine/index.wxml:17-20,37-38` | 无页面级用例（静态实现核对通过，关闭不写标记符合 D6） | 🟡 缺覆盖（🟡-3） |
| 已读标记：标记按教师隔离（`:68-70`） | `@CurrentTeacher` + `TeacherService.ackGuide` 条件更新按 id | 后端 `GuideAckApiTest.ackOnlyWritesCurrentTeacherAndIgnoresBodyTeacherId`（`:178-197`）；`OnboardingApiTest` 教师 A/B/C/D 数据不串（`:71-131`） | ✅ |
| 已读标记：既有接口兼容（`:72-74`） | `TeacherVO.from` 透传三字段、`AuthService` 复用 | 后端 `GuideAckApiTest.registerResponseCarriesThreeGuideFieldsAsNull`（`:45-56`，注册响应含三字段为 null、既有字段不变）；`AuthApiTest` 既有用例未改动（静态确认仍存在） | ✅ |
| 契约 API 层（路径/method/请求体） | `web/src/api/auth.ts:40-50`、`miniapp/api/auth.ts:44-55`、`request.ts:225-228` | 后端 API 测试已覆盖真实路由；小程序 `guide-ack.test.ts` 断言 URL/method/body/header（`:106-111`）；Web 仅在各 spec 中 mock `@/api/auth` 调用，`endpoints.spec.ts` 未断言新端点、`request.spec.ts` 未覆盖 `request.get` | 🟡 缺覆盖（🟡-1） |

---

## 5. 阻断清单

### 🔴 阻断（0 条）

无。端点路径与 method、请求体、响应字段名/类型/可空性、三端 scene 取值、直达路由目标均一致；实现均为真实查库/真实写入，无占位；后端 40001/40003 语义与幂等有实质测试覆盖。

### 🟡 建议（11 条）

1. **🟡-1 Web API 层契约单测缺口**：`course-scheduling-web/src/api/__tests__/endpoints.spec.ts:9-17` 未导入/断言 `getOnboardingStatus`（GET `/teachers/me/onboarding`）与 `ackGuide`（POST `/teachers/me/guide-ack`，body `{scene}`）；`course-scheduling-web/src/api/__tests__/request.spec.ts` 未覆盖新增的 `request.get`（`course-scheduling-web/src/api/request.ts:225-228`）。当前 Web 侧路径与请求体仅由代码审阅确认，缺直接回归断言。
2. **🟡-2 DashboardView 集成无测试**：`course-scheduling-web/src/views/admin/__tests__/DashboardView.spec.ts` 未随接入更新，未 mock `@/api/auth`，未断言 `DashboardView.vue:426-446` 的「拉取清单 / 失败不渲染 / 已关闭不请求 / 全完成隐藏」；现有用例因默认 teacher 为空在 `fetchOnboarding` 首行早退，新逻辑实际未被触达。
3. **🟡-3 小程序页面级无测试**：`course-scheduling-miniapp/pages/today/index.ts:155-169`（`onGuideClose` → 隐藏 + `ackGuide('MINIAPP')`）、`pages/mine/index.ts:58-65`（重看打开/关闭不写标记）、`components/guide-overlay/index.wxml:10-35`（4 格文案、× 与「知道了」触发 `close`）均无自动化用例；仅 `pages/today/helpers.ts:232-237` 与 `api/auth.ts:44-55` 有单测。
4. **🟡-4 小程序今日页导览判定只读本地缓存**：`course-scheduling-miniapp/pages/today/index.ts:146-153` 用 `getTeacher()` 判断 `miniappGuideSeenAt`，未先拉取 `/teachers/me` 刷新；若同一账号在他端已关闭导览而本端缓存陈旧，可能再弹一次（`mine` 页 `onShow` 会 `fetchMe` 刷新，`today` 不会）。与工作台「任意设备不再自动弹出」相比略弱。
5. **🟡-5 文案与 spec 字面差异**：
   - `course-scheduling-web/src/components/WorkbenchGuideDialog.vue:31-42` 与 `OnboardingGuideDialog.vue:52-54` 驾驶舱仅写「驾驶舱看整体…」，未点明 `spec.md:40` 要求的「今日课表时间轴、待办分组、统计图」三区块含义（与 design D5 表述一致）。
   - `course-scheduling-miniapp/components/guide-overlay/index.wxml:26-29` 第 4 格为「重操作回电脑端」，与 `spec.md:55` 场景「覆盖今日、月度、收费、我的四个定位」字面不一致（与 `spec.md:51` 需求正文及 design D6 一致）。
   - `course-scheduling-miniapp/pages/auth/index.wxml:22` 提示为「还没有账号？请先在电脑端完成注册，再回来绑定」，与 `spec.md:59` 引号内「还没有账号？先在电脑端注册」字面略有出入（与 design D6 一致，语义等价）。
6. **🟡-6 文档/注释漂移**：`course-scheduling-server/src/main/java/com/css/auth/controller/TeacherController.java:37` 注释仍写 `GET /api/teachers/me`，实际 `@PostMapping("/me")`（与契约 §2.3 的 POST 一致，仅注释错）；`openspec/changes/new-teacher-onboarding/design.md:34` D1 表 `hasStudent` 写「存在未删除学生记录」、`tasks.md` 1.3 写「只读调用 student / lesson / bill Mapper」，与契约 §2.7 及实现 `OnboardingService.java:42-43`（查 `css_course`，学生经 `course.teacher_id` 归属）不一致。
7. **🟡-7 Web `ackGuide` 失败非静默**：`course-scheduling-web/src/api/auth.ts:48-50` 未传 `meta: { silentError: true }`，`WorkbenchGuideDialog.vue:22-24` 注释称「失败静默」，实际失败会由请求层弹 `ElMessage.error`（不阻塞关闭，但会打扰用户；D5 未强制要求无提示，建议明确口径或改静默）。
8. **🟡-8 `40401` 分支未测**：契约 §2.8 列明「教师不存在 → 40401」，`GuideAckApiTest.java` 无对应用例（`TeacherService.java:144-145` 通过 `requireTeacher` 抛出，实现存在；spec 无强制 Scenario）。
9. **🟡-9 存量库 `ALTER TABLE` 语句未落交付文档**：仅 `design.md:79` 提及「随 tasks 给出」，当前仓内未找到具体 `ALTER TABLE css_teacher ADD COLUMN ...` 文案；属未勾选 4.1 的收尾职责。
10. **🟡-10 工作区环境改动需确认不随本轮交付**：`course-scheduling-miniapp/utils/request.ts:10` 将 `BASE_URL` 从占位域名改为 `http://192.168.41.238:8080`；`project.config.json` 将 `appid` 改为实值 `wx4453cb21d5f72c89`、`urlCheck` 改为 `false`。均非 `new-teacher-onboarding` 任务范围，且小程序正式环境要求 HTTPS 合法域名，提交/合并前应确认剔除或分拆。
11. **🟡-11 Web `TeacherVO` 缺 `openid`（既有）**：`course-scheduling-web/src/types/teacher.ts:5-19` 未声明契约 §2.1 的 `openid: string|null`，小程序与后端均有；Web 当前无消费点，不影响本功能，可在后续对齐。

---

## 6. 数据与文档一致性

- `01_auth.sql:19-21` 与 `docs/design/schema.sql:43-45` 三列定义与 `Teacher.java:42,45,48` 一致（均 `DATETIME NULL DEFAULT NULL`，Auth 表名为 `css_teacher`、schema 文档为 `teacher`，既有命名差异非本轮引入）。
- `openspec/changes/new-teacher-onboarding/tasks.md`：1.1–1.5、2.1–2.5、3.1–3.3 共 13 项已勾选 `[x]`；仅 4.1（`openspec validate --strict`、测试证据与交付说明回写）未勾选 `[ ]`，与「13/14，未勾的 4.1 属收尾」一致。

---

## 7. 结论

**0 阻断（🔴 0 条）/ 建议 11 条（🟡 11 条）。**

四方契约与实现（后端路由、契约文档、Web API、小程序 API、类型字段、直达路由）静态比对一致，非占位核查通过；建议在收尾（4.1）前处理 🟡-1/🟡-2/🟡-3 的测试缺口与 🟡-6/🟡-9 的文档回写，并确认 🟡-10 环境改动不随交付提交。**可以放行**。
