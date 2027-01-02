<script setup lang="ts">
import { computed, markRaw } from 'vue'
import type { Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Calendar,
  Clock,
  Collection,
  DataAnalysis,
  Document,
  Message,
  Odometer,
  RefreshLeft,
  Tickets,
  User,
  Wallet,
} from '@element-plus/icons-vue'
import AppSwitcher from '@/components/AppSwitcher.vue'
import { useAuthStore } from '@/stores/auth'

interface MenuItem {
  label: string
  to: string
  icon: Component
}

interface MenuGroup {
  group: string
  items: MenuItem[]
}

/** 管理端菜单：首页 + 各功能分组 */
const ADMIN_GROUPS: MenuGroup[] = [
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

/** 工作台菜单：仅工作台视图入口（group 置空不渲染分组标题） */
const WORKBENCH_GROUPS: MenuGroup[] = [
  {
    group: '',
    items: [
      { label: '驾驶舱', to: '/workbench?view=cockpit', icon: markRaw(Odometer) },
      { label: '今日课程', to: '/workbench?view=today', icon: markRaw(Calendar) },
      { label: '月度概况', to: '/workbench?view=overview', icon: markRaw(DataAnalysis) },
      { label: '月度明细', to: '/workbench?view=detail-course', icon: markRaw(Tickets) },
      { label: '学生与课程', to: '/workbench?view=students', icon: markRaw(User) },
    ],
  },
]

const props = withDefaults(defineProps<{ scope?: 'admin' | 'workbench' }>(), { scope: 'admin' })

const visibleGroups = computed(() => (props.scope === 'workbench' ? WORKBENCH_GROUPS : ADMIN_GROUPS))

/** 工作台视图 → 菜单 index 映射：detail-* 都落在「月度明细」，missed 归入「今日课程」 */
const WORKBENCH_VIEW_INDEX: Record<string, string> = {
  cockpit: '/workbench?view=cockpit',
  today: '/workbench?view=today',
  missed: '/workbench?view=today',
  overview: '/workbench?view=overview',
  students: '/workbench?view=students',
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const activeIndex = computed(() => {
  if (route.path === '/workbench') {
    const view = typeof route.query.view === 'string' ? route.query.view : 'cockpit'
    if (view.startsWith('detail')) return '/workbench?view=detail-course'
    return WORKBENCH_VIEW_INDEX[view] ?? '/workbench?view=cockpit'
  }
  return route.path
})

/** 城市展示（FR-07）：city 为注册时自由文本，空/纯空白显示「未设置城市」 */
const cityLabel = computed(() => {
  const city = auth.teacher?.city?.trim() ?? ''
  return city || '未设置城市'
})

const onSelect = (index: string): void => {
  if (index === route.path || index === route.fullPath) return
  void router.push(index)
};
</script>

<template>
  <aside class="aside">
    <div class="brand">
      <div class="logo-sq m-glow">课</div>
      <div class="brand-name">课时管理</div>
    </div>
    <el-menu class="side-menu" :default-active="activeIndex" @select="onSelect">
      <template v-for="group in visibleGroups" :key="group.group">
        <li v-if="group.group" class="menu-group">{{ group.group }}</li>
        <el-menu-item v-for="item in group.items" :key="item.to" :index="item.to">
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </el-menu-item>
      </template>
    </el-menu>
    <div class="aside-foot">
      <span class="aside-foot-city">当前城市：{{ cityLabel }}</span>
      <AppSwitcher icon-only />
    </div>
  </aside>
</template>
