<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Calendar, DataAnalysis, Money, Moon, Odometer, Sunny, Tickets, User } from '@element-plus/icons-vue'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSwitcher from '@/components/AppSwitcher.vue'
import AgentLauncher from '@/components/agent/AgentLauncher.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { useThemeStore } from '@/stores/theme'

const route = useRoute()
const router = useRouter()
const agent = useAgentStore()
const agentContext = useAgentContextStore()
const themeStore = useThemeStore()

type TopView = 'cockpit' | 'today' | 'overview' | 'detail' | 'students'
interface NavItem {
  key: TopView
  label: string
  icon: typeof Calendar
  target: string
}

const navItems: NavItem[] = [
  { key: 'cockpit', label: '驾驶舱', icon: Odometer, target: 'cockpit' },
  { key: 'today', label: '今日课程', icon: Calendar, target: 'today' },
  { key: 'overview', label: '月度概况', icon: DataAnalysis, target: 'overview' },
  { key: 'detail', label: '月度明细', icon: Tickets, target: 'detail-course' },
  { key: 'students', label: '学生与课程', icon: User, target: 'students' },
]

const routeView = computed(() => {
  const raw = route.query.view
  return typeof raw === 'string' ? raw : 'cockpit'
})

const activeView = computed<TopView>(() => {
  const view = routeView.value
  if (view === 'cockpit' || view === 'overview' || view === 'students') return view
  if (view.startsWith('detail')) return 'detail'
  if (view === 'today' || view === 'missed') return 'today'
  return 'cockpit'
})

const pageTitle = computed(() => {
  const view = routeView.value
  if (view === 'cockpit') return '驾驶舱'
  if (view === 'overview') return '月度概况'
  if (view === 'detail-bill') return '月度明细 · 收费明细'
  if (view === 'detail-attendance') return '月度明细 · 上课情况'
  if (view.startsWith('detail')) return '月度明细 · 课程明细'
  if (view === 'students') return '学生与课程'
  if (view === 'missed') return '上月漏点补记'
  return '今日课程'
})

function goWorkbenchView(target: string): void {
  // 主动切换视图时清掉助手引导参数，避免旧引导在本页再次执行。
  void router.push({ path: '/workbench', query: { view: target } })
}

onMounted(() => agent.enterArea('workbench'))
onBeforeUnmount(() => {
  agent.leaveArea('workbench')
  agentContext.clearAll()
})
</script>

<template>
  <div class="wbv-shell">
    <aside class="wbv-side">
      <button type="button" class="wbv-brand" @click="goWorkbenchView('today')">
        <span class="wbv-logo">课</span>
        <span class="wbv-brand-name">课时管理</span>
      </button>

      <div class="wbv-side-label">工作台</div>
      <nav class="wbv-nav" aria-label="工作台视图">
        <button
          v-for="item in navItems"
          :key="item.key"
          type="button"
          class="wbv-nav-item"
          :class="{ active: activeView === item.key }"
          :aria-current="activeView === item.key ? 'page' : undefined"
          @click="goWorkbenchView(item.target)"
        >
          <el-icon :size="16"><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </button>
      </nav>

      <div class="wbv-side-label wbv-utility-label">常用</div>
      <div class="wbv-utilities">
        <button type="button" class="wbv-utility" @click="router.push('/admin/schedule')">
          <el-icon :size="15"><Calendar /></el-icon>
          <span>排课</span>
        </button>
        <button type="button" class="wbv-utility" @click="router.push('/admin/bills')">
          <el-icon :size="15"><Money /></el-icon>
          <span>收费单</span>
        </button>
      </div>

      <div class="wbv-side-bottom">
        <div class="wbv-account">
          <AccountMenu />
          <button
            type="button"
            class="wbv-theme-toggle"
            :aria-label="themeStore.theme === 'dark' ? '切换到浅色主题' : '切换到深色主题'"
            :title="themeStore.theme === 'dark' ? '切换到浅色主题' : '切换到深色主题'"
            @click="themeStore.toggle()"
          >
            <el-icon :size="15"><Sunny v-if="themeStore.theme === 'dark'" /><Moon v-else /></el-icon>
          </button>
          <AppSwitcher icon-only />
        </div>
      </div>
    </aside>

    <div class="wbv-workspace">
      <div class="m-atmosphere" aria-hidden="true">
        <span class="m-orb cyan"></span>
        <span class="m-orb blue"></span>
        <span class="m-orb purple"></span>
      </div>
      <header class="wbv-topbar">
        <span class="wbv-topbar-title">{{ pageTitle }}</span>
      </header>
      <main class="wbv-main">
        <div class="wbv-view"><router-view /></div>
      </main>
    </div>

    <AgentDrawer area="workbench" />
    <AgentLauncher />
  </div>
