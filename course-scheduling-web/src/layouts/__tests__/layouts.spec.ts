import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import AdminLayout from '../AdminLayout.vue'
import WorkbenchLayout from '../WorkbenchLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { STORAGE_KEY } from '@/stores/theme'
import type { TeacherVO } from '@/types/teacher'

const Dummy = defineComponent({ name: 'Dummy', render: () => h('div', { class: 'dummy-view' }) })

const ElContainer = defineComponent({
  name: 'ElContainer',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-container' }, slots.default?.())
  },
})
const ElAside = defineComponent({
  name: 'ElAside',
  props: { width: String },
  setup(_, { slots }) {
    return () => h('aside', { class: 'el-aside' }, slots.default?.())
  },
})
const ElHeader = defineComponent({
  name: 'ElHeader',
  props: { height: String },
  setup(_, { slots }) {
    return () => h('header', { class: 'el-header' }, slots.default?.())
  },
})
const ElMain = defineComponent({
  name: 'ElMain',
  setup(_, { slots }) {
    return () => h('main', { class: 'el-main' }, slots.default?.())
  },
})
const ElMenu = defineComponent({
  name: 'ElMenu',
  props: { defaultActive: String },
  emits: ['select'],
  setup(_, { slots, emit }) {
    return () => h('nav', { class: 'el-menu', onClick: (e: MouseEvent) => {
      const target = (e.target as HTMLElement).closest('[data-index]') as HTMLElement | null
      if (target) emit('select', target.dataset.index)
    } }, slots.default?.())
  },
})
const ElMenuItem = defineComponent({
  name: 'ElMenuItem',
  props: { index: String },
  setup(props, { slots }) {
    return () => h('div', { class: 'el-menu-item', 'data-index': props.index }, slots.default?.())
  },
})
const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', {}, slots.default?.())
  },
})
const ElButton = defineComponent({
  name: 'ElButton',
  props: { link: Boolean, type: String },
  emits: ['click'],
  setup(_, { slots, emit }) {
    return () => h('button', { class: 'el-button', onClick: () => emit('click') }, slots.default?.())
  },
})
const AppSwitcher = defineComponent({
  name: 'AppSwitcher',
  props: { iconOnly: Boolean },
  setup(props) {
    return () =>
      props.iconOnly
        ? h('button', { class: 'app-switcher-icon', 'aria-label': '切换到管理后台' })
        : h('div', { class: 'app-switcher' })
  },
})
const ElDrawer = defineComponent({
  name: 'ElDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue'],
  setup(props, { slots }) {
    return () => (props.modelValue ? h('div', { class: 'el-drawer' }, slots.default?.()) : null)
  },
})
const ElBadge = defineComponent({
  name: 'ElBadge',
  props: { isDot: Boolean },
  setup(_, { slots }) {
    return () => h('span', { class: 'el-badge' }, slots.default?.())
  },
})

const sharedComponents = {
  ElContainer,
  ElAside,
  ElHeader,
  ElMain,
  ElMenu,
  ElMenuItem,
  ElIcon,
  ElButton,
  ElDrawer,
  ElBadge,
  AppSwitcher,
}

const teacher: TeacherVO = {
  id: 1,
  phone: '13800138000',
  name: '李老师',
  city: '北京',
  profileCompleted: true,
  lastLoginAt: null,
  createdAt: '2027-01-01 10:00:00',
}

function makeAdminRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/analytics', name: 'analytics', component: Dummy, meta: { title: '统计看板', desc: '按月份汇总' } },
      { path: '/admin/students', name: 'students', component: Dummy, meta: { title: '学生管理' } },
      { path: '/admin/bills', name: 'bills', component: Dummy, meta: { title: '收费单', desc: '每生每月一张' } },
    ],
  })
}

function makePinia(withTeacher = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  if (withTeacher) {
    const auth = useAuthStore()
    auth.token = 't-1'
    auth.teacher = teacher
  }
  return pinia
}

