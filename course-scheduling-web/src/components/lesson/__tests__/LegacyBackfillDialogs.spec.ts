import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'

const elMessage = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn(), info: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

const lessonApi = vi.hoisted(() => ({
  completeLesson: vi.fn(),
  leaveLesson: vi.fn(),
  partialLesson: vi.fn(),
  backfillLesson: vi.fn(),
}))
vi.mock('@/api/lesson', () => lessonApi)

const dictsStore = vi.hoisted(() => ({
  options: vi.fn(() => [{ value: 'ILLNESS', label: '生病' }]),
  ensureLoaded: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/dicts', () => ({ useDictsStore: () => dictsStore }))

import CompleteLessonDialog from '../CompleteLessonDialog.vue'
import LeaveLessonDialog from '../LeaveLessonDialog.vue'
import type { LessonActionTarget } from '@/types/lesson'

const OpConfirmDialogStub = defineComponent({
  name: 'OpConfirmDialog',
  props: {
    modelValue: Boolean,
    title: String,
    width: String,
    okText: String,
    hint: String,
    loading: Boolean,
    requireRemark: Boolean,
  },
  emits: ['update:modelValue', 'confirm'],
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'op-confirm-stub' }, [
        h('div', { class: 'hint' }, slots.hint ? slots.hint() : (props.hint ?? '')),
        slots.default?.(),
      ])
  },
})

const ElFormItem = defineComponent({
  name: 'ElFormItem',
  props: { label: String },
  setup(props, { slots }) {
    return () => h('div', { class: 'el-form-item' }, [h('label', {}, props.label), slots.default?.()])
  },
})

const ElInput = defineComponent({
  name: 'ElInput',
  props: { modelValue: String, disabled: Boolean },
  emits: ['update:modelValue'],
  setup(props, { emit }) {
    return () =>
      h('input', {
        class: 'el-input',
        value: props.modelValue ?? '',
        disabled: props.disabled,
        onInput: (event: Event) => emit('update:modelValue', (event.target as HTMLInputElement).value),
      })
  },
})

const ElSelect = defineComponent({
  name: 'ElSelect',
  props: { modelValue: String, disabled: Boolean },
  emits: ['update:modelValue'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-select' }, slots.default?.())
  },
})

const ElOption = defineComponent({
  name: 'ElOption',
  props: { label: String, value: String },
  setup(props) {
    return () => h('span', { class: 'el-option' }, props.label)
  },
})

const makeLesson = (): LessonActionTarget => {
  return {
    lessonId: 7,
    studentId: 3,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: '2026-01-05',
    slotName: '上午',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
  }
};

const mountDialog = (component: typeof CompleteLessonDialog | typeof LeaveLessonDialog, mode?: 'normal' | 'legacy-backfill') => {
  return mount(component, {
    props: { modelValue: true, lesson: makeLesson(), ...(mode ? { mode } : {}) },
    global: {
      components: { ElFormItem, ElInput, ElSelect, ElOption },
      stubs: { OpConfirmDialog: OpConfirmDialogStub },
    },
  })
};

const action = { lesson: { id: 7 }, deferredLessonId: null, cancelledDeferredLessonId: null }

beforeEach(() => {
  vi.clearAllMocks()
  lessonApi.completeLesson.mockResolvedValue(action)
  lessonApi.leaveLesson.mockResolvedValue(action)
  lessonApi.backfillLesson.mockResolvedValue(action)
  dictsStore.ensureLoaded.mockResolvedValue(undefined)
})

describe('CompleteLessonDialog 提交模式', () => {
  it('默认普通模式仍调用完成接口', async () => {
    const wrapper = mountDialog(CompleteLessonDialog)
    await flushPromises()
    wrapper.findComponent(OpConfirmDialogStub).vm.$emit('confirm', {
      remark: '普通完成',
      attachments: [],
      attachmentIds: [2],
    })
    await flushPromises()

    expect(lessonApi.completeLesson).toHaveBeenCalledWith(7, {
      remark: '普通完成',
      attachmentIds: [2],
    })
    expect(lessonApi.backfillLesson).not.toHaveBeenCalled()
  })

  it('历史补录模式调用补录接口并区分标题与必填备注', async () => {
    const wrapper = mountDialog(CompleteLessonDialog, 'legacy-backfill')
    await flushPromises()
    const confirmDialog = wrapper.findComponent(OpConfirmDialogStub)
    expect(confirmDialog.props('title')).toBe('历史补录完成')
    expect(confirmDialog.props('okText')).toBe('确认补录完成')
    expect(confirmDialog.props('requireRemark')).toBe(true)
    expect(wrapper.find('.hint').text()).toContain('不会修改已生成的历史收费单')

    confirmDialog.vm.$emit('confirm', {
      remark: '历史补录',
      attachments: [],
      attachmentIds: [3],
    })
    await flushPromises()

    expect(lessonApi.backfillLesson).toHaveBeenCalledWith(7, {
      targetStatus: 'COMPLETED',
      remark: '历史补录',
      attachmentIds: [3],
    })
    expect(lessonApi.completeLesson).not.toHaveBeenCalled()
  })
})

describe('LeaveLessonDialog 提交模式', () => {
  const fillReason = async (wrapper: ReturnType<typeof mountDialog>): Promise<void> => {
    wrapper.findComponent(ElSelect).vm.$emit('update:modelValue', 'ILLNESS')
    wrapper.findComponent(ElInput).vm.$emit('update:modelValue', '感冒发烧')
    await flushPromises()
  };

  it('默认普通模式仍调用请假接口', async () => {
    const wrapper = mountDialog(LeaveLessonDialog)
    await flushPromises()
    await fillReason(wrapper)
    wrapper.findComponent(OpConfirmDialogStub).vm.$emit('confirm', {
      remark: '普通请假',
      attachments: [],
      attachmentIds: [4],
    })
    await flushPromises()

    expect(lessonApi.leaveLesson).toHaveBeenCalledWith(7, {
      reasonType: 'ILLNESS',
      reasonDetail: '感冒发烧',
      remark: '普通请假',
      attachmentIds: [4],
    })
    expect(lessonApi.backfillLesson).not.toHaveBeenCalled()
  })

  it('历史补录模式调用补录接口并区分标题与必填备注', async () => {
    const wrapper = mountDialog(LeaveLessonDialog, 'legacy-backfill')
    await flushPromises()
    await fillReason(wrapper)
    const confirmDialog = wrapper.findComponent(OpConfirmDialogStub)
    expect(confirmDialog.props('title')).toBe('历史补录请假')
    expect(confirmDialog.props('okText')).toBe('确认补录请假')
    expect(confirmDialog.props('requireRemark')).toBe(true)
    expect(confirmDialog.props('hint')).toContain('不会修改已生成的历史收费单')

    confirmDialog.vm.$emit('confirm', {
      remark: '历史补录请假',
      attachments: [],
      attachmentIds: [5],
    })
    await flushPromises()

    expect(lessonApi.backfillLesson).toHaveBeenCalledWith(7, {
      targetStatus: 'LEAVE',
      reasonType: 'ILLNESS',
      reasonDetail: '感冒发烧',
      remark: '历史补录请假',
      attachmentIds: [5],
    })
    expect(lessonApi.leaveLesson).not.toHaveBeenCalled()
  })
})
