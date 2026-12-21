# STATUS（2026-12-21 23:36）

模式：轻量接力
Change：course-core-design  档位：重
进度：39/39（openspec validate --strict 通过）
最近完成：
- 目录重命名：backend/ → course-scheduling-server/，frontend/ → course-scheduling-web/
- 补充自测：后端 263 tests（+29）；前端 38 files / 326 tests（+236）
- 修复排课 MOVE 渲染/拖拽 dropEffect/提示学生名/回原位抵消 4 项缺陷
- 修复 StudentSelect 冗余详情请求、排课页刷新月份/草稿恢复、部分上课预览单位重复 3 项问题
验证：
- 后端 `mvn -B test` → 263/263 通过、退出码 0
- 前端 `pnpm test` → 38 files / 326 tests 通过；`pnpm build` → 退出码 0
- 浏览器回归：重命名后正常 UI MOVE drop=1；3 项修复聚焦回归（排课刷新恢复/部分上课预览/StudentSelect）全部通过，console/pageerror/failed request 均为 0
- 文档：README 补充项目状态/测试与自测/常见问题；docs/design/frontend-design.md 同步；.sdd/self-test-report.md 更新
- 证据目录 .sdd/e2e/、.sdd/e2e-after-rename/、.sdd/e2e-fixes/ 已加入根 .gitignore
下一步：本地提交（不 push）
