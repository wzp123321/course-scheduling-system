<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSwitcher from '@/components/AppSwitcher.vue'
import AgentEntry from '@/components/agent/AgentEntry.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { todayCnLabel } from '@/utils/date'

const route = useRoute()
const agent = useAgentStore()
const agentContext = useAgentContextStore()
const pageTitle = computed(() => route.meta.title ?? '今日工作台')
const todayLabel = todayCnLabel()

onMounted(() => agent.enterArea('workbench'))
onBeforeUnmount(() => {
  agent.leaveArea('workbench')
  agentContext.clearAll()
})
</script>

<template>
  <div class="wb-shell">
    <header class="wb-header">
      <div class="wb-brand">
        <div class="logo-sq">课</div>
        <div class="brand-name">课时管理</div>
        <span class="wb-title">{{ pageTitle }}</span>
      </div>
      <div class="hd-right">
        <AgentEntry area="workbench" />
        <AppSwitcher />
        <span class="hd-date">{{ todayLabel }}</span>
        <AccountMenu />
      </div>
    </header>

    <main class="main wb-main">
      <div class="page">
        <router-view />
      </div>
    </main>
    <AgentDrawer area="workbench" />
  </div>
</template>
