# ui-theme-baseline Specification

## Purpose
约束前端页面的视觉值来源与样式边界，使颜色、字号、圆角统一来自 Element Plus 主题变量，避免自建 token、裸色值与覆写组件外观造成界面风格漂移。

## Requirements

### Requirement: 视觉值唯一来源

页面与组件的颜色、字号、圆角、阴影 SHALL 取自 Element Plus 主题运行时变量（`--el-*`）或组件自身默认值；页面样式 MUST NOT 写裸十六进制色值，也 MUST NOT 新建第二套颜色 token。

#### Scenario: 页面样式不出现裸色值
- **WHEN** 审查任一前端页面或组件的 `<style>` 与全局样式文件
- **THEN** 颜色、字号、圆角均以 `--el-*` 变量或组件 props 表达，不出现裸 hex 颜色值

#### Scenario: 语义色只表达状态
- **WHEN** 页面需要表达成功、警告、危险等语义
- **THEN** 使用对应的 `--el-color-success` / `--el-color-warning` / `--el-color-danger` 变量，且不挪作装饰用途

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
