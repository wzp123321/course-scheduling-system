# 前端详细设计（ui-refresh-de-ai-look）

## 1. 范围与引用

只改 `course-scheduling-web`（Vue 3 + TS + Vite + Element Plus 2.14.10）；无后端、无接口、无 DDL、无 store 结构变更。设计输入：

- `design.md` D1–D7（决策与理由，本文只引用编号不复述）
- `specs/ui-theme-baseline/spec.md`、`specs/workbench-overview/spec.md`、`specs/agent-assistant-ui/spec.md`
- `tasks.md` 第 1–5 章（任务真源）

本文只写「改哪个文件、哪个选择器 / 变量 / 方法、改成什么」。所有路径相对 `course-scheduling-web/`。

## 2. 依赖与组件 API 事实（2026-12-24 核实）

### 2.1 `vue-element-plus-x@2.0.3`

从 npm tarball 的 `types/` 与 `dist/es/` 核实（非文档记忆）：

- 导出：`Bubble`、`BubbleList`、`XSender` 等均具名导出，可按需 `import { BubbleList, Bubble } from 'vue-element-plus-x'`。
- 依赖含 `x-sender`、`virtua`、`@vueuse/core`、`radash`、`deepmerge`、`ts-md5`；peer 为 `element-plus ^2.9.7`、`vue ^3.5.17`。

**BubbleList**（`BubbleListProps`）

| 项 | 名称 |
|---|---|
| props | `list`、`autoScroll`、`maxHeight`、`virtual`、`itemKey`、`itemType`、`topStatus`、`bottomStatus`、`loadMoreTopThreshold`、`showBackButton`、`shouldFollowContent` |
| events | `loadMoreTop`（模板 `@load-more-top`）、`loadMoreBottom`、`scrollStateChange`、`unreadCountChange` |
| slots | `topStatus({status,position})`、`item({item,index,itemType,scrollState})`、`content({item})`、`footer({item})`、`avatar({item})`、`header({item})`、`loading({item})`、`bottomStatus`、`backToBottom` |
| expose | `scrollToBottom`、`scrollToTop`、`scrollToBubble`、`loadMoreTopComplete`、`loadMoreBottomComplete` |

要点：`footer` 是**逐条消息**插槽（参数 `{ item }`），不是列表级；`topStatus` 形如 `{ type: 'idle' | 'loading' | 'no-more' | 'error', text?: string } | null`；`list` 项字段见 `BubbleProps` + `id/key/type/itemType`。

**Bubble**（`BubbleProps`）：`placement: 'start' | 'end'`、`content`、`loading`、`shape: 'round' | 'corner'`、`variant: 'filled' | 'borderless' | 'outlined' | 'shadow'`、`maxWidth`、`noStyle`；slots：`avatar`、`header`、`content`、`footer`、`loading`。

**XSender**（无 `v-model`，非受控输入）

| 项 | 名称 |
|---|---|
| props | `placeholder`、`maxLength`、`submitType`（默认 `'enter'`：Enter 发送、Shift+Enter 换行）、`loading`、`disabled`、`clearable`、`variant`（`'default'` / `'updown'`）、`autoFocus`、`device`、`customStyle` |
| emits | `submit`、`change`、`cancel`、`pasteFile` |
| expose | `getModelValue()`（返回 `{ text, html }`）、`setText(text)`、`setHtml(html)`、`clear()`、`focus()`、`blur()`、`senderState`（`{ isEmpty, textLength, tipShow }`） |
| slots | `header`、`prefix`、`action-list`、`footer` |

要点：`action-list` 默认预设已含发送按钮、`loading` 时的取消按钮、`clearable` 时的清空按钮，无需自绘发送按钮；组件内部已处理 `compositionstart/compositionend`，外层不再写 IME 守卫。

### 2.2 Element Plus 2.14.10 主题变量（已在 `node_modules/element-plus/dist/index.css` 核对存在）

