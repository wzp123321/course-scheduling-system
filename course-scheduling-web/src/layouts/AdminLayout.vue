<script setup lang="ts">
import { computed, markRaw } from 'vue'
import type { Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Calendar,
  Clock,
  Collection,
  DataAnalysis,
  Odometer,
  RefreshLeft,
  Tickets,
  User,
  Wallet,
} from '@element-plus/icons-vue'
import AccountMenu from '@/components/AccountMenu.vue'
import { useAuthStore } from '@/stores/auth'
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

/** 侧栏菜单分组（对齐原型：工作台 / 教务 / 账务 / 数据 / 设置） */
const MENU_GROUPS: MenuGroup[] = [
  {
    group: '工作台',
    items: [{ label: '今日工作台', to: '/workbench', icon: markRaw(Odometer) }],
  },
  {
    group: '教务',
    items: [
      { label: '学生管理', to: '/admin/students', icon: markRaw(User) },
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
    items: [{ label: '统计看板', to: '/admin/analytics', icon: markRaw(DataAnalysis) }],
  },
  {
    group: '设置',
    items: [{ label: '学科管理', to: '/admin/subjects', icon: markRaw(Collection) }],
  },
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const todayLabel = todayCnLabel()
const activeMenu = computed(() => route.path)
const pageTitle = computed(() => route.meta.title ?? '')
const pageDesc = computed(() => route.meta.desc ?? '')

function onSelect(index: string): void {
  if (index !== route.path) void router.push(index)
}
</script>

<template>
  <el-container class="shell">
    <el-aside class="aside" width="208px">
      <div class="brand">
        <div class="logo-sq">课</div>
        <div>
          <div class="brand-name">课时管理</div>
          <div class="brand-sub">独立教师工作台</div>
        </div>
      </div>
      <el-menu class="side-menu" :default-active="activeMenu" @select="onSelect">
        <template v-for="group in MENU_GROUPS" :key="group.group">
          <li class="menu-group">{{ group.group }}</li>
          <el-menu-item v-for="item in group.items" :key="item.to" :index="item.to">
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.label }}</span>
          </el-menu-item>
        </template>
      </el-menu>
      <div class="aside-foot">当前城市：{{ auth.teacher?.city || '未填写' }}</div>
    </el-aside>

    <el-container direction="vertical" style="min-width: 0">
      <el-header class="header" height="52px">
        <div class="hd-left">
          <div class="hd-title">{{ pageTitle }}</div>
          <div class="hd-desc">{{ pageDesc }}</div>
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
  </el-container>
</template>
