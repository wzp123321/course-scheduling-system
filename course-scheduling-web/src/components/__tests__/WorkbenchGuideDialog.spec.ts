import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import WorkbenchGuideDialog from '../WorkbenchGuideDialog.vue'
import { useAuthStore } from '@/stores/auth'
import type { TeacherVO } from '@/types/teacher'

const authApi = vi.hoisted(() => ({
  ackGuide: vi.fn(),
  getMe: vi.fn(),
  login: vi.fn(),
  register: vi.fn(),
  updateProfile: vi.fn(),
  getOnboardingStatus: vi.fn(),
}))
vi.mock('@/api/auth', () => authApi)

const ElDialog = defineComponent({
  name: 'ElDialog',
  props: { modelValue: Boolean, title: String, width: String },
  emits: ['update:modelValue'],
  setup(props, { slots, emit }) {
    return () =>
      props.modelValue
        ? h('div', { class: 'el-dialog' }, [
            h('div', { class: 'el-dialog__title' }, props.title),
            h('button', { class: 'el-dialog__close', onClick: () => emit('update:modelValue', false) }),
            h('div', { class: 'el-dialog__body' }, slots.default?.()),
            h('div', { class: 'el-dialog__footer' }, slots.footer?.()),
          ])
        : null
  },
})
const ElButton = defineComponent({
  name: 'ElButton',
  props: { type: String },
  emits: ['click'],
  setup(_, { slots, emit }) {
    return () => h('button', { class: 'el-button', onClick: () => emit('click') }, slots.default?.())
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

beforeEach(() => {
  localStorage.clear()
  setActivePinia(createPinia())
  for (const fn of Object.values(authApi)) fn.mockReset()
})

const mountDialog = () => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.token = 't-1'
  auth.teacher = { ...teacher }
  const wrapper = mount(WorkbenchGuideDialog, {
    props: {
      modelValue: true,
      'onUpdate:modelValue': async (value: boolean) => {
        await wrapper.setProps({ modelValue: value })
      },
    },
    global: {
      plugins: [pinia],
      components: { ElDialog, ElButton },
    },
  })
  return { wrapper, auth }
};

describe('components/WorkbenchGuideDialog 工作台首次指引', () => {
  it('展示工作台三条说明与「知道了」按钮', () => {
    const { wrapper } = mountDialog()
    expect(wrapper.find('.el-dialog__title').text()).toBe('工作台使用指引')
    expect(wrapper.findAll('.workbench-guide-notes li')).toHaveLength(3)
    const text = wrapper.text()
    expect(text).toContain('左侧视图')
    expect(text).toContain('管理后台')
    expect(text).toContain('教师助手')
    expect(text).toContain('知道了')
  })

  it('点击「知道了」关闭并调 ackGuide(WORKBENCH) 写回教师信息', async () => {
    authApi.ackGuide.mockResolvedValue({ ...teacher, workbenchGuideSeenAt: '2027-01-02 09:00:00' })
    const { wrapper, auth } = mountDialog()

    await wrapper.find('.el-dialog__footer .el-button').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    expect(wrapper.find('.el-dialog').exists()).toBe(false)
    expect(authApi.ackGuide).toHaveBeenCalledTimes(1)
    expect(authApi.ackGuide).toHaveBeenCalledWith('WORKBENCH')
    expect(auth.teacher?.workbenchGuideSeenAt).toBe('2027-01-02 09:00:00')
  })

  it('右上角关闭同样调 ackGuide(WORKBENCH)，且只调一次', async () => {
    authApi.ackGuide.mockResolvedValue({ ...teacher, workbenchGuideSeenAt: '2027-01-02 09:00:00' })
    const { wrapper } = mountDialog()

    await wrapper.find('.el-dialog__close').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    expect(authApi.ackGuide).toHaveBeenCalledTimes(1)
    expect(authApi.ackGuide).toHaveBeenCalledWith('WORKBENCH')
  })

  it('ack 请求失败时静默关闭，不抛出也不阻塞', async () => {
    authApi.ackGuide.mockRejectedValue(new Error('network'))
    const { wrapper } = mountDialog()

    await wrapper.find('.el-dialog__footer .el-button').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    expect(wrapper.find('.el-dialog').exists()).toBe(false)
    expect(authApi.ackGuide).toHaveBeenCalledTimes(1)
  })
})
