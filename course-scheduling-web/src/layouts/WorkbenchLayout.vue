<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Calendar, DataAnalysis, Money, Tickets, User } from '@element-plus/icons-vue'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSwitcher from '@/components/AppSwitcher.vue'
import AgentLauncher from '@/components/agent/AgentLauncher.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'

const route = useRoute()
const router = useRouter()
const agent = useAgentStore()
const agentContext = useAgentContextStore()

type TopView = 'today' | 'overview' | 'detail' | 'students'
interface NavItem {
  key: TopView
  label: string
  icon: typeof Calendar
  target: string
}

const navItems: NavItem[] = [
  { key: 'today', label: '今日课程', icon: Calendar, target: 'today' },
  { key: 'overview', label: '月度概况', icon: DataAnalysis, target: 'overview' },
  { key: 'detail', label: '月度明细', icon: Tickets, target: 'detail-course' },
  { key: 'students', label: '学生与课程', icon: User, target: 'students' },
]

const routeView = computed(() => {
  const raw = route.query.view
  return typeof raw === 'string' ? raw : 'today'
})

const activeView = computed<TopView>(() => {
  const view = routeView.value
  if (view === 'overview' || view === 'students') return view
  if (view.startsWith('detail')) return 'detail'
  return 'today'
})

const pageTitle = computed(() => {
  const view = routeView.value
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
          <AppSwitcher icon-only />
        </div>
      </div>
    </aside>

    <div class="wbv-workspace">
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
  --wbv-side-active: #eaf0fb;
  --wbv-side-active-text: #255fbf;
  display: grid;
  grid-template-columns: 216px minmax(0, 1fr);
  width: 100%;
  height: 100vh;
  overflow: hidden;
  background: var(--wbv-bg);
  color: var(--wbv-text);
}

.wbv-side {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100vh;
  padding: 0 12px 14px;
  border-right: 1px solid var(--wbv-line);
  background: #fbfbf9;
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
  place-items: center;
  border-radius: 6px;
  background: #275ec4;
  color: #fff;
  font-size: 15px;
  font-weight: 700;
}
.wbv-brand-name {
  font-size: 15px;
  font-weight: 650;
  letter-spacing: 0.02em;
}

.wbv-side-label {
  padding: 14px 10px 7px;
  color: var(--wbv-text-3);
  font-size: 11px;
  line-height: 1;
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
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--wbv-text-2);
  cursor: pointer;
  text-align: left;
  transition: color 0.15s, background 0.15s;
}
.wbv-nav-item {
  height: 38px;
  padding: 0 11px;
  font-size: 14px;
}
.wbv-nav-item:hover,
.wbv-utility:hover {
  background: #f1f1ed;
  color: var(--wbv-text);
}
.wbv-nav-item.active {
  background: var(--wbv-side-active);
  color: var(--wbv-side-active-text);
  font-weight: 600;
}
.wbv-nav-item:focus-visible,
.wbv-utility:focus-visible,
.wbv-brand:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: -2px;
}
.wbv-utility {
  height: 31px;
  padding: 0 11px;
  font-size: 13px;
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
.wbv-side-bottom :deep(.hd-user .u-avatar) {
  width: 30px;
  height: 30px;
  font-size: 12px;
}
.wbv-side-bottom :deep(.hd-user .u-name) {
  overflow: hidden;
  color: var(--wbv-text);
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.wbv-side-bottom :deep(.hd-user .el-icon) {
  margin-left: auto;
  color: var(--wbv-text-3);
  font-size: 12px;
}

.wbv-workspace {
  display: flex;
  min-width: 0;
  min-height: 0;
  flex-direction: column;
  height: 100vh;
}
.wbv-topbar {
  display: flex;
  height: 46px;
  flex: 0 0 46px;
  align-items: center;
  padding: 0 34px;
  border-bottom: 1px solid var(--wbv-line);
  background: var(--wbv-bg);
}
.wbv-topbar-title {
  color: var(--wbv-text-2);
  font-size: 12px;
  letter-spacing: 0.01em;
}
.wbv-main {
  flex: 1 1 auto;
  min-height: 0;
  overflow: auto;
  padding: 22px 34px 32px;
}
.wbv-view {
  width: 100%;
  max-width: 1260px;
  margin: 0 auto;
}

@media (max-width: 1100px) {
  .wbv-shell {
    grid-template-columns: 190px minmax(0, 1fr);
  }
  .wbv-main {
    padding: 18px 24px 28px;
  }
  .wbv-topbar {
    padding: 0 24px;
  }
}
</style>