`--el-dialog-border-radius`、`--el-dialog-title-font-size`、`--el-dialog-padding-primary`、`--el-drawer-padding-primary`、`--el-table-border-color`、`--el-table-header-bg-color`、`--el-table-header-text-color`、`--el-table-row-hover-bg-color`、`--el-card-border-color`、`--el-descriptions-item-bordered-label-background`、`--el-messagebox-border-radius`、`--el-color-{success,warning,danger}-{light-3,5,7,8,9,dark-2}`。

这些变量定义在组件根选择器上（如 `.el-table{--el-table-border-color:…}`），覆盖时必须写在同名组件选择器上，写在 `:root` 不生效。

### 2.3 现状基线（改动前需记录，对应 task 1.3）

`pnpm typecheck`、`pnpm test` 退出码与用例数（46 files / 394 tests，见 `.sdd/STATUS.md`）作为回归基线。

## 3. 样式值源收敛（tasks 2.1 / 2.2）

### 3.1 分层规则

- `src/styles/variables.css` 是**唯一**允许出现裸 hex 的文件（主题定义层）；`element.css`、`layout.css`、任何 `.vue` 的 `<style>` 一律零 hex、零 `rgba()`、零 `!important`、零 `:deep()` 覆写组件内部外观。
- 调整组件外观只允许在组件根选择器上赋值 `--el-*` 变量，不写 `background` / `border` / `padding` 这类外观属性。
- 语义色只用 `--el-color-success` / `--el-color-warning` / `--el-color-danger`（及派生阶梯），不再用 `--css-color-*`。

### 3.2 `src/styles/variables.css` 目标内容

删除 `--css-color-success` / `--css-color-warning` / `--css-color-danger`；改为在 `:root` 覆盖 EP 语义色，取值沿用既有可读色（避免文字对比度下降），阶梯按 EP 公式 `light-i = base×(1-i/10)+白×(i/10)`、`dark-2 = base×0.8` 计算：

```css
  /* 语义色（沿用既有可读色，阶梯按 Element Plus 公式派生） */
  --el-color-success: #1a8f5a;
  --el-color-success-light-3: #5fb18c;
  --el-color-success-light-5: #8dc7ad;
  --el-color-success-light-7: #baddce;
  --el-color-success-light-8: #d1e9de;
  --el-color-success-light-9: #e8f4ef;
  --el-color-success-dark-2: #157248;

  --el-color-warning: #a55a00;
  --el-color-warning-light-3: #c08c4d;
  --el-color-warning-light-5: #d2ad80;
  --el-color-warning-light-7: #e4ceb3;
  --el-color-warning-light-8: #eddecc;
  --el-color-warning-light-9: #f6efe6;
  --el-color-warning-dark-2: #844800;

  --el-color-danger: #d03050;
  --el-color-danger-light-3: #de6e85;
  --el-color-danger-light-5: #e898a8;
  --el-color-danger-light-7: #f1c1cb;
  --el-color-danger-light-8: #f6d6dc;
  --el-color-danger-light-9: #faeaee;
  --el-color-danger-dark-2: #a62640;
```

其余内容保留原值：`--el-color-primary` 及其阶梯、文本四档、边框三档、填充、`--el-bg-color-page`、`--el-border-radius-base`、`--el-font-size-base`，以及壳层 token（`--css-sidebar-*`、`--css-header-height`、`--css-page-max-width`、`--css-page-bg`、`--css-panel-border`、`--css-divider-inner`、`--css-table-head-bg`、`--css-table-row-hover`）。壳层深色侧栏保留为已知偏差（见 §3.4）。

### 3.3 裸值映射表（`layout.css` 与各 `.vue` 统一按此替换）

