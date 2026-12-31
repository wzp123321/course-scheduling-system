<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSidebar from '@/components/AppSidebar.vue'
import WorkbenchGuideDialog from '@/components/WorkbenchGuideDialog.vue'
import AgentLauncher from '@/components/agent/AgentLauncher.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAuthStore } from '@/stores/auth'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { WORKBENCH_GUIDE_SESSION_KEY } from '@/utils/onboarding'

const route = useRoute()
const auth = useAuthStore()
const agent = useAgentStore()
const agentContext = useAgentContextStore()

/** 工作台首次指引：画像已完善 + 未读 + 当前会话未弹过，三者同时满足才弹 */
const guideVisible = ref(false)

function maybeShowWorkbenchGuide(): void {
  if (guideVisible.value) return
  if (!auth.profileCompleted) return
  if (auth.teacher?.workbenchGuideSeenAt) return
  try {
    if (sessionStorage.getItem(WORKBENCH_GUIDE_SESSION_KEY) === '1') return
    sessionStorage.setItem(WORKBENCH_GUIDE_SESSION_KEY, '1')
  } catch {
    // 会话存储不可用（如隐私模式）时仍展示本次指引
  }
  guideVisible.value = true
}

watch(
  () => [auth.profileCompleted, auth.teacher?.workbenchGuideSeenAt] as const,
  maybeShowWorkbenchGuide,
  { immediate: true },
)

const routeView = computed(() => {
  const raw = route.query.view
  return typeof raw === 'string' ? raw : 'cockpit'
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

onMounted(() => agent.enterArea('workbench'))
onBeforeUnmount(() => {
  agent.leaveArea('workbench')
  agentContext.clearAll()
})
</script>

<template>
  <div class="wbv-shell">
    <AppSidebar />

    <div class="wbv-workspace">
      <div class="m-atmosphere" aria-hidden="true">
        <span class="m-orb cyan"></span>
        <span class="m-orb blue"></span>
        <span class="m-orb purple"></span>
      </div>
      <header class="wbv-topbar">
        <span class="wbv-topbar-title">{{ pageTitle }}</span>
        <div class="wbv-topbar-right">
          <AccountMenu />
        </div>
      </header>
      <main class="wbv-main">
        <div class="wbv-view"><router-view /></div>
      </main>
    </div>

    <AgentDrawer area="workbench" />
    <AgentLauncher />
    <WorkbenchGuideDialog v-model="guideVisible" />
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
/* 统一侧栏后账号入口移到顶栏右侧（与管理端头部一致） */
.wbv-topbar-right {
  margin-left: auto;
  display: flex;
  align-items: center;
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
