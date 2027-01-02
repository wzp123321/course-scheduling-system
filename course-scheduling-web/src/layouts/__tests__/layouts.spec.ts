import { beforeEach, describe, expect, it, vi } from 'vitest'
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
  adminChecklistDismissedAt: null,
  workbenchGuideSeenAt: null,
  miniappGuideSeenAt: null,
}

const makeAdminRouter = () => {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/analytics', name: 'analytics', component: Dummy, meta: { title: '统计看板', desc: '按月份汇总' } },
      { path: '/admin/students', name: 'students', component: Dummy, meta: { title: '学生管理' } },
      { path: '/admin/bills', name: 'bills', component: Dummy, meta: { title: '收费单', desc: '每生每月一张' } },
    ],
  })
};

const makePinia = (withTeacher = true) => {
  const pinia = createPinia()
  setActivePinia(pinia)
  if (withTeacher) {
    const auth = useAuthStore()
    auth.token = 't-1'
    auth.teacher = teacher
  }
  return pinia
};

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
        stubs: { AccountMenu: true, RouterView: true, FeedbackDialog: true },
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
    // 顶栏：左侧日期，右侧主题/反馈按钮 + 用户菜单，不展示菜单标题
    expect(wrapper.find('.hd-title').exists()).toBe(false)
    expect(wrapper.find('.hd-date').text()).toMatch(/^\d{4}年\d{1,2}月\d{1,2}日 周[一二三四五六日]$/)
    expect(wrapper.find('.hd-left .hd-date').exists()).toBe(true)
    expect(wrapper.find('.hd-right .topbar-theme-btn').exists()).toBe(true)
    expect(wrapper.find('.hd-right .topbar-feedback-btn').exists()).toBe(true)
    expect(wrapper.find('.hd-right account-menu-stub').exists()).toBe(true)
    expect(wrapper.find('.aside-foot').text()).toBe('当前城市：北京')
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
        stubs: { AccountMenu: true, RouterView: true, FeedbackDialog: true },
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
        stubs: { AccountMenu: true, RouterView: true, FeedbackDialog: true },
      },
    })
    expect(wrapper.find('.aside-foot').text()).toBe('当前城市：未设置城市')
  })

  it('顶栏主题切换按钮一键切换深浅主题并持久化', async () => {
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
        stubs: { AccountMenu: true, RouterView: true, FeedbackDialog: true },
      },
    })
    const toggle = wrapper.find('.topbar-theme-btn')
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
        stubs: { AccountMenu: true, RouterView: true, FeedbackDialog: true },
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
  beforeEach(() => {
    sessionStorage.clear()
  })

  const makeWorkbenchRouter = (meta?: Record<string, unknown>) => {
    return createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/workbench', name: 'wb', component: Dummy, meta },
        { path: '/admin/analytics', name: 'analytics', component: Dummy },
      ],
    })
  };

  it('工作台侧栏只含工作台菜单，顶栏左日期右侧按钮组，菜单选中态跟随视图', async () => {
    const router = makeWorkbenchRouter({ title: '今日工作台' })
    await router.push('/workbench')
    await router.isReady()
    const wrapper = mount(WorkbenchLayout, {
      global: {
        plugins: [router, makePinia()],
        components: sharedComponents,
        stubs: {
          AccountMenu: true,
          RouterView: true,
          FeedbackDialog: true,
          AgentLauncher: true,
          AgentDrawer: true,
          WorkbenchGuideDialog: true,
        },
      },
    })
    // 侧栏互不可见对方菜单：无首页/管理端项，也无分组标题
    const items = wrapper.findAll('.el-menu-item')
    expect(items.map((item) => item.text())).toEqual([
      '驾驶舱',
      '今日课程',
      '月度概况',
      '月度明细',
      '学生与课程',
    ])
    expect(wrapper.findAll('.menu-group').length).toBe(0)
    expect(wrapper.findComponent(ElMenu).props('defaultActive')).toBe('/workbench?view=cockpit')

    // 顶栏：左侧日期，右侧主题/反馈按钮 + 用户菜单，无菜单标题
    expect(wrapper.find('.wbv-topbar-title').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar-date').text()).toMatch(/^\d{4}年\d{1,2}月\d{1,2}日 周[一二三四五六日]$/)
    expect(wrapper.find('.wbv-topbar-right .topbar-theme-btn').exists()).toBe(true)
    expect(wrapper.find('.wbv-topbar-right .topbar-feedback-btn').exists()).toBe(true)
    expect(wrapper.find('.wbv-topbar-right account-menu-stub').exists()).toBe(true)

    await items[1].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.view).toBe('today')
    expect(wrapper.findComponent(ElMenu).props('defaultActive')).toBe('/workbench?view=today')

    await items[2].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.view).toBe('overview')
    expect(wrapper.findComponent(ElMenu).props('defaultActive')).toBe('/workbench?view=overview')
  })

  it('工作区切换器固定在侧栏底部且为 icon-only，账号入口在顶栏右侧', async () => {
    const router = makeWorkbenchRouter({ title: '今日工作台' })
    await router.push('/workbench?view=today')
    await router.isReady()
    const wrapper = mount(WorkbenchLayout, {
      global: {
        plugins: [router, makePinia()],
        components: sharedComponents,
        stubs: {
          AccountMenu: true,
          RouterView: true,
          FeedbackDialog: true,
          AgentLauncher: true,
          AgentDrawer: true,
          WorkbenchGuideDialog: true,
        },
      },
    })
    const switcher = wrapper.findComponent({ name: 'AppSwitcher' })
    expect(switcher.exists()).toBe(true)
    expect(switcher.props('iconOnly')).toBe(true)
    expect(wrapper.find('.aside-foot .app-switcher-icon').exists()).toBe(true)
    expect(wrapper.find('.aside-foot .app-switcher').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar .app-switcher').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar .app-switcher-icon').exists()).toBe(false)
    expect(wrapper.find('.wbv-topbar account-menu-stub').exists()).toBe(true)
  })

  const guideStubs = {
    AccountMenu: true,
    RouterView: true,
    FeedbackDialog: true,
    AgentLauncher: true,
    AgentDrawer: true,
    WorkbenchGuideDialog: true,
  }

  const mountWorkbench = async (overrides: Partial<TeacherVO> = {}) => {
    const router = makeWorkbenchRouter()
    await router.push('/workbench')
    await router.isReady()
    const pinia = makePinia()
    if (Object.keys(overrides).length) {
      useAuthStore().teacher = { ...teacher, ...overrides }
    }
    return mount(WorkbenchLayout, {
      global: { plugins: [router, pinia], components: sharedComponents, stubs: guideStubs },
    })
  };

  it('首次指引：画像已完善且 workbenchGuideSeenAt 为空时弹出，同一会话再次进入不再弹', async () => {
    const first = await mountWorkbench()
    const dialog = first.findComponent({ name: 'WorkbenchGuideDialog' })
    expect(dialog.exists()).toBe(true)
    expect(dialog.props('modelValue')).toBe(true)
    first.unmount()

    const second = await mountWorkbench()
    expect(second.findComponent({ name: 'WorkbenchGuideDialog' }).props('modelValue')).toBe(false)
    second.unmount()
  })

  it('已读指引（workbenchGuideSeenAt 非空）不弹', async () => {
    const wrapper = await mountWorkbench({ workbenchGuideSeenAt: '2027-01-02 09:00:00' })
    expect(wrapper.findComponent({ name: 'WorkbenchGuideDialog' }).props('modelValue')).toBe(false)
    wrapper.unmount()
  })

  it('画像未完成时不弹工作台指引（由画像引导优先）', async () => {
    const wrapper = await mountWorkbench({ profileCompleted: false })
    expect(wrapper.findComponent({ name: 'WorkbenchGuideDialog' }).props('modelValue')).toBe(false)
    wrapper.unmount()
  })
})