describe('layouts/AdminLayout', () => {
  it('渲染侧栏菜单分组、当前页标题、城市与日期，切换器固定在左下角菜单底部', async () => {
    const router = makeAdminRouter()
    await router.push('/admin/bills')
    await router.isReady()
    const pinia = makePinia()
    const wrapper = mount(AdminLayout, {
      global: {
        plugins: [router, pinia],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true },
      },
    })
    expect(wrapper.findAll('.menu-group').map((item) => item.text())).toEqual([
      '教务',
      '账务',
      '数据',
      '设置',
    ])
    expect(wrapper.findAll('.el-menu-item').map((item) => item.text())).toEqual([
      '首页',
      '学生管理',
      '停课与待复课',
      '排课管理',
      '课次管理',
      '时段模板',
      '收费单',
      '退费单',
      '操作记录',
      '学科管理',
      '开发者收件箱',
    ])
    expect(wrapper.find('.hd-title').text()).toBe('收费单')
    expect(wrapper.find('.hd-desc').exists()).toBe(false)
    expect(wrapper.find('.aside-foot').text()).toBe('当前城市：北京')
    expect(wrapper.find('.hd-date').text()).toMatch(/^\d{4}年\d{1,2}月\d{1,2}日 周[一二三四五六日]$/)
    expect(wrapper.findComponent(ElMenu).props('defaultActive')).toBe('/admin/bills')
    const switcher = wrapper.findComponent({ name: 'AppSwitcher' })
    expect(switcher.exists()).toBe(true)
    expect(switcher.props('iconOnly')).toBe(true)
    expect(wrapper.find('.aside-foot .app-switcher-icon').exists()).toBe(true)
    expect(wrapper.find('.aside-foot .app-switcher').exists()).toBe(false)
    expect(wrapper.find('.header .app-switcher').exists()).toBe(false)
    expect(wrapper.find('.header .app-switcher-icon').exists()).toBe(false)
  })

  it('教师城市为空时显示「未设置城市」', async () => {
    const router = makeAdminRouter()
    await router.push('/admin/students')
    await router.isReady()
    const pinia = makePinia()
    useAuthStore().teacher = { ...teacher, city: '' }
    const wrapper = mount(AdminLayout, {
      global: {
        plugins: [router, pinia],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true },
      },
    })
    expect(wrapper.find('.aside-foot').text()).toBe('当前城市：未设置城市')
  })

  it('教师城市为空白字符串时同样显示「未设置城市」（FR-07）', async () => {
    const router = makeAdminRouter()
    await router.push('/admin/students')
    await router.isReady()
    const pinia = makePinia()
    useAuthStore().teacher = { ...teacher, city: '   ' }
    const wrapper = mount(AdminLayout, {
      global: {
        plugins: [router, pinia],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true },
      },
    })
    expect(wrapper.find('.aside-foot').text()).toBe('当前城市：未设置城市')
  })

  it('侧栏主题切换按钮一键切换深浅主题并持久化', async () => {
    const router = makeAdminRouter()
    await router.push('/admin/analytics')
    await router.isReady()
    // store 建立时读取初始主题：先置 light，验证一键切深色
    localStorage.setItem(STORAGE_KEY, 'light')
    document.documentElement.classList.remove('dark')
    const pinia = makePinia()
    const wrapper = mount(AdminLayout, {
      global: {
        plugins: [router, pinia],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true },
      },
    })
    const toggle = wrapper.find('.aside-theme-toggle')
    expect(toggle.exists()).toBe(true)
    try {
      await toggle.trigger('click')
      expect(document.documentElement.classList.contains('dark')).toBe(true)
      expect(localStorage.getItem(STORAGE_KEY)).toBe('dark')
      await toggle.trigger('click')
      expect(document.documentElement.classList.contains('dark')).toBe(false)
      expect(localStorage.getItem(STORAGE_KEY)).toBe('light')
    } finally {
      localStorage.removeItem(STORAGE_KEY)
      document.documentElement.classList.remove('dark')
    }
  })

  it('菜单选择跳转其他路由，点击当前路由不重复 push', async () => {
    const router = makeAdminRouter()
    await router.push('/admin/bills')
    await router.isReady()
    const pinia = makePinia()
    const wrapper = mount(AdminLayout, {
      global: {
        plugins: [router, pinia],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true },
      },
    })
    const pushSpy = vi.spyOn(router, 'push')
    const menu = wrapper.findComponent(ElMenu)

    menu.vm.$emit('select', '/admin/bills')
    await flushPromises()
    expect(pushSpy).not.toHaveBeenCalled()

    menu.vm.$emit('select', '/admin/students')
    await flushPromises()
    expect(pushSpy).toHaveBeenCalledWith('/admin/students')
    expect(router.currentRoute.value.path).toBe('/admin/students')
  })
})

describe('layouts/WorkbenchLayout', () => {
  function makeWorkbenchRouter(meta?: Record<string, unknown>) {
    return createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/workbench', name: 'wb', component: Dummy, meta },
        { path: '/admin/analytics', name: 'analytics', component: Dummy },
      ],
    })
  }

  it('顶栏标题由工作台视图决定：默认驾驶舱，左侧五入口可切换且不依赖路由 meta.title', async () => {
    const router = makeWorkbenchRouter({ title: '今日工作台' })
    await router.push('/workbench')
    await router.isReady()
    const wrapper = mount(WorkbenchLayout, {
      global: {
        plugins: [router, makePinia()],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true, AgentLauncher: true, AgentDrawer: true },
      },
    })
    expect(wrapper.find('.wbv-topbar-title').text()).toBe('驾驶舱')
    expect(wrapper.find('.wbv-brand').text()).toContain('课时管理')
    expect(wrapper.findAll('.wbv-nav .wbv-nav-item').map((item) => item.text())).toEqual([
      '驾驶舱',
      '今日课程',
      '月度概况',
      '月度明细',
      '学生与课程',
    ])
    expect(wrapper.find('.wbv-nav .wbv-nav-item.active').text()).toBe('驾驶舱')

    await wrapper.findAll('.wbv-nav .wbv-nav-item')[1].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.view).toBe('today')
    expect(wrapper.find('.wbv-topbar-title').text()).toBe('今日课程')
    expect(wrapper.find('.wbv-nav .wbv-nav-item.active').text()).toBe('今日课程')

    await wrapper.findAll('.wbv-nav .wbv-nav-item')[2].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.view).toBe('overview')
    expect(wrapper.find('.wbv-topbar-title').text()).toBe('月度概况')
    expect(wrapper.find('.wbv-nav .wbv-nav-item.active').text()).toBe('月度概况')
  })

  it('工作区切换器只保留在左下身份区且为 icon-only，顶栏不再放旧切换器或跳链', async () => {
    const router = makeWorkbenchRouter({ title: '今日工作台' })
    await router.push('/workbench?view=today')
    await router.isReady()
    const wrapper = mount(WorkbenchLayout, {
      global: {
        plugins: [router, makePinia()],
        components: sharedComponents,
        stubs: { AccountMenu: true, RouterView: true, AgentLauncher: true, AgentDrawer: true },
      },
    })
    const switcher = wrapper.findComponent({ name: 'AppSwitcher' })
    expect(switcher.exists()).toBe(true)
    expect(switcher.props('iconOnly')).toBe(true)
    expect(wrapper.find('.wbv-account .app-switcher-icon').exists()).toBe(true)
    expect(wrapper.find('.wbv-account .app-switcher').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar .app-switcher').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar .app-switcher-icon').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar').text()).toBe('今日课程')
  })
})
