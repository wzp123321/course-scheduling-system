import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import OnboardingChecklist from '../OnboardingChecklist.vue'
import { useAuthStore } from '@/stores/auth'
import type { OnboardingStatusVO, TeacherVO } from '@/types/teacher'

const authApi = vi.hoisted(() => ({
  getMe: vi.fn(),
  login: vi.fn(),
  register: vi.fn(),
  updateProfile: vi.fn(),
  ackGuide: vi.fn(),
  getOnboardingStatus: vi.fn(),
}))
vi.mock('@/api/auth', () => authApi)

const ElMessage = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn() }))
vi.mock('element-plus', async () => {
  const actual = await vi.importActual<typeof import('element-plus')>('element-plus')
  return { ...actual, ElMessage }
})

const ElButton = defineComponent({
  name: 'ElButton',
  props: { link: Boolean, type: String, loading: Boolean },
  emits: ['click'],
  setup(_, { slots, emit }) {
    return () => h('button', { class: 'el-button', onClick: () => emit('click') }, slots.default?.())
  },
})
const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon' }, slots.default?.())
  },
})

const Dummy = defineComponent({ name: 'Dummy', render: () => h('div') })

const EMPTY: OnboardingStatusVO = {
  hasStudent: false,
  hasLesson: false,
  hasCompletedLesson: false,
  hasPaidBill: false,
}
const ALL_DONE: OnboardingStatusVO = {
  hasStudent: true,
  hasLesson: true,
  hasCompletedLesson: true,
  hasPaidBill: true,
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

let wrapper: VueWrapper | null = null

beforeEach(() => {
  localStorage.clear()
  setActivePinia(createPinia())
  for (const fn of Object.values(authApi)) fn.mockReset()
  ElMessage.success.mockReset()
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  localStorage.clear()
})

const mountChecklist = async (
  status: OnboardingStatusVO | null,
  teacherOverrides: Partial<TeacherVO> = {},
) => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/analytics', component: Dummy },
      { path: '/admin/students', component: Dummy },
      { path: '/admin/schedule', component: Dummy },
      { path: '/admin/bills', component: Dummy },
      { path: '/workbench', component: Dummy },
    ],
  })
  await router.push('/admin/analytics')
  await router.isReady()
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.token = 't-1'
  auth.teacher = { ...teacher, ...teacherOverrides }
  wrapper = mount(OnboardingChecklist, {
    props: { status },
    global: {
      plugins: [pinia, router],
      components: { ElButton, ElIcon },
    },
  })
  return { view: wrapper, router, auth }
};

