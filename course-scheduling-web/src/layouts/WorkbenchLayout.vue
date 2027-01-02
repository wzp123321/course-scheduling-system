<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSidebar from '@/components/AppSidebar.vue'
import TopbarActions from '@/components/TopbarActions.vue'
import WorkbenchGuideDialog from '@/components/WorkbenchGuideDialog.vue'
import AgentLauncher from '@/components/agent/AgentLauncher.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAuthStore } from '@/stores/auth'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { todayCnLabel } from '@/utils/date'
import { WORKBENCH_GUIDE_SESSION_KEY } from '@/utils/onboarding'

const auth = useAuthStore()
const agent = useAgentStore()
const agentContext = useAgentContextStore()

const todayLabel = todayCnLabel()

/** 工作台首次指引：画像已完善 + 未读 + 当前会话未弹过，三者同时满足才弹 */
const guideVisible = ref(false)

const maybeShowWorkbenchGuide = (): void => {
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
};

watch(
  () => [auth.profileCompleted, auth.teacher?.workbenchGuideSeenAt] as const,
  maybeShowWorkbenchGuide,
  { immediate: true },
)

onMounted(() => agent.enterArea('workbench'))
onBeforeUnmount(() => {
  agent.leaveArea('workbench')
  agentContext.clearAll()
})
</script>

<template>
  <div class="wbv-shell">
    <AppSidebar scope="workbench" />

    <div class="wbv-workspace">
      <div class="m-atmosphere" aria-hidden="true">
        <span class="m-orb cyan"></span>
        <span class="m-orb blue"></span>
        <span class="m-orb purple"></span>
      </div>
      <header class="wbv-topbar">
        <div class="wbv-topbar-left">
          <span class="wbv-topbar-date">{{ todayLabel }}</span>
        </div>
        <div class="wbv-topbar-right">
          <TopbarActions />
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
  display: grid;
  grid-template-columns: var(--css-sidebar-width) minmax(0, 1fr);
  width: 100%;
  height: 100vh;
  overflow: hidden;
  background: var(--wbv-bg);
  color: var(--wbv-text);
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
.wbv-topbar-left {
  display: flex;
  align-items: center;
  min-width: 0;
}
.wbv-topbar-date {
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-xs);
  letter-spacing: 0.01em;
  white-space: nowrap;
}
/* 顶栏右侧：主题切换/问题反馈按钮 + 账号菜单（TopbarActions 与 AccountMenu） */
.wbv-topbar-right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 12px;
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