| 现裸值 | 替换为 | 现裸值 | 替换为 |
|---|---|---|---|
| `#1d2129` | `var(--el-text-color-primary)` | `#f7f8fa` | `var(--el-fill-color-light)` |
| `#4e5969` | `var(--el-text-color-regular)` | `#f4f5f7` | `var(--el-bg-color-page)` |
| `#86909c` / `#6b7280` | `var(--el-text-color-secondary)` | `#f2f3f5` | `var(--el-fill-color)` |
| `#a8abb2` | `var(--el-text-color-placeholder)` | `#fafbfc` | `var(--el-fill-color-lighter)` |
| `#e5e6eb` | `var(--el-border-color-light)` | `#fff` | `var(--el-bg-color)` |
| `#f0f1f3` / `#eceef2` | `var(--el-border-color-lighter)` | `#2b62e6` | `var(--el-color-primary)` |
| `#dcdfe6` | `var(--el-border-color)` | `#d64545` | `var(--el-color-danger)` |
| `#fff7e8` / `#fffaf2` | `var(--el-color-warning-light-9)` | `#eef4ff` / `#f4f8ff` | `var(--el-color-primary-light-9)` |
| `#fff4e2` | `var(--el-color-warning-light-8)` | `#e8eefc` | `var(--el-color-primary-light-8)` |
| `#ffe0b3` / `#ffdfa8` / `#ffd591` / `#ffcf8a` | `var(--el-color-warning-light-5)` | `#eaf7ef` | `var(--el-color-success-light-9)` |
| `#fdeff2` | `var(--el-color-danger-light-9)` | `#eaeffd` | `var(--el-color-primary-light-9)` |

规则：只换颜色值与 `box-shadow` / `linear-gradient` 声明，不改选择器结构与尺寸；近似色阶允许 1 级差异，验收以 8 个列表页与排课网格的截图核对为准。

### 3.4 `src/styles/element.css` 目标内容（全量替换）

```css
/* 组件主题变量：只用 --el-* 变量调整，不写外观属性覆写 */

.el-table {
  --el-table-border-color: var(--el-border-color-light);
  --el-table-header-bg-color: var(--el-fill-color-light);
  --el-table-header-text-color: var(--el-text-color-regular);
  --el-table-row-hover-bg-color: var(--el-fill-color-light);
  font-size: var(--el-font-size-base);
}
.el-card {
  --el-card-border-color: var(--el-border-color-light);
}
.el-dialog {
  --el-dialog-border-radius: 8px;
  --el-dialog-title-font-size: 15px;
}
.el-drawer {
  --el-drawer-padding-primary: 16px;
}
.el-descriptions {
  --el-descriptions-item-bordered-label-background: var(--el-fill-color-light);
}
.el-message-box {
  --el-messagebox-border-radius: 8px;
}
```

删除项（原覆写均为外观属性，且 `.el-table .cell` 的 `padding: 0 12px`、`.el-table--default .el-table__cell` 的 `padding: 8px 0` 与 EP 默认完全一致，属冗余）：`.el-table th.el-table__cell` 背景与字重、`.el-table__inner-wrapper::before`、`.el-tag` 字重、`.el-dialog__title` 字重、`.el-drawer__header` 外边距与内边距、`.el-descriptions__label` 的 `!important` 覆写。

已知可见变化（8 个列表页）：表头字重 500 → 继承默认 400、弹窗标题字重 600 → 400、`el-descriptions` 标签 400 → 700（EP 默认）、弹窗与消息框圆角维持 8px。对应 `questions.md` Q6。

### 3.5 `src/styles/layout.css`

- 按 §3.3 全量替换裸值与 `rgba()` 阴影；侧栏深色区域改用 `var(--css-sidebar-*)`。
- 新增一条引导高亮规则（替代 `WorkbenchView.vue` 的 `:deep` 覆写）：

```css
/* 助手引导定位的课次高亮（自定义类，不覆写组件内部结构） */
.el-table .agent-guided-lesson > td.el-table__cell {
  background-color: var(--el-color-warning-light-9);
}
```

## 4. 工作台指标区（tasks 3.1 / 3.2 / 3.3）

### 4.1 `src/views/workbench/WorkbenchView.vue` 模板（替换现 `.wb-hero` 整段，L340–396）

