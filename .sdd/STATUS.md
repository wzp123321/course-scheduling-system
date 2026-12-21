# STATUS（2026-12-21 23:25）

模式：轻量接力
Change：course-core-design  档位：重
进度：39/39（openspec validate --strict 通过）
本轮追加：
- 目录重命名：backend/ → course-scheduling-server/，frontend/ → course-scheduling-web/
- frontend package name → course-scheduling-web；后端 Maven artifactId → course-scheduling-server
- 补充细致自测：后端 263 tests（+29）；前端 35 files / 309 tests（+219）
- 修复前端排课 MOVE 渲染、拖拽 dropEffect 协商、提示学生名、回原位抵消 4 项缺陷
验证：
- 后端 `mvn -B test` → 263/263 通过；`mvn -B -DskipTests package` → 退出码 0
- 前端 `pnpm test` → 35 files / 309 tests 通过；`pnpm build` → 退出码 0
- 浏览器回归（重命名后正常 UI）：MOVE drop=1、学生池/顺延拖入正常、刷新后一致；见 .sdd/runtime-verification-after-rename.md
- 证据目录 .sdd/e2e/ 与 .sdd/e2e-after-rename/ 已加入根 .gitignore（仅本地保留）
下一步：本地提交（不 push）；按用户要求完成 commit
