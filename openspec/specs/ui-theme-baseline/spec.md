# ui-theme-baseline Specification

## Purpose
约束前端页面的视觉值来源与样式边界，使颜色、字号、圆角统一来自 Element Plus 主题变量，避免自建 token、裸色值与覆写组件外观造成界面风格漂移。

## Requirements

### Requirement: 视觉值唯一来源

页面与组件的颜色、字号、圆角、阴影 SHALL 取自 Element Plus 主题运行时变量（`--el-*`）、组件自身默认值或由主题文件统一定义的派生变量（管理后台 `--css-*`、工作台 `--wbv-*`）；页面与组件样式 MUST NOT 写裸十六进制色值或裸字号，MUST NOT 新建第二套独立色板或额外 token 命名空间。

#### Scenario: 页面样式不出现裸色值
- **WHEN** 审查任一前端页面或组件的 `<style>` 与全局样式文件
- **THEN** 颜色、字号、圆角均以主题变量、派生变量或组件 props 表达，不出现裸 hex 颜色值与裸 px 字号

#### Scenario: 语义色只表达状态
- **WHEN** 页面需要表达成功、警告、危险等语义
- **THEN** 使用对应的 `--el-color-success` / `--el-color-warning` / `--el-color-danger` 变量，且不挪作装饰用途

#### Scenario: 派生变量随主题切换
- **WHEN** 主题由浅色切换为深色或由深色切换为浅色
- **THEN** `--css-*` 与 `--wbv-*` 均在主题变量文件中按主题整体定义并同步变化，不残留在组件局部样式里

### Requirement: 不覆写组件库外观

项目样式 SHALL NOT 通过 `:deep()`、`!important` 或直接选择器改写 Element Plus 组件内部外观；需要调整时 SHALL 使用组件 props、slots 或主题变量。

#### Scenario: 组件外观由主题驱动
- **WHEN** 需要调整 Element Plus 组件的颜色、圆角或间距
- **THEN** 通过主题变量或组件 props 完成，不写 `:deep()` 与 `!important`

#### Scenario: 表格与弹层外观一致
- **WHEN** 打开表格页、弹窗或抽屉
- **THEN** 其边框、表头底色、圆角由主题变量统一派生，不出现页面级单独覆写

### Requirement: 禁止模板化 AI 视觉套路

页面 MUST NOT 使用蓝紫渐变、玻璃拟态、重阴影、超大圆角卡片、左侧彩色边框瓷砖、emoji 当功能图标、装饰性 eyebrow 小标题或手写 SVG 图标；图标 SHALL 使用组件库图标。

#### Scenario: 页面不含渐变与重阴影
- **WHEN** 审查任一前端页面样式
- **THEN** 不出现渐变背景、多层阴影或超过主题圆角的卡片

#### Scenario: 图标来自组件库
- **WHEN** 页面需要图标
- **THEN** 使用 `@element-plus/icons-vue` 图标组件或组件 `icon` prop，不手写 `<svg><path>` 图标

### Requirement: 浅色与深色主题切换
系统 SHALL 提供浅色与深色两档主题切换，入口位于账号菜单；选择 SHALL 在本地持久化并在页面首次渲染前生效，切换 MUST NOT 丢失当前业务页面状态、未提交输入或在途对话与待确认动作。

#### Scenario: 切换深色主题
- **WHEN** 教师在账号菜单中选择深色主题
- **THEN** 管理后台、工作台、抽屉、弹窗与助手面板的颜色同步切换为深色语义，当前页面数据与输入保持不变

#### Scenario: 刷新后保持主题
- **WHEN** 教师刷新页面或重新登录
- **THEN** 页面按上次选择的主题渲染，不出现先浅色后深色的明显闪屏

#### Scenario: 切回浅色主题
- **WHEN** 教师在深色主题下选择浅色主题
- **THEN** 全站恢复浅色主题，无局部残留深色背景或浅色文字对比不足

### Requirement: 工作台可读性字号下限
工作台正文与标签 SHALL 使用不小于 12px 的字号，正文基准 SHALL 为 14px，且所有字号 SHALL 通过主题变量或统一字号变量表达；MUST NOT 出现 10px 或 11px 字号。

#### Scenario: 查看工作台字号
- **WHEN** 审查工作台视图、组件与布局样式
- **THEN** 不存在 10px 与 11px 字号声明，正文与标签字号均不小于 12px

#### Scenario: 密集区域不裁切
- **WHEN** 字号提升后在常见桌面宽度下查看今日课表、月度列表与侧栏
- **THEN** 文字不溢出容器，按钮与状态标签不重叠或被截断