```vue
<section class="wb-metrics">
  <el-card shadow="never" class="wb-metric-card">
    <div class="wb-metric-head">
      <div>
        <h1 class="wb-greeting">{{ greeting }}，{{ auth.displayName || '老师' }}</h1>
        <p class="wb-greeting-sub">{{ heroDate }} · {{ heroSub }}</p>
      </div>
      <div class="wb-metric-actions">
        <el-button type="primary" :icon="Tickets" @click="scrollToToday">处理今日课程</el-button>
        <el-button :icon="Calendar" @click="router.push('/admin/schedule')">排课</el-button>
        <el-button :icon="DataAnalysis" @click="goMissed">上月漏点（{{ missedCount }}）</el-button>
      </div>
    </div>

    <div v-if="overviewError" class="wb-metric-error">
      <span>工作台数据加载失败，今日进度与待办暂不可用</span>
      <el-button size="small" text type="primary" :loading="overviewLoading" @click="loadOverview">重试</el-button>
    </div>
    <div v-else class="wb-metric-row" v-loading="overviewLoading">
      <el-statistic title="今日已点 / 总数" :value="todayDone" :suffix="`/ ${todayLessons.length}`" />
      <el-statistic title="待办" :value="todoCountNumber" suffix="笔" />
      <div class="wb-metric-progress">
        <span class="wb-metric-label">今日进度</span>
        <el-progress :percentage="todayProgress" :stroke-width="8" :show-text="false" />
        <span class="wb-metric-value num">{{ todayProgress }}%</span>
      </div>
    </div>
  </el-card>
</section>
```

- `:icon` 直接用现有已 import 的 `Tickets` / `Calendar` / `DataAnalysis`，`ArrowRight` 不再使用（从 import 中移除）。
- 保留 `scrollToToday`、`goMissed`、`router.push('/admin/schedule')` 与 `missedCount`。

### 4.2 script 改动

- 删除 `RING_LENGTH`、`ringOffset`（手写进度环专用）。
- 新增 `const overviewError = ref(false)`；`loadOverview()` 成功置 `false`、`catch` 置 `true`（不再只留空态）。
- 新增 `const todoCountNumber = computed(() => Number(todoCount.value) || 0)`（`el-statistic` 的 `value` 只收 number）。
- `heroSub` 文案保留不变。

### 4.3 失败态

`overviewError === true` 时只渲染错误说明 + 「重试」按钮，不渲染 `el-statistic`，避免显示 0 或空态（spec 场景「指标加载失败」）。

### 4.4 CSS 删除清单（`WorkbenchView.vue` `<style scoped>`）

删除整段：`.wb-hero`、`.wb-hero::before`、`.hero-inner`、`.hero-eyebrow`、`.eyebrow-dot`、`.hero-title`、`.hero-sub`、`.hero-actions`、`.hero-btn` 及 `:hover` / `.primary` 变体、`.hero-progress`、`.ring-wrap`、`.progress-ring`、`.ring-track`、`.ring-value`、`.ring-center`、`.hero-metrics`、`.hero-metric`。

新增（只用 `--el-*` 与尺寸）：`.wb-metrics`（容器）、`.wb-metric-card`（`--el-card-padding: 16px`）、`.wb-metric-head`（flex 两端对齐，`gap: 12px`，`flex-wrap: wrap`）、`.wb-greeting`（`font-size: 18px; font-weight: 600; color: var(--el-text-color-primary)`）、`.wb-greeting-sub`（`font-size: 13px; color: var(--el-text-color-secondary)`）、`.wb-metric-actions`（flex，`gap: 8px`）、`.wb-metric-row`（flex，`gap: 32px`，`align-items: center`）、`.wb-metric-progress`（flex column，`gap: 6px`，`min-width: 160px`）、`.wb-metric-label` / `.wb-metric-value`（`--el-text-color-secondary` / `--el-text-color-primary`）、`.wb-metric-error`（flex 两端对齐，`color: var(--el-color-danger)`，`font-size: 13px`）。

