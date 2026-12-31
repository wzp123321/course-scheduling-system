# STATUS（2026-12-31 14:12）

模式：轻量接力
Change：new-teacher-onboarding　档位：中
进度：14/14（openspec status：complete），change 未归档
已完成：Wave1 三路（BE 1.1–1.5 / Web 2.1–2.5 / Mini 3.1–3.3）+ Wave2 只读集成审计（0 阻断 / 11 条建议）+ 4.1
验证：后端 OnboardingApiTest 3/3、GuideAckApiTest 5/5（mvn exit 0）；Web 7 个 spec 文件 50 项通过（vitest exit 0）；小程序 3 套件 38 项通过 + tsc --noEmit exit 0；openspec validate --strict 通过
阻塞：无
下一步：卡点④ 提交门（待用户选提交方式）
遗留（审计 🟡，不阻断）：SQL 存量库 ALTER 未执行；Web api 层/DashboardView 集成断言未补；小程序页面接线无自动测试；today 导览判定只读本地缓存；TeacherController 注释写 GET（实为 POST）；40401 未覆盖；3 个既有未提交改动（miniapp project.config.json / utils/request.ts / HttpWechatOpenidResolver.java）非本轮，提交时应剔除