describe('components/OnboardingChecklist 管理端首页上手清单', () => {
  it('四项全未完成：展示 4 项清单、序号与直达按钮，默认不隐藏', async () => {
    const { view } = await mountChecklist(EMPTY)
    expect(view.find('.onboarding-checklist').exists()).toBe(true)
    expect(view.findAll('.onboarding-item')).toHaveLength(4)
    expect(view.findAll('.onboarding-title').map((el) => el.text())).toEqual([
      '添加第一个学生',
      '排第一周课',
      '标记一节完成',
      '完成一笔收款',
    ])
    expect(view.findAll('.onboarding-item[data-done="true"]')).toHaveLength(0)
    expect(view.findAll('.onboarding-action')).toHaveLength(4)
    expect(view.findAll('.onboarding-mark').map((el) => el.text())).toEqual(['1', '2', '3', '4'])
    expect(view.find('.onboarding-head .panel-title').text()).toBe('新手指引')
    const notes = view.findAll('.guide-notes li').map((el) => el.text())
    expect(notes).toHaveLength(3)
    expect(notes[0]).toContain('左侧视图')
    expect(notes[1]).toContain('切换到管理后台')
    expect(notes[2]).toContain('教师助手')
  })

  it('已完成项打勾并弱化，但仍保留直达按钮可点', async () => {
    const { view } = await mountChecklist({ ...EMPTY, hasStudent: true, hasCompletedLesson: true })
    const doneItems = view.findAll('.onboarding-item[data-done="true"]')
    expect(doneItems).toHaveLength(2)
    expect(doneItems.map((item) => item.attributes('data-step'))).toEqual(['student', 'completed'])
    const first = view.find('.onboarding-item[data-step="student"]')
    expect(first.classes()).toContain('is-done')
    expect(first.find('.onboarding-mark .el-icon').exists()).toBe(true)
    expect(first.find('.onboarding-action').exists()).toBe(true)
    const second = view.find('.onboarding-item[data-step="lesson"]')
    expect(second.classes()).not.toContain('is-done')
    expect(second.find('.onboarding-mark .el-icon').exists()).toBe(false)
  })

  it('四项全部完成仍展示卡片：4 项全部打勾，副标题改为已完成提示', async () => {
    const { view } = await mountChecklist(ALL_DONE)
    expect(view.find('.onboarding-checklist').exists()).toBe(true)
    expect(view.findAll('.onboarding-item[data-done="true"]')).toHaveLength(4)
    expect(view.find('.onboarding-head .panel-sub').text()).toContain('4 步都已完成')
  })

  it('状态接口失败或未返回（status 为 null）仍展示卡片，4 项按未完成渲染', async () => {
    const { view } = await mountChecklist(null)
    expect(view.find('.onboarding-checklist').exists()).toBe(true)
    expect(view.findAll('.onboarding-item')).toHaveLength(4)
    expect(view.findAll('.onboarding-item[data-done="true"]')).toHaveLength(0)
    expect(view.findAll('.onboarding-action')).toHaveLength(4)
  })

  it('画像未完成或清单已关闭（adminChecklistDismissedAt 非空）时不渲染', async () => {
    const first = await mountChecklist(EMPTY, { profileCompleted: false })
    expect(first.view.find('.onboarding-checklist').exists()).toBe(false)
    wrapper?.unmount()

    const second = await mountChecklist(EMPTY, { adminChecklistDismissedAt: '2027-01-02 09:00:00' })
    expect(second.view.find('.onboarding-checklist').exists()).toBe(false)
  })

  it('「不再显示」调 ackGuide(ADMIN_CHECKLIST) 成功后隐藏并提示已关闭', async () => {
    const { view, auth } = await mountChecklist(EMPTY)
    authApi.ackGuide.mockResolvedValue({ ...teacher, adminChecklistDismissedAt: '2027-01-02 09:00:00' })

    await view.find('.onboarding-dismiss').trigger('click')
    await flushPromises()

    expect(authApi.ackGuide).toHaveBeenCalledWith('ADMIN_CHECKLIST')
    expect(auth.teacher?.adminChecklistDismissedAt).toBe('2027-01-02 09:00:00')
    expect(view.find('.onboarding-checklist').exists()).toBe(false)
    expect(ElMessage.success).toHaveBeenCalledTimes(1)
    expect(String(ElMessage.success.mock.calls[0][0])).toBe('已关闭新手指引，不再展示')
  })

  it('「不再显示」ack 失败时清单保留且不提示成功', async () => {
    const { view, auth } = await mountChecklist(EMPTY)
    authApi.ackGuide.mockRejectedValue(new Error('network'))

    await view.find('.onboarding-dismiss').trigger('click')
    await flushPromises()

    expect(authApi.ackGuide).toHaveBeenCalledWith('ADMIN_CHECKLIST')
    expect(auth.teacher?.adminChecklistDismissedAt).toBeNull()
    expect(view.find('.onboarding-checklist').exists()).toBe(true)
    expect(ElMessage.success).not.toHaveBeenCalled()
  })

  it('直达按钮跳转对应路由：学生管理 / 排课管理 / 工作台今日课程 / 收费单', async () => {
    const { view, router } = await mountChecklist(EMPTY)
    const buttons = view.findAll('.onboarding-action')

    await buttons[0].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/admin/students')

    await buttons[1].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/admin/schedule')

    await buttons[2].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/workbench')
    expect(router.currentRoute.value.query.view).toBe('today')

    await buttons[3].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/admin/bills')
  })
})
