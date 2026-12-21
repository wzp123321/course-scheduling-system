# 自测报告（2026-12-21）

## 一、范围

- OpenSpec change `course-core-design`（W0–W5 全量任务 39/39）
- 目录/工程重命名：`backend/` → `course-scheduling-server/`，`frontend/` → `course-scheduling-web/`
- 后端：学生状态机与退课结算、排课保存与冲突、账务/退费、工作台、看板、操作日志、文件上传、数据隔离
- 前端：API 请求层、stores、路由守卫、排课棋盘/草稿、工作台、账务页、学生页、公共组件、工具函数
- 真实浏览器：Nginx 静态托管 + `/api` 反代 + Edge（Playwright headless）

## 二、自动化测试结果

| 层 | 命令 | 结果 |
|---|---|---|
| 后端 | `mvn -B test`（`course-scheduling-server/`） | **263 tests / 0 failures / 0 errors / 0 skipped**，退出码 0 |
| 后端打包 | `mvn -B -DskipTests package` | 退出码 0；产物 `course-scheduling-server-1.0.0.jar` |
| 前端单测 | `pnpm test`（`course-scheduling-web/`） | **38 files / 326 tests 全部通过**，退出码 0 |
| 前端构建 | `pnpm build` | 退出码 0（仅既有 chunk 体积提示） |

前期在原有 234 个后端用例、90 个前端用例基础上：

- 后端新增 **9 个测试类、29 个用例**：排课剩余冲突原因与回滚、跨月多账单退课结算、账务边界与幂等、课次范围/折价舍入、看板实收边界、工作台边界、认证参数边界、文件上传边界、Flyway 重跑。
- 前端前期新增 **21 个测试文件、219 个用例**：request/401/解包、全部资源 API 契约、auth/enums/subjects store、路由守卫边界、排课棋盘与拖拽/草稿、7 个公共组件、布局、金额/时长/日期/表单/token/billing 文案边界。
- 8.1/8.2 集成闭环与隔离边界用例、3.3/6.8 学生状态与退课、6.1–6.3 排课用例、W1–W3 遗留修复用例均保持通过。
- 本轮追加修复：前端新增 **3 个测试文件 / 17 个用例**（累计 38 文件 / 326 用例），覆盖 `StudentSelect` 首次列表命中不请求详情、排课页刷新恢复上次月份 / 学科与草稿提示、部分上课预览去除重复单位。

## 三、浏览器运行时验证

- 首轮（W4/W5 交付）：6.10 排课拖拽/草稿/冲突/顺延、7.1 账务标记已收与撤销、7.4 工作台完成/部分上课/请假、8.3 Nginx 部署与 API 代理均通过。报告：`runtime-verification.md`，证据：`e2e/`（本地，忽略提交）。
- 目录重命名后聚焦回归：正常 UI 拖拽课次 MOVE 的 `drop=1`、目标格出现 moved chip、原格隐藏、保存及刷新后仍可见、API 原课次 `RESCHEDULED` / 新课次 `PENDING` / `bill_id` 继承、账单金额不变；学生池与顺延拖入未受影响。报告：`runtime-verification-after-rename.md`，证据：`e2e-after-rename/`（本地，忽略提交）。
- 本轮 3 项修复后聚焦回归：排课页刷新直接恢复上次月份 / 学科并提示恢复草稿（二次刷新一致）、工作台部分上课预览「少上 0.5 小时 · 折价 ≈ ¥66.67（30 ÷ 90 × ¥200）」无重复单位、StudentSelect 首次列表命中已有学生时不发 `GET /api/students/{id}`。报告：`runtime-verification-fixes.md`，证据：`e2e-fixes/`（本地）。

## 四、自测发现并已修复的问题（含本轮 3 项）

1. 排课 MOVE 变更未进入棋盘 `changesByCell`，调课后目标格不渲染、课次“消失” —— 已修，单测从 `it.fails` 改为正常断言。
2. 课次拖拽 `effectAllowed=move` 与目标格硬编码 `dropEffect=copy` 不协商，真实浏览器 `drop=0` —— 已按来源修正 dropEffect，真实浏览器复测通过。
3. 调课成功提示取不到学生姓名 —— 已改用基线课次学生名。
4. 已移动课次拖回原位无法抵消 MOVE —— 已改用基线位置计算，新增用例通过。
5. `StudentSelect` 初始 `modelValue` 在首次列表已命中该学生时仍多发一次 `getStudent` 请求 —— 已改为等待首次列表完成、列表命中优先，命中即不请求详情；新增用例通过。
6. 排课页刷新后默认回到下月，需切回月份才提示恢复草稿 —— 已按教师维度持久化上次月份 / 学科（`schedule.selection:{teacherId}`），无记录才回退「下月 + 首个启用学科」；刷新后按恢复的月份 / 学科加载并恢复对应草稿提示；新增用例通过。
7. 工作台部分上课预览「少上 0.5 小时（0.5 小时）」单位重复 —— 已改为「少上 x 小时 · 折价 ≈ …」，计算口径不变；新增用例通过。

## 五、已知非阻断问题

- 第一版仅「语文」一个启用学科，真实 UI 无法构造跨学科占用；服务端 `TIME_OVERLAP` 已由集成/单测覆盖。

## 六、结论

自动化测试（后端 263 tests / 前端 38 files / 326 tests）与构建通过；Nginx 部署与三轮真实浏览器回归均通过。本轮 3 项修复已由新增用例与浏览器复测覆盖，无阻断项，可进入提交。
