# Waves — course-core-design（接力模式波次排程）

> 只引用 `tasks.md` 编号标波次与依赖，不改任务正文；完成度以 `openspec status --change course-core-design --json` 为准（任务复选框由编排者在验证通过后统一回写）。
> 派活输入锚点：`docs/design/backend-design.md`（§6 tasks→文件/方法对照）、`docs/design/api-contract.md`（47 端点 + 枚举字典）、`docs/design/frontend-design.md`（§6 任务对照）、`docs/design/schema.sql`（16 表 DDL）。
> 约定：前后端目录 `course-scheduling-server/`、`course-scheduling-web/`；后端根包 `com.css`；每个子智能体只写自己负责的文件，不跨模块改动；实体与 Mapper 基座在 W0 一次性生成，后续波次只写各自 service/controller/dto/vo（或前端页面/组件），不重复建。

## 波次总览

| 波次 | 并行路数 | 泳道与 tasks 编号 | 依赖 | 放行门 |
|---|---|---|---|---|
| W0 骨架 | 2 路并行 | **BE-0**：1.1 + 1.2 + 1.3 + 2.3 + 16 表实体/Mapper 基座；**FE-0**：1.4 + 2.4 | 无 | BE `mvn test` 通过且可启动；FE `pnpm build` 通过；卡点③ 交叉评审 |
| W1 基础模块 | 4 路并行 | **BE-1a**：2.1 + 2.2；**BE-1b**：4.1 + 4.2；**BE-1c**：3.1 + 3.4；**FE-1**：3.5（学科管理页部分）+ 3.6 时段模板页（待 Q16 确认）+ 公共组件 | W0 | 各泳道自测通过 + 卡点③ |
| W2 学生与课次 | 3 路并行 | **BE-2a**：3.2；**BE-2b**：5.1 + 5.2 + 5.3 + 5.4；**FE-2**：3.5（学生管理页部分） | W0 / W1 | 同上 |
| W3 账务核心 | 3 路并行 | **BE-3a**：6.4 + 6.5 + 6.6 + 6.7 + 6.9；**FE-3a**：5.5；**FE-3b**：7.1 | W1 / W2 | 同上 |
| W4 排课与外围 | 5 路并行 | **BE-4a**：6.1 + 6.2 + 6.3；**BE-4b**：6.8 + 3.3；**BE-4c**：7.2 + 7.3；**FE-4a**：7.2（看板页）+ 7.4；**FE-4b**：6.10 | W1–W3 | 同上 |
| W5 集成交付 | 多路并行 | 8.1 完整闭环集成测试；8.2 隔离与边界回归；8.3 部署验证；8.4 README；集成审计（只读三方比对）；浏览器实测（6.10 / 7.1 / 7.4 / 8.3） | W0–W4 全绿 | 0 阻断 + 真实构建门（退出码）+ 卡点④ |

## 依赖与边界说明

- **W0 BE-0** 额外交付「16 张表 entity + BaseMapper」基座（按 backend-design §1.2 包归属：teacher→auth，subject→subject，student/student_price/course→student，slot→slot，lesson/lesson_note→lesson，bill/bill_item/bill_deduction/refund/refund_item/refund_pending→billing，operation_log/attachment→common），避免后续泳道各自建同名类冲突。2.3 的「跨教师访问返回不存在」集成测试依赖业务模块，落 W5 8.2 统一覆盖，W0 只交付安全基础设施与单测。
- **W1 三条后端泳道互不依赖**：BE-1a 只碰 `auth` 包（register/login/me/profile）；BE-1b 只碰 `common/log`、`common/file`、`OperationLogService`；BE-1c 只碰 `subject`、`slot` 包。都依赖 W0 的 CurrentTeacher / SourceClient / 实体 Mapper。
- **W2 BE-2b（lesson）不依赖 billing**：折价单价解析 `resolveDeductionUnitPrice` 唯一实现在 `LessonStateService`（直接读 bill_item / student_price），已从 BillingService 移除重复声明。
- **W3 BE-3a（billing）依赖 W2 lesson 的 `LessonQuery` 与课次状态口径**；`generateForMonth` 直接读课次表，不调用 lesson 服务写方法。
- **W4**：BE-4a（schedule）依赖 W3 `generateForMonth`、W2 lesson、W1 slot、W2 student；BE-4b（withdraw + 学生状态机）依赖 W3 `RefundService/RefundPendingService` 与 W2 `LessonStateService`；BE-4c（dashboard/workbench）只读聚合，依赖 W2/W3 表数据。
- **前端泳道**按契约开发，不等待后端同波完成即可 `pnpm build`；运行时联调在 W5 浏览器实测统一验收。前端公共组件（`OpConfirmDialog`、`ImageUpload`、`StatusTag`、`OperationTimeline`、`MonthSwitcher`、`StatCard`、`StudentSelect`、`usePagination`）在 W1 FE-1 一次落地，后续页面直接引用。
- **文件写回与编译**：后端 `.java` 用 Write 工具写入（明文），不要用 `sed -i`；每个后端泳道完成后自跑 `mvn -q compile`（或 `mvn test`）确认退出码 0；前端泳道完成后自跑 `pnpm build` 确认退出码 0。
- **卡点③ 交叉评审**：每波完成后派 1 名只读评审子智能体（非本波实现者），按「存在性 / 非占位 / 契约吻合 / 运行时事实可证」四项逐任务核查；不通过返工 ≤2 轮，第 3 轮上报人工。
- **W5 硬门**：集成审计三方静态比对（后端路由 × 前端 api 调用 × api-contract，含字段标量类型逐项核对）0 阻断；`mvn test`、`mvn package`、`pnpm build`、`pnpm test` 真实退出码 0；浏览器实测（排课拖拽/保存冲突、工作台三操作、账务标记已收/撤销/已退）取证截图；之后才进卡点④提交门。
