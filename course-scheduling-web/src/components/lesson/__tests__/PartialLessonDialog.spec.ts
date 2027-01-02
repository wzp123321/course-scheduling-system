import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'

const elMessage = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn(), info: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

const studentApi = vi.hoisted(() => ({ getStudent: vi.fn() }))
vi.mock('@/api/student', () => studentApi)

const lessonApi = vi.hoisted(() => ({ partialLesson: vi.fn(), backfillLesson: vi.fn() }))
vi.mock('@/api/lesson', () => lessonApi)

import PartialLessonDialog from '../PartialLessonDialog.vue'
import type { LessonActionTarget } from '@/types/lesson'

const OpConfirmDialogStub = defineComponent({
  name: 'OpConfirmDialog',
  props: {
    modelValue: Boolean,
    title: String,
    width: String,
    okText: String,
    loading: Boolean,
    requireRemark: Boolean,
  },
  emits: ['update:modelValue', 'confirm'],
  setup(_, { slots }) {
    return () => h('div', { class: 'op-confirm-stub' }, slots.default?.())
  },
})

const ElFormItem = defineComponent({
  name: 'ElFormItem',
  props: { label: String, error: String },
  setup(props, { slots }) {
    return () => h('div', { class: 'el-form-item' }, [h('label', {}, props.label), slots.default?.()])
  },
})

const ElInputNumber = defineComponent({
  name: 'ElInputNumber',
  props: { modelValue: Number, min: Number, step: Number, precision: Number, disabled: Boolean },
  emits: ['update:modelValue'],
  setup(props) {
    return () => h('input', { class: 'el-input-number', value: props.modelValue })
  },
})

const makeLesson = (overrides: Partial<LessonActionTarget> = {}): LessonActionTarget => {
  return {
    lessonId: 7,
    studentId: 3,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: '2027-02-06',
    slotName: '上午',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    ...overrides,
  }
};

const mountDialog = (lesson = makeLesson(), mode?: 'normal' | 'legacy-backfill') => {
  return mount(PartialLessonDialog, {
    props: { modelValue: true, lesson, ...(mode ? { mode } : {}) },
    global: {
      components: { ElFormItem, ElInputNumber },
      stubs: { OpConfirmDialog: OpConfirmDialogStub },
    },
  })
};

beforeEach(() => {
  studentApi.getStudent.mockReset().mockResolvedValue({
    id: 3,
    prices: [{ subjectId: 1, unitPrice: 20000 }],
  })
  lessonApi.partialLesson.mockReset()
  lessonApi.backfillLesson.mockReset()
})

describe('components/lesson/PartialLessonDialog 预览', () => {
  it('少上时长只展示一次小时单位，折价估算与公式保持原样', async () => {
    const wrapper = mountDialog()
    await flushPromises()

    const text = wrapper.find('.partial-preview').text()
    expect(text).toContain('少上 0.5 小时 · 折价 ≈ ¥66.67（30 ÷ 90 × ¥200）')
    expect(text).not.toContain('少上 0.5 小时（0.5 小时）')
    expect(text).not.toContain('小时（0.5 小时）')
  })

  it('调整实上时长后预览重新计算，单位仍不重复', async () => {
    const wrapper = mountDialog()
    await flushPromises()

    wrapper.findComponent(ElInputNumber).vm.$emit('update:modelValue', 0.5)
    await flushPromises()
    const text = wrapper.find('.partial-preview').text()
    expect(text).toContain('少上 1 小时 · 折价 ≈ ¥133.33（60 ÷ 90 × ¥200）')
    expect(text).not.toContain('小时（1 小时）')
  })

  it('单价取不到时折价回退提示，文案不重复单位', async () => {
    studentApi.getStudent.mockRejectedValue(new Error('network'))
    const wrapper = mountDialog()
    await flushPromises()

    const text = wrapper.find('.partial-preview').text()
    expect(text).toContain('少上 0.5 小时 · 折价 ≈ 以提交后收费单为准（按收费单单价快照）')
    expect(text).not.toContain('小时（0.5 小时）')
  })

  it('计划时长 60 分钟时默认实上 0.5 小时，少上 0.5 小时', async () => {
    const wrapper = mountDialog(makeLesson({ plannedMinutes: 60 }))
    await flushPromises()
    expect(wrapper.find('.partial-preview').text()).toContain('少上 0.5 小时 · 折价 ≈ ¥100（30 ÷ 60 × ¥200）')
  })
})

describe('components/lesson/PartialLessonDialog 提交模式', () => {
  it('默认普通模式仍调用原部分上课接口', async () => {
    lessonApi.partialLesson.mockResolvedValue({
      lesson: { id: 7 },
      deferredLessonId: null,
      cancelledDeferredLessonId: null,
    })
    const wrapper = mountDialog()
    await flushPromises()

    wrapper.findComponent(OpConfirmDialogStub).vm.$emit('confirm', {
      remark: '普通办理',
      attachments: [],
      attachmentIds: [1],
    })
    await flushPromises()

    expect(lessonApi.partialLesson).toHaveBeenCalledWith(7, {
      actualMinutes: 60,
      remark: '普通办理',
      attachmentIds: [1],
    })
    expect(lessonApi.backfillLesson).not.toHaveBeenCalled()
    expect(wrapper.findComponent(OpConfirmDialogStub).props('requireRemark')).toBe(false)
  })

  it('历史补录模式调用补录接口并区分标题与必填备注', async () => {
    lessonApi.backfillLesson.mockResolvedValue({
      lesson: { id: 7 },
      deferredLessonId: null,
      cancelledDeferredLessonId: null,
    })
    const wrapper = mountDialog(makeLesson(), 'legacy-backfill')
    await flushPromises()

    const confirmDialog = wrapper.findComponent(OpConfirmDialogStub)
    expect(confirmDialog.props('title')).toBe('历史补录部分上课')
    expect(confirmDialog.props('okText')).toBe('确认补录部分上课')
    expect(confirmDialog.props('requireRemark')).toBe(true)

    confirmDialog.vm.$emit('confirm', {
      remark: '历史补录',
      attachments: [],
      attachmentIds: [9],
    })
    await flushPromises()

    expect(lessonApi.backfillLesson).toHaveBeenCalledWith(7, {
      targetStatus: 'PARTIAL',
      actualMinutes: 60,
      remark: '历史补录',
      attachmentIds: [9],
    })
    expect(lessonApi.partialLesson).not.toHaveBeenCalled()
  })
})
