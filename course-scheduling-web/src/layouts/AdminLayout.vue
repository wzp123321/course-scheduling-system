<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSidebar from '@/components/AppSidebar.vue'
import AgentLauncher from '@/components/agent/AgentLauncher.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { todayCnLabel } from '@/utils/date'

const route = useRoute()
const agent = useAgentStore()
const agentContext = useAgentContextStore()

const todayLabel = todayCnLabel()
const pageTitle = computed(() => route.meta.title ?? '')

onMounted(() => agent.enterArea('admin'))
onBeforeUnmount(() => {
  agent.leaveArea('admin')
  agentContext.clearAll()
})
</script>

<template>
  <el-container class="shell">
    <AppSidebar />

    <el-container direction="vertical" class="shell-col">
      <div class="m-atmosphere" aria-hidden="true">
        <span class="m-orb cyan"></span>
        <span class="m-orb blue"></span>
        <span class="m-orb purple"></span>
      </div>
      <el-header class="header" height="52px">
        <div class="hd-left">
          <div class="hd-title">{{ pageTitle }}</div>
        </div>
        <div class="hd-right">
          <span class="hd-date">{{ todayLabel }}</span>
          <AccountMenu />
        </div>
      </el-header>

      <el-main class="main">
        <div class="page">
          <router-view />
        </div>
      </el-main>
    </el-container>
    <AgentDrawer area="admin" />
    <AgentLauncher />
  </el-container>
</template>