另删两处残留：`.rhythm-bar` 的 `linear-gradient(180deg, #6b91ee, #2b62e6)` → `background: var(--el-color-primary-light-3)`；`:deep(.agent-guided-lesson)` 整条规则删除（改由 §3.5 全局规则 + `TodayLessonsPanel` 本地规则承接）。`.rhythm-col small` 的 `#a8abb2` → `var(--el-text-color-placeholder)`。

### 4.5 `TodayLessonsPanel.vue` / `TodoPanel.vue`

- `TodayLessonsPanel.vue`：新增本地规则 `.tl-item.agent-guided-lesson { background: var(--el-color-warning-light-9); }`；裸值按 §3.3 替换（`#f2f3f5`→`var(--el-fill-color)`、`#2b62e6`→`var(--el-color-primary)`、`#eaeffd`→`var(--el-color-primary-light-9)`、`#1a8f5a`→`var(--el-color-success)`、`#e6f6ee`→`var(--el-color-success-light-9)`、`#d46b08`→`var(--el-color-warning)`、`#fff3e4`→`var(--el-color-warning-light-9)`、`#c9cdd4`→`var(--el-color-info-light-5)`、`#f2f3f5` 光环→`var(--el-fill-color)`、`#f7f9fc`/`#e5e6eb`→`var(--el-fill-color-light)`/`var(--el-border-color-light)`）。
- `TodoPanel.vue`：`.todo-hint` 的 `linear-gradient(90deg, #f2f6ff, #f8faff)` → `background: var(--el-color-primary-light-9)`；边框 `#d5e0fa` → `var(--el-color-primary-light-8)`，hover `#8fb0f7` → `var(--el-color-primary-light-5)`；其余裸值按 §3.3 替换，`#d03050` → `var(--el-color-danger)`。

### 4.6 测试

`views/workbench/__tests__/workbenchLogic.spec.ts` 为纯逻辑断言，不依赖被删类名；若有用例引用 `.wb-hero` / `.hero-*` 选择器则改为行为断言（点击「处理今日课程」触发滚动、点击「上月漏点」切 tab、失败态显示重试按钮）。

## 5. 助手界面（tasks 4.1–4.5）

### 5.1 `AgentLauncher.vue`

- 模板：图标改 `<el-icon><ChatDotRound /></el-icon>`（关闭态）/`<el-icon><Close /></el-icon>`（打开态），来自 `@element-plus/icons-vue`；运行中状态用 `<el-badge :is-dot="running">` 包按钮，删除 `agent-launcher-pulse` 与 `@keyframes`。
- 样式：`.agent-launcher` 去 `linear-gradient`、去三层阴影、`border-radius: var(--el-border-radius-round)`（或 50%），背景 `var(--el-color-primary)`、颜色 `var(--el-color-primary)` 反白用 `var(--el-color-white)`；`:hover` 背景 `var(--el-color-primary-light-3)`，只留单层 `var(--el-box-shadow-light)`；`.is-open` 背景 `var(--el-fill-color-dark)`、颜色 `var(--el-text-color-regular)`；`.agent-launcher-tip` 背景 `var(--el-text-color-primary)`、颜色 `var(--el-color-white)`、`border-radius: var(--el-border-radius-base)`、去阴影。
- 位置（`right: 28px; bottom: 28px`）与 `openDrawer` / `closeDrawer` 交互不变。

### 5.2 `AgentDrawer.vue`

**抽屉壳（Q5 方案 A，推荐）**：`<transition>` + `<section class="agent-panel">` 改为 `el-drawer`：

```vue
<el-drawer
  v-model="opened"
  direction="rtl"
  :size="420"
  :with-header="false"
  :modal="false"
  modal-penetrable
  :lock-scroll="false"
  append-to-body
  class="agent-drawer"
  :style="{ '--el-drawer-padding-primary': '0px', maxWidth: 'calc(100vw - 16px)' }"
>
  <div class="agent-shell"> …头部 / agent-body / footer 原结构… </div>
</el-drawer>
```

