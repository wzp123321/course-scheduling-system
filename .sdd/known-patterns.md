# known-patterns（跨波回归共享，编排层与各波强制参考）

| 编号 | 类别 | 现象 | 根因 | 波及波次 | 处理方式 |
|---|---|---|---|---|---|
| KP-01 | 测试依赖真实日期 | 集成测试两用例「确认线程未进入等待动作锁状态」，随日期推移必挂 | 测试夹具写死 `T0=2026-12-23`，而 `AgentActionService.getOwned()` 懒过期用系统时钟 `DateTimeUtil.now()`，不读注入的 `Mock/MutableClock` | Stage 5 构建门 | 测试夹具改为取未来最近 23:59:30；生产侧混用时钟源仅记录未改（如需可控时钟，应给 `AgentActionService` 注入 `Clock`） |
| KP-02 | MySQL 版本类型显示差异 | `AgentSchemaMigrationTest` 断言 `bigint` 实得 `bigint(20)` | MySQL 5.7 `information_schema.columns.column_type` 带整数显示宽度，8.0 不带；测试直接比较 `column_type` | Stage 5 构建门 | `assertColumn` 加 `normalizeType`：期望无 `(` 时去掉整数显示宽度再比；`tinyint(1)`/`varchar(n)` 仍精确匹配 |
