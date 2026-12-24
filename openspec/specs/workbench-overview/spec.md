# workbench-overview Specification

## Purpose
定义教师工作台首页的信息呈现方式：以 Element Plus 指标组件表达今日进度与待办，让教师打开即可看到今日课程与待处理事项，不依赖装饰性视觉。

## Requirements

### Requirement: 今日进度以指标区呈现

工作台首页 SHALL 以 Element Plus 卡片与统计组件（`el-card` + `el-statistic`）呈现今日已点 / 今日总数与待办笔数，今日进度 SHALL 以 `el-progress` 或等价文本表达；首页 MUST NOT 使用渐变背景 Hero、网格底纹、eyebrow 小标签或手写 SVG 进度环。

#### Scenario: 进入工作台看到指标
- **WHEN** 已登录教师进入工作台首页
- **THEN** 页面上方展示今日已点 / 总数、待办笔数与今日进度，且不含渐变背景与装饰性小标题

#### Scenario: 指标加载中
- **WHEN** 工作台概览数据请求未返回
- **THEN** 指标区显示加载态且布局不塌陷

#### Scenario: 指标加载失败
- **WHEN** 工作台概览请求失败
- **THEN** 展示错误说明与重试入口，不显示为 0 或空态

### Requirement: 保留快捷操作与今日课表入口

工作台首页 SHALL 保留处理今日课程、前往排课、查看上月漏点等快捷入口，以及今日课表与待办面板；快捷入口 SHALL 使用 Element Plus 按钮语义，主操作每屏不超过一个。

#### Scenario: 点击处理今日课程
- **WHEN** 教师点击主操作「处理今日课程」
- **THEN** 页面滚动定位到今日课表区域

#### Scenario: 查看上月漏点
- **WHEN** 教师点击「上月漏点」入口
- **THEN** 页面切换到漏点列表并显示漏点数量