- `const opened = computed({ get: () => agent.opened, set: (v) => (v ? agent.openDrawer() : agent.closeDrawer()) })`。
- 内部 `.agent-shell { height: 100%; display: flex; flex-direction: column; min-height: 0; }`；`.agent-body` 保留 `flex: 1; min-height: 0; overflow-y: auto`。
- 删除 `.agent-panel`、`.agent-pop-*` 过渡样式与 `@media` 里的面板定位；删除 `.agent-head` 渐变背景（改 `background: var(--el-bg-color)`）。
- 抽屉全高贴右，会与右下角悬浮入口重叠：`AgentLauncher.vue` 根节点加 `v-if="!agent.opened"`（打开期间隐藏入口，关闭由头部关闭按钮与 ESC 完成）。关闭不销毁内容，重开仍见既有对话。
- 非模态但需保留底层页面可点：加 `modal-penetrable`（遮罩 `pointer-events: none`）；`maxWidth: calc(100vw - 16px)` 防窄屏溢出（Q11）。

**头部**：删除 `.agent-head-mark` 及其 svg；标题保留；状态点颜色 `#22c55e` → `var(--el-color-success)`、去 `box-shadow` 光环；`error` → `var(--el-color-danger)`。三个图标按钮的 svg 换 `el-icon` + `Clock` / `Plus` / `Close`，`:hover` 背景 `rgba(43,98,230,.08)` → `var(--el-color-primary-light-9)`。

**欢迎区**：删除 `.agent-welcome-mark` 整块（含 svg 与渐变底），保留标题与副标题；标题字重 650 → 600，副标题颜色 `var(--el-text-color-secondary)`。

**输入区（XSender 接入）**：

```vue
<XSender
  ref="senderRef"
  class="agent-sender"
  :placeholder="'描述要查询或办理的事…'"
  :max-length="agent.maxMessageChars"
  submit-type="enter"
  :disabled="!canSend"
  :title="sendHint"
  @submit="submit"
/>
```

- 不绑 `:loading`（Q10）：XSender 加载态预设的取消按钮 emit 的 `cancel` 无可执行语义；发送中由 `:disabled="!canSend"` 禁用输入，待发送条提供可见反馈，避免死按钮。

- `const senderRef = ref<InstanceType<typeof XSender> | null>(null)`。
- `submit()`：`if (!canSend.value) return; const text = senderRef.value?.getModelValue().text?.trim() ?? ''; if (!text) return; const ok = await agent.sendMessage(text); if (ok) senderRef.value?.clear()`。
- `retrySend()`：成功后 `senderRef.value?.clear()`。
- `pickExample(text)`：改为 `senderRef.value?.setText(text); senderRef.value?.focus()`（不自动发送）。
- `watch(() => agent.area)` 与 `onNewConversation()` 里清空输入：`senderRef.value?.clear()`（`clear()` 内部清空并复位）。
- 删除 `inputText`、`composing`、`onKeydown`、`onCompositionStart/End`、`.agent-composer` / `.agent-input` / `.agent-send-btn` 相关模板与样式、`el-input` 的 import（若为全局注册则无需）。
- 字符计数：`<span class="agent-char-count">{{ senderRef?.senderState?.textLength ?? 0 }}/{{ agent.maxMessageChars }}</span>`（`senderState` 为响应式对象）。
- `el-drawer` 与 `XSender` 按需 import：`import { ElDrawer } from 'element-plus'`（若项目已全局注册 Element Plus 则直接用模板标签，按 `main.ts` 现状决定，不新增全局注册）。
- `AgentContextBar`、`agent-notice`（`#fff6e8`/`#fdeff2` → `var(--el-color-warning-light-9)` / `var(--el-color-danger-light-9)`）、`.agent-history-item`（`#fff` → `var(--el-bg-color)`，圆角 10px → `var(--el-border-radius-base)`）、`.agent-example-btn`（圆角 10px → `var(--el-border-radius-base)`）一并收敛。

### 5.3 `AgentMessageList.vue`（`BubbleList` 接入）

**数据结构**（在组件内定义，不改 `types/agent.ts`）：

