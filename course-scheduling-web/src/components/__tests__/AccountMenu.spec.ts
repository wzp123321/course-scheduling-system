import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import AccountMenu from '../AccountMenu.vue'
import { useAuthStore } from '@/stores/auth'
import { STORAGE_KEY, useThemeStore } from '@/stores/theme'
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

async function mountMenu() {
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
}

function themeLabel(view: VueWrapper): string {
  return view.find('[data-command="theme"]').text()
}

describe('components/AccountMenu 深浅主题切换入口', () => {
  it('保留既有菜单项顺序与结构，只新增主题切换项，浅色下文案为「切换到深色」', async () => {
    const { view } = await mountMenu()
    const items = view.findAll('.el-dropdown-item')
    expect(items.map((item) => item.attributes('data-command'))).toEqual([
      'feedback',
      'pwd',
      'theme',
      'logout',
      'delete',
    ])
    expect(items.map((item) => item.text())).toEqual([
      '使用反馈',
      '修改密码',
      '切换到深色',
      '退出登录',
      '注销账号',
    ])
    const dropdownItems = view.findAllComponents({ name: 'ElDropdownItem' })
    const themeItem = dropdownItems.find((item) => item.props('command') === 'theme')
    const logoutItem = dropdownItems.find((item) => item.props('command') === 'logout')
    expect(themeItem?.exists()).toBe(true)
    expect(themeItem?.props('divided')).toBe(false)
    expect(logoutItem?.props('divided')).toBe(true)
  })

  it('选择主题项切换为深色并持久化，不跳转路由、不清空登录态与页面数据', async () => {
    const { view, router, auth } = await mountMenu()
    const themeStore = useThemeStore()
    const replaceSpy = vi.spyOn(router, 'replace')
    const beforeRoute = router.currentRoute.value.fullPath
    const beforeToken = auth.token
    const beforeTeacher = auth.teacher

    view.findComponent(ElDropdown).vm.$emit('command', 'theme')
    await nextTick()
    await flushPromises()

    expect(themeStore.theme).toBe('dark')
    expect(localStorage.getItem(STORAGE_KEY)).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)
    expect(themeLabel(view)).toBe('切换到浅色')
    expect(router.currentRoute.value.fullPath).toBe(beforeRoute)
    expect(replaceSpy).not.toHaveBeenCalled()
    expect(auth.token).toBe(beforeToken)
    expect(auth.teacher).toBe(beforeTeacher)
    expect(auth.displayName).toBe('李老师')
  })

  it('深色主题下文案为「切换到浅色」，再次选择切回浅色并清除 html.dark', async () => {
    localStorage.setItem(STORAGE_KEY, 'dark')
    const { view } = await mountMenu()
    const themeStore = useThemeStore()
    expect(themeStore.theme).toBe('dark')
    expect(themeLabel(view)).toBe('切换到浅色')

    view.findComponent(ElDropdown).vm.$emit('command', 'theme')
    await nextTick()
    await flushPromises()

    expect(themeStore.theme).toBe('light')
    expect(localStorage.getItem(STORAGE_KEY)).toBe('light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)
    expect(themeLabel(view)).toBe('切换到深色')
  })
})
