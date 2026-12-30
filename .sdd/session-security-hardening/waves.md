# session-security-hardening 波次

| 波次 | 路 | 模块 | tasks 条目 | 依赖 |
|---|---|---|---|---|
| Wave 1 | W1-A | 前端文案清理（hint-copy-cleanup） | 见 `openspec/changes/hint-copy-cleanup/tasks.md` 全部 | 无 |
| Wave 1 | W1-B | 后端会话安全（D1+D2+D3+D4+后端单测+api-contract） | 1.1 1.2 1.3 1.4 2.1 | 无 |
| Wave 2 | W2-C | 前端会话安全（auth.ts / ChangePasswordDialog / 4 搜索框 maxlength） | 2.3 | Wave 1 完成（与 W1-A 同文件不并发） |
| Wave 2 | W2-D | 后端上传魔数（FileService + FileServiceTest） | 2.2 | 与 W1-B 同为 maven 模块，串到 Wave 2 避免并发构建冲突 |
| Wave 2 | W2-E | nginx 安全响应头 | 3.1 | 无（与同波其他路无文件交集） |
| Wave 2 后 | R1 / R2 | 交叉评审 + 集成审计（并行 2 路只读） | 3.2 的核对、卡点③ | Wave 2 全部完成 |

## 派活结构播报

- Wave 1 并行 2 路：W1-A 前端文案（vitest）/ W1-B 后端会话安全（mvn 单测）。
- Wave 2 并行 3 路：W2-C 前端会话改造（vitest）/ W2-D 后端上传魔数（mvn 单测）/ W2-E nginx。
- 独立现象说明：后端两条都跑 maven，故意错开波次避免同一 `target/` 并发冲突；前端两条只因写同一批 `.vue` 文件（W1-A 改文案、W2-C 改搜索框）而错开。

## 验收

- 卡点③：R1 交叉评审（静态 diff + 四项检查：存在性 / 非占位 / 契约吻合 / 相关单测真实运行）；R2 集成审计（后端路由 × 前端 api × api-contract 三方 + 字段类型）。
- 用户点击确认：登录、改密码后其他设备是否掉线、连续输错密码提示、上传伪造扩展名文件被拒、学生/课次/反馈搜索框长度上限、页面安全头（devtools Network 响应头）、nginx 配置重载后页面加载正常（CSP 不挡样式/图片）。
