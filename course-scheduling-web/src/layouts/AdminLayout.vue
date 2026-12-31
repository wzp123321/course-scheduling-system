<script setup lang="ts">
import { computed, markRaw, onBeforeUnmount, onMounted } from 'vue'
import type { Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Calendar,
  Clock,
  Collection,
  DataAnalysis,
  Document,
  Message,
  Moon,
  RefreshLeft,
  Sunny,
  Tickets,
  User,
  Wallet,
} from '@element-plus/icons-vue'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSwitcher from '@/components/AppSwitcher.vue'
import AgentLauncher from '@/components/agent/AgentLauncher.vue'
import AgentDrawer from '@/components/agent/AgentDrawer.vue'
import { useAuthStore } from '@/stores/auth'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { useThemeStore } from '@/stores/theme'
import { todayCnLabel } from '@/utils/date'

interface MenuItem {
  label: string
  to: string
  icon: Component
}

interface MenuGroup {
  group: string
  items: MenuItem[]
}

/** 侧栏菜单分组（工作台与管理后台由侧栏底部切换器统一切换）；group 为空的组不渲染组标题 */
const MENU_GROUPS: MenuGroup[] = [
  {
    group: '',
    items: [{ label: '首页', to: '/admin/analytics', icon: markRaw(DataAnalysis) }],
  },
  {
    group: '教务',
    items: [
      { label: '学生管理', to: '/admin/students', icon: markRaw(User) },
      { label: '停课与待复课', to: '/admin/paused', icon: markRaw(Clock) },
      { label: '排课管理', to: '/admin/schedule', icon: markRaw(Calendar) },
      { label: '课次管理', to: '/admin/lessons', icon: markRaw(Tickets) },
      { label: '时段模板', to: '/admin/slots', icon: markRaw(Clock) },
    ],
  },
  {
    group: '账务',
    items: [
      { label: '收费单', to: '/admin/bills', icon: markRaw(Wallet) },
      { label: '退费单', to: '/admin/refunds', icon: markRaw(RefreshLeft) },
    ],
  },
  {
    group: '数据',
    items: [{ label: '操作记录', to: '/admin/operation-logs', icon: markRaw(Document) }],
  },
  {
    group: '设置',
    items: [
      { label: '学科管理', to: '/admin/subjects', icon: markRaw(Collection) },
      { label: '开发者收件箱', to: '/admin/feedback-inbox', icon: markRaw(Message) },
    ],
  },
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const agent = useAgentStore()
const agentContext = useAgentContextStore()
const themeStore = useThemeStore()

const todayLabel = todayCnLabel()
const activeMenu = computed(() => route.path)
const pageTitle = computed(() => route.meta.title ?? '')

/** 城市展示（FR-07）：city 为注册时自由文本，空/纯空白显示「未设置城市」，不显示原始编码占位 */
const cityLabel = computed(() => {
  const city = auth.teacher?.city?.trim() ?? ''
  return city || '未设置城市'
})

function onSelect(index: string): void {
  if (index !== route.path) void router.push(index)
}

onMounted(() => agent.enterArea('admin'))
onBeforeUnmount(() => {
  agent.leaveArea('admin')
  agentContext.clearAll()
})
</script>

<template>
  <el-container class="shell">
    <el-aside class="aside" width="208px">
        <div class="brand">
          <div class="logo-sq m-glow">课</div>
          <div class="brand-name">课时管理</div>
        </div>
      <el-menu class="side-menu" :default-active="activeMenu" @select="onSelect">
        <template v-for="group in MENU_GROUPS" :key="group.group">
          <li v-if="group.group" class="menu-group">{{ group.group }}</li>
          <el-menu-item v-for="item in group.items" :key="item.to" :index="item.to">
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.label }}</span>
          </el-menu-item>
        </template>
      </el-menu>
      <div class="aside-foot">
        <span class="aside-foot-city">当前城市：{{ cityLabel }}</span>
        <button
          type="button"
          class="aside-theme-toggle"
          :aria-label="themeStore.theme === 'dark' ? '切换到浅色主题' : '切换到深色主题'"
          :title="themeStore.theme === 'dark' ? '切换到浅色主题' : '切换到深色主题'"
          @click="themeStore.toggle()"
        >
          <el-icon :size="15"><Sunny v-if="themeStore.theme === 'dark'" /><Moon v-else /></el-icon>
        </button>
        <AppSwitcher icon-only />
      </div>
    </el-aside>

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
