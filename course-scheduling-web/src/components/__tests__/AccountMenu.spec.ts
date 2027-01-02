import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
const authApi = vi.hoisted(() => ({
  logout: vi.fn().mockResolvedValue(null),
}))
vi.mock('@/api/auth', async () => {
  const actual = await vi.importActual<typeof import('@/api/auth')>('@/api/auth')
  return { ...actual, logout: authApi.logout }
})

import AccountMenu from '../AccountMenu.vue'
import { useAuthStore } from '@/stores/auth'
import type { TeacherVO } from '@/types/teacher'

const ElDropdown = defineComponent({
  name: 'ElDropdown',
  emits: ['command'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-dropdown' }, [slots.default?.(), slots.dropdown?.()])
  },
})
const ElDropdownMenu = defineComponent({
  name: 'ElDropdownMenu',
  setup(_, { slots }) {
    return () => h('ul', { class: 'el-dropdown-menu' }, slots.default?.())
  },
})
const ElDropdownItem = defineComponent({
  name: 'ElDropdownItem',
  props: { command: { type: [String, Number, Object], default: '' }, divided: Boolean },
  setup(props, { slots }) {
    return () =>
      h('li', { class: 'el-dropdown-item', 'data-command': String(props.command) }, slots.default?.())
  },
})
const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon' }, slots.default?.())
  },
})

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

let wrapper: VueWrapper | null = null

beforeEach(() => {
  localStorage.clear()
  document.documentElement.classList.remove('dark')
  setActivePinia(createPinia())
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  localStorage.clear()
  document.documentElement.classList.remove('dark')
})

const mountMenu = async () => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/analytics', name: 'analytics', component: { render: () => h('div') } },
      { path: '/login', name: 'login', component: { render: () => h('div') } },
    ],
  })
  await router.push('/admin/analytics')
  await router.isReady()
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.token = 't-1'
  auth.teacher = teacher
  wrapper = mount(AccountMenu, {
    global: {
      plugins: [pinia, router],
      components: { ElDropdown, ElDropdownMenu, ElDropdownItem, ElIcon },
      stubs: {
        ChangePasswordDialog: true,
        DeleteAccountDialog: true,
        FeedbackDialog: true,
        RoleAvatar: true,
      },
    },
  })
  return { view: wrapper, router, auth }
};

describe('components/AccountMenu 账户菜单', () => {
  it('主题/反馈/「新手指引」均不在下拉中（反馈入口在顶栏 TopbarActions，新手指引已移至管理端首页），菜单项顺序为 密码/退出/注销，退出前有分隔线', async () => {
    const { view } = await mountMenu()
    const items = view.findAll('.el-dropdown-item')
    expect(items.map((item) => item.attributes('data-command'))).toEqual([
      'pwd',
      'logout',
      'delete',
    ])
    expect(items.map((item) => item.text())).toEqual([
      '修改密码',
      '退出登录',
      '注销账号',
    ])
    const dropdownItems = view.findAllComponents({ name: 'ElDropdownItem' })
    expect(dropdownItems.find((item) => item.props('command') === 'theme')).toBeUndefined()
    expect(dropdownItems.find((item) => item.props('command') === 'feedback')).toBeUndefined()
    expect(dropdownItems.find((item) => item.props('command') === 'guide')).toBeUndefined()
    expect(dropdownItems.find((item) => item.props('command') === 'logout')?.props('divided')).toBe(true)
  })

  it('退出登录确认后清空登录态并跳转登录页', async () => {
    const ElMessageBox = vi.hoisted(() => ({
      confirm: vi.fn().mockResolvedValue(undefined),
      info: vi.fn(),
    }))
    vi.mock('element-plus', async () => {
      const actual = await vi.importActual<typeof import('element-plus')>('element-plus')
      return { ...actual, ElMessageBox }
    })
    const { view, router, auth } = await mountMenu()
    const replaceSpy = vi.spyOn(router, 'replace')

    view.findComponent(ElDropdown).vm.$emit('command', 'logout')
    await flushPromises()

    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(authApi.logout).toHaveBeenCalledTimes(1)
    expect(replaceSpy).toHaveBeenCalledWith({ name: 'login' })
    expect(auth.token).toBe('')
    expect(auth.teacher).toBeNull()
  })
})
