# Waves · miniapp-teacher-mobile（轻量接力）

进度真源：`openspec status --change miniapp-teacher-mobile` + `tasks.md` 勾选；本文件只做波次引用，不改任务正文。

## 现状核对（2026-12-31 接力续跑）

- 后端 tasks 1.1–1.4：**代码已在盘上**（AuthController bind/unbind、WechatAuthService、WechatOpenidResolver/HttpWechatOpenidResolver、WechatBindRequest、WechatProperties、Teacher.openid、schema.sql/01_auth.sql/api-contract.md 已同步），DDL 已在 dev 库 `course_scheduling.css_teacher` 执行（已验证 UNI 列存在）。**缺口：无 WechatAuthServiceTest 单测，tasks 未勾。**
- 小程序工程：`course-scheduling-miniapp/` 不存在，tasks 2.x–6.x 全部未开始。
- 工作区有本 change 之外的未提交改动（layouts、ScheduleView、styles 等），任何一路不得触碰。

| 波次 | 路数 | 内容（引用 OpenSpec tasks） | 依赖 |
|---|---|---|---|
| Wave 1 | 2（并行） | A：后端收尾——补 WechatAuthServiceTest 并跑通过，勾 1.1–1.4；B：小程序骨架——工程、请求层、api 层、types、页面桩，勾 2.1–2.2 | 无 |
| Wave 2 | 3（并行） | 路 1：授权绑定 + 我的（3.1–3.2）；路 2：今日点课（4.1–4.4）；路 3：月度双视图 + 收费（5.1–5.3、6.1） | Wave 1（契约 + 骨架） |
| Wave 3 | 1（串行） | 只读集成审计（后端路由 × 小程序 api × api-contract 三方比对 + 卡点③四项检查合并）+ 7.1 集成核对 | Wave 2 |

## 质量门

- 每路完成即勾 tasks + 相关单测一次；失败最多修复一轮；不跑全量 / typecheck / lint / build，不起浏览器。
- Wave 1 后编排者 Grep 抽查（存在性 + 非占位）再放 Wave 2。
- Wave 3 审计 0 阻断才进卡点④；页面交用户验收。