```ts
type AgentBubbleItem = {
  id: string | number
  itemType: 'user' | 'assistant' | 'result' | 'streaming'
  placement: 'start' | 'end'
  content: string
  privacy?: string
  privacyNotice?: string
}
```

**映射** `items` computed：

| 来源 | `itemType` | `placement` | 备注 |
|---|---|---|---|
| `message.role === 'USER'` | `user` | `end` | `content = message.content` |
| `message.role === 'ASSISTANT'` | `assistant` | `start` | 同上；`sensitive(message)` 时带 `privacy` / `privacyNotice` |
| `message.role === 'ACTION_RESULT'` | `result` | `start` | `#item` 插槽渲染现有「办理结果」块 |
| `props.streamingText` 非空 | `streaming` | `start` | 追加末项，`id: 'streaming'`，`content: streamingText` |

**模板骨架**：

```vue
<div class="agent-message-list">
  <!-- 非虚拟模式（:virtual="false"）下 BubbleList 不触发 loadMoreTop，加载更早消息用显式按钮 -->
  <div v-if="hasOlder" class="agent-load-older">
    <el-button size="small" text :loading="loadingOlder" @click="loadOlder">加载更早消息</el-button>
  </div>

  <BubbleList
    v-if="items.length > 0"
    :list="items"
    item-key="id"
    :virtual="false"
    :auto-scroll="true"
    max-height="100%"
  >
    <template #item="{ item }">
      <div v-if="item.itemType === 'result'" class="agent-message-result">
        <span class="agent-message-result-tag">办理结果</span>
        <span class="agent-message-content">{{ item.content }}</span>
      </div>
      <div v-else class="agent-bubble-row" :class="`is-${item.placement}`">
        <Bubble :placement="item.placement" :content="item.content" max-width="100%">
          <template v-if="item.itemType === 'streaming'" #content>
            <span class="agent-message-content">{{ item.content }}<span class="agent-streaming-caret" /></span>
          </template>
          <template v-if="item.itemType === 'streaming' || item.privacy" #footer>
            <div v-if="item.itemType === 'streaming'" class="agent-streaming-label">生成中</div>
            <div v-if="item.privacy" class="agent-message-privacy">
              相关文本会交给模型处理
              <div v-if="item.privacyNotice" class="agent-message-privacy-notice">{{ item.privacyNotice }}</div>
            </div>
          </template>
        </Bubble>
      </div>
    </template>
  </BubbleList>
  …动作卡区、加载失败区、空态保持原样…
</div>
```

- 加载更早消息用显式按钮（`hasOlder` / `loadingOlder` 驱动，`loadOlder()` 守卫后 `emit('load-older')`）；不用 `topStatus` / `@load-more-top`——包内 `requestLoadMoreTop` 在非虚拟模式直接 return（Q9）。
- `#item` 内包 `.agent-bubble-row`（`width: 100%`，`is-end` 右对齐 / `is-start` 左对齐）：BubbleList 自定义项容器默认 `justify-content: center`，直接放 `Bubble` 会导致用户气泡居中（Q11）。
- 空列表不渲染 `BubbleList`（`v-if="items.length > 0"`），避免 `flex: 1` 把空态提示挤到底部。
- 删除自管的 `scroller` / `nearBottom` / `onScroll` / `watch` 触底逻辑；`.agent-message-list` 保留 `flex: 1 1 0; min-height: 0` 让 `BubbleList` 取得有界高度（滚动容器交给 `BubbleList` 的 `maxHeight: 100%`，实际高度在 5.2 实测确认）。
- 删除 `.agent-bubble`、`.role-user .agent-bubble`、`.agent-message` 系列自绘气泡样式（气泡外观交给 `Bubble` 默认 `variant`）；保留 `.agent-message-content`、`.agent-streaming-caret`、`.agent-streaming-label`、`.agent-message-privacy*`、`.agent-message-result*`、`.agent-empty-hint`、`.agent-actions`、`.agent-action-load-failure`。
- `.agent-message-result` 补 `width: 100%`（脱离原 flex 行后需撑满）。
- `import { BubbleList, Bubble } from 'vue-element-plus-x'`。