</template>

<style scoped>
.wbv-shell {
  --wbv-bg: #f5f5f1;
  --wbv-panel: #ffffff;
  --wbv-line: #e7e5df;
  --wbv-line-soft: #efede8;
  --wbv-text: #252a31;
  --wbv-text-2: #656c75;
  --wbv-text-3: #9a9b96;
  --wbv-side-bg: #fbfbf9;
  --wbv-hover: #f1f1ed;
  --wbv-surface: #fbfbf8;
  --wbv-track: #ecebe6;
  --wbv-accent: #255fbf;
  --wbv-accent-hover: #1d4b9b;
  --wbv-accent-soft: #f8fafe;
  --wbv-side-active: #eaf0fb;
  --wbv-side-active-text: #255fbf;
  --wbv-font-xs: 12px;
  --wbv-font-sm: 13px;
  --wbv-font-base: 14px;
  --wbv-font-lg: 15px;
  --wbv-font-xl: 18px;
  --wbv-font-2xl: 20px;
  --wbv-font-xxl: 22px;
  --wbv-font-3xl: 26px;
  --wbv-font-4xl: 28px;
  display: grid;
  grid-template-columns: var(--css-sidebar-width) minmax(0, 1fr);
  width: 100%;
  height: 100vh;
  overflow: hidden;
  background: var(--wbv-bg);
  color: var(--wbv-text);
}

html.dark .wbv-shell {
  --wbv-bg: #0b0f1a;
  --wbv-panel: #0e1526;
  --wbv-line: #243050;
  --wbv-line-soft: #1c2740;
  --wbv-text: #e8eefc;
  --wbv-text-2: #b6c2da;
  --wbv-text-3: #8ea0c0;
  --wbv-side-bg: #0a0e18;
  --wbv-hover: #16203a;
  --wbv-surface: #111a2e;
  --wbv-track: #1c2740;
  --wbv-accent: #6b8df8;
  --wbv-accent-hover: #93acfa;
  --wbv-accent-soft: #121a3a;
  --wbv-side-active: #1f316e;
  --wbv-side-active-text: #cdd9ff;
  --wbv-nav-dot: #22d3ee;
  --wbv-font-xs: 12px;
  --wbv-font-sm: 13px;
  --wbv-font-base: 14px;
  --wbv-font-lg: 15px;
}

/* 侧栏深色化（FR-02/FR-06）：与管理后台同一套配色（--css-sidebar-*），宽度统一 208px。
   仅在 .wbv-side 作用域内重定向 side 引用到的 wbv 变量，内容区浅色体系不变；
   变量取值全部引用 admin 侧栏 token，深浅主题自动跟随（html.dark 下与后台一致）。 */
.wbv-side {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100vh;
  padding: 0 12px 16px;
  --wbv-text: var(--css-sidebar-text);
  --wbv-text-2: var(--css-sidebar-text);
  --wbv-text-3: var(--css-sidebar-group);
  --wbv-line: var(--css-sidebar-hover);
  --wbv-line-soft: var(--css-sidebar-hover);
  --wbv-hover: var(--css-sidebar-hover);
  --wbv-side-bg: var(--css-sidebar-bg);
  --wbv-side-active: var(--el-color-primary);
  --wbv-side-active-text: #ffffff;
  border-right: 1px solid var(--wbv-line);
  background: var(--wbv-side-bg);
}

.wbv-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 62px;
  padding: 0 8px;
  border: 0;
  background: transparent;
  color: var(--wbv-text);
  cursor: pointer;
  text-align: left;
}
.wbv-logo {
  display: inline-grid;
  width: 28px;
  height: 28px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 6px;
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-size: var(--wbv-font-lg);
  font-weight: 700;
}
.wbv-brand-name {
  font-size: var(--wbv-font-lg);
  font-weight: 650;
  letter-spacing: 0.02em;
  white-space: nowrap;
}

