import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

const mocks = vi.hoisted(() => ({
  push: vi.fn(),
  saveScheduleSelection: vi.fn(),
}))

const lessonApi = vi.hoisted(() => ({
  listLessons: vi.fn(),
  getLesson: vi.fn(),
}))

vi.mock('@/api/lesson', () => lessonApi)
vi.mock('vue-router', () => ({ useRouter: () => ({ push: mocks.push }) }))
vi.mock('@/stores/subjects', () => ({
  useSubjectsStore: () => ({ all: [{ id: 1, name: '语文' }], loadAll: vi.fn(() => Promise.resolve()) }),
}))
vi.mock('@/stores/auth', () => ({ useAuthStore: () => ({ teacher: { id: 8 } }) }))
vi.mock('../../schedule/scheduleSelection', () => ({ saveScheduleSelection: mocks.saveScheduleSelection }))

import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import DeferredPendingDrawer from '../DeferredPendingDrawer.vue'
import type { LessonListItemVO } from '@/types/lesson'

const ElDrawerStub = defineComponent({
  name: 'ElDrawer',
  props: { modelValue: Boolean, title: String },
  emits: ['update:modelValue'],
  setup(props, { slots }) {
    return () =>
      props.modelValue
        ? h('div', { class: 'el-drawer-stub' }, [
            h('div', { class: 'el-drawer-title' }, props.title),
            slots.default?.(),
          ])
        : null
  },
})

const StudentSelectStub = defineComponent({
  name: 'StudentSelect',
  props: { modelValue: Number },
  emits: ['update:modelValue', 'change'],
  setup() {
    return () => h('div', { class: 'student-select-stub' })
  },
})

const LessonDetailDrawerStub = defineComponent({
  name: 'LessonDetailDrawer',
  props: { modelValue: Boolean, lessonId: Number },
  emits: ['update:modelValue'],
  setup() {
    return () => h('div', { class: 'lesson-detail-stub' })
  },
})

const makeRow = (overrides: Partial<LessonListItemVO> = {}): LessonListItemVO => {
  return {
    id: 21, studentId: 9, studentName: '张三', subjectId: 1, subjectName: '语文', courseId: 8,
    lessonDate: null, slotId: 1, slotName: '上午', slotStart: '09:00', slotEnd: '11:00',
    plannedMinutes: 120, actualMinutes: null, shortMinutes: 0, deductionState: null,
    deductionStateLabel: null, deductionAmount: 0, status: 'DEFERRED_PENDING', statusLabel: '顺延待排',
    pausedPending: false, originType: 'DEFER', originTypeLabel: '顺延', isMakeup: false,
    originLessonId: 77, originLessonDate: '2026-11-05', deferredFromDate: '2026-11-05',
    billId: 3, billMonth: '2026-11', remark: '', hasNote: false,
    createdAt: '2026-11-05T00:00:00', updatedAt: '2026-11-05T00:00:00', ...overrides,
  }
};

const mountDrawer = () => {
  return mount(DeferredPendingDrawer, {
    props: { modelValue: true },
    global: {
      plugins: [ElementPlus],
      stubs: {
        ElDrawer: ElDrawerStub,
        ElTable: ElTableStub,
        ElTableColumn: ElTableColumnStub,
        StudentSelect: StudentSelectStub,
        LessonDetailDrawer: LessonDetailDrawerStub,
      },
    },
  })
};

beforeEach(() => {
  vi.clearAllMocks()
  lessonApi.listLessons.mockResolvedValue({ list: [makeRow()], total: 1, page: 1, size: 20 })
})

describe('views/admin/lessons/DeferredPendingDrawer', () => {
  it('跨月份展示待补记录并支持查看原课次', async () => {
    const wrapper = mountDrawer()
    await flushPromises()
    expect(lessonApi.listLessons).toHaveBeenCalledWith({ status: 'DEFERRED_PENDING', page: 1, size: 20 })
    expect(wrapper.find('.el-drawer-title').text()).toBe('顺延待补记录')
    const row = wrapper.find('.el-table__row')
    expect(row.text()).toContain('2026-11-05')
    expect(row.text()).toContain('张三')
    expect(row.text()).toContain('语文')
    expect(row.text()).toContain('2026-11 收费单')

    await wrapper.findAll('button').find((b) => b.text() === '查看原课次')!.trigger('click')
    await flushPromises()
    expect(wrapper.findComponent(LessonDetailDrawerStub).props('lessonId')).toBe(77)
  })

  it('去排课保存所选学科月份并跳转排课页', async () => {
    const wrapper = mountDrawer()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '去排课')!.trigger('click')
    expect(mocks.saveScheduleSelection).toHaveBeenCalledWith(8, {
      month: expect.stringMatching(/^\d{4}-\d{2}$/),
      subjectId: 1,
    })
    expect(mocks.push).toHaveBeenCalledWith({
      name: 'admin-schedule',
      query: { subjectId: '1', month: expect.stringMatching(/^\d{4}-\d{2}$/) },
    })
  })
})