### 5.4 `AgentGuideCard.vue` / `AgentContextBar.vue` / `AgentActionCard.vue` / `AgentRunProgress.vue`

- 裸值按 §3.3 替换；`--css-color-warning` / `--css-color-danger` → `--el-color-warning` / `--el-color-danger`；`#fff` → `var(--el-bg-color)`；`#eaf7ef` → `var(--el-color-success-light-9)`；`#fdeff2` → `var(--el-color-danger-light-9)`。
- 圆角 10px → `var(--el-border-radius-base)`；8px / 6px 保留（属小圆角，不超主题阶梯）。
- 事件、防重复提交、`linkError` 校验逻辑一律不动。

### 5.5 `AgentEntry.vue`

Grep 结果：`layouts/AdminLayout.vue`、`layouts/WorkbenchLayout.vue` 只挂 `AgentDrawer` + `AgentLauncher`，`AgentEntry.vue` 无任何引用（Q7）。建议删除该文件；若不删，至少不新增引用。

### 5.6 测试改造

- `AgentDrawer.examples.spec.ts`：`ElInputStub` 换 `XSenderStub`（暴露 `getModelValue` / `setText` / `clear` / `focus` 与 `senderState`，`emits: ['submit']`）；断言改为「点击示例后 `setText` 被以示例文案调用、`sendMessage` 未被调用」；新增/保留 `submit` 触发 `sendMessage` 的用例。
- 增加 `ElDrawerStub` 使用（现有 stub 已就绪，`props: { modelValue }`，`v-model` 由 `update:modelValue` 回写）。
- `AgentActionCard.spec.ts` 与工作台测试只改与被删类名/结构相关的断言，不删用例。

## 6. 文档同步（task 2.3）

`docs/design/frontend-design.md` §1.8 视觉基线改写为当前结论：值源 = `--el-*`（裸 hex 仅允许在 `styles/variables.css` 主题定义层）、不写 `:deep()` / `!important` 覆写组件外观、图标用 `@element-plus/icons-vue`、AI 对话用 `vue-element-plus-x` 的 `BubbleList` / `XSender`；删除与现状不符的旧表格行，不写修订记录与版本号。改完 `tr -dc '\0' < docs/design/frontend-design.md | wc -c` 必须为 0。

## 7. 验证口径（tasks 5.1 / 5.2）

- `pnpm typecheck`、`pnpm test`、`pnpm build` 退出码 0（`pnpm build` 需先把 `TMP`/`TEMP` 指到项目内 `.build-tmp`，见 `.sdd/STATUS.md`）。
- 静态断言：`grep -nE '#[0-9a-fA-F]{3,8}|rgba?\(' src/styles/element.css src/styles/layout.css src/views/workbench src/components/agent --include='*.vue' --include='*.css'` 无输出；`grep -nE '!important|:deep\(' src/styles src/views/workbench src/components/agent` 无输出；`grep -nE 'linear-gradient|radial-gradient|<svg' src/views/workbench/WorkbenchView.vue src/components/agent` 无输出。
- 浏览器实测（只读子代理或用户执行）：工作台（指标区 / 加载态 / 失败态 / 点「处理今日课程」滚动 / 上月漏点切换）、助手抽屉（打开 / 发送 / 流式 / 动作卡 / 关闭重开 / 加载更早消息）、管理后台 8 个列表页与排课网格无回归；截图逐项对照 `DESIGN.md` 与反 AI 味清单。

## 8. 待确认项（对应 `questions.md`）

- Q5：抽屉载体选 `el-drawer`（推荐，spec 已写）还是保留右下角浮卡（需改 spec）。
- Q6：`element.css` 覆写收敛带来的 8 页细微变化（字重、`el-descriptions` 标签、弹窗圆角维持 8px）与深色侧栏 token 例外是否接受。
- Q7：删除无引用的 `AgentEntry.vue`。