.wbv-side-label {
  padding: 14px 10px 6px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  line-height: 1.4;
}
.wbv-utility-label {
  padding-top: 22px;
}
.wbv-nav,
.wbv-utilities {
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.wbv-nav-item,
.wbv-utility {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  border: 1px solid transparent; /* 占位边框：深色选中态描边不引起布局位移 */
  border-radius: 6px;
  background: transparent;
  color: var(--wbv-text-2);
  cursor: pointer;
  text-align: left;
  transition: color 0.15s, background 0.15s;
}
.wbv-nav-item {
  height: 40px;
  padding: 0 11px;
  font-size: var(--wbv-font-base);
  white-space: nowrap;
}
.wbv-nav-item:hover,
.wbv-utility:hover {
  background: var(--wbv-hover);
  color: var(--wbv-text);
}
.wbv-nav-item.active {
  position: relative;
  background: linear-gradient(90deg, rgba(37, 95, 191, 0.85), rgba(37, 95, 191, 0.55));
  color: var(--wbv-side-active-text);
  font-weight: 600;
  overflow: hidden;
}
/* 选中项右侧科技感脉冲点（深色主题下发光更明显） */
.wbv-nav-item.active::after {
  content: '';
  width: 5px;
  height: 5px;
  flex-shrink: 0;
  margin-left: auto;
  border-radius: 50%;
  background: var(--wbv-nav-dot, var(--wbv-side-active-text));
  box-shadow: 0 0 6px var(--wbv-nav-dot, var(--wbv-side-active-text));
  animation: m-dot 2.2s ease-in-out infinite;
}
/* 深色主题：选中项渐变描边 + 内发光呼吸（对齐设计稿 activeGlow） */
html.dark .wbv-nav-item.active {
  background: linear-gradient(90deg, rgba(59, 130, 246, 0.26), rgba(139, 92, 246, 0.16));
  border-color: rgba(59, 130, 246, 0.4);
  box-shadow: inset 0 0 14px rgba(59, 130, 246, 0.18);
  animation: m-active-glow 2.8s ease-in-out infinite;
}
.wbv-nav-item:focus-visible,
.wbv-utility:focus-visible,
.wbv-brand:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: -2px;
}
.wbv-utility {
  height: 32px;
  padding: 0 11px;
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}

.wbv-side-bottom {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px solid var(--wbv-line-soft);
}
.wbv-account {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 3px;
}
.wbv-side-bottom :deep(.el-dropdown) {
  flex: 1 1 auto;
  min-width: 0;
}
.wbv-side-bottom :deep(.hd-user) {
  display: flex;
  justify-content: flex-start;
  width: 100%;
  min-width: 0;
  padding: 4px 2px;
  border-radius: 6px;
  color: var(--wbv-text-3);
  cursor: pointer;
}
/* 仅覆写头像尺寸，不覆盖 el-avatar 的背景与图标颜色变量 */
.wbv-side-bottom :deep(.hd-user .u-avatar) {
  --el-avatar-size: 30px;
  --u-avatar-size: 30px;
  width: var(--u-avatar-size);
  height: var(--u-avatar-size);
}
.wbv-side-bottom :deep(.hd-user .u-name) {
  overflow: hidden;
  color: var(--wbv-text);
  font-size: var(--wbv-font-sm);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.wbv-side-bottom :deep(.hd-user > .el-icon) {
  margin-left: auto;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
/* 深色侧栏下的切换按钮：与管理后台 .aside-foot 的按钮配色一致（FR-06） */
.wbv-side-bottom :deep(button.app-switcher-icon),
.wbv-theme-toggle {
  color: var(--css-sidebar-text);
  border-color: var(--css-sidebar-hover);
  background: transparent;
}
.wbv-side-bottom :deep(button.app-switcher-icon:hover),
.wbv-theme-toggle:hover {
  color: var(--css-sidebar-text);
  border-color: var(--el-color-primary-light-5);
  background: var(--css-sidebar-hover);
}
/* 侧栏主题切换（icon-only，与切换后台按钮同规格） */
.wbv-theme-toggle {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  flex: 0 0 auto;
  border: 1px solid var(--css-sidebar-hover);
  border-radius: 6px;
  cursor: pointer;
  transition: color 0.15s, border-color 0.15s, background 0.15s;
}

.wbv-workspace {
  display: flex;
  min-width: 0;
  min-height: 0;
  flex-direction: column;
  height: 100vh;
  position: relative;
}
.wbv-topbar {
  display: flex;
  height: 46px;
  flex: 0 0 46px;
  align-items: center;
  padding: 0 16px;
  border-bottom: 1px solid var(--wbv-line);
  background: var(--wbv-bg);
}
.wbv-topbar-title {
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  letter-spacing: 0.01em;
}
.wbv-main {
  flex: 1 1 auto;
  min-height: 0;
  overflow: auto;
  padding: 12px 16px 16px;
  position: relative;
}
.wbv-view {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  min-width: 0;
  position: relative;
  z-index: 1;
}
/* 页面壳与驾驶舱纵向撑满：内容不足一屏时主网格拉伸贴底，无大片留白 */
.wbv-view > :deep(.wbv-page) {
  flex: 1;
}
.wbv-view :deep(.cockpit) {
  flex: 1;
}

@media (max-width: 1100px) {
  .wbv-shell {
    grid-template-columns: 190px minmax(0, 1fr);
  }
  .wbv-main {
    padding: 10px 12px 12px;
  }
  .wbv-topbar {
    padding: 0 12px;
  }
}
</style>
