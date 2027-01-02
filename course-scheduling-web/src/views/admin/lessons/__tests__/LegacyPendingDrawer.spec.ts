import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

const lessonApi = vi.hoisted(() => ({
  listLegacyPendingLessons: vi.fn(),
  completeLesson: vi.fn(),
  partialLesson: vi.fn(),
  leaveLesson: vi.fn(),
  backfillLesson: vi.fn(),
  correctLesson: vi.fn(),
  getLesson: vi.fn(),
}))
vi.mock('@/api/lesson', () => lessonApi)

const subjectsStore = vi.hoisted(() => ({
  all: [{ id: 1, name: '语文' }],
  loadAll: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/subjects', () => ({ useSubjectsStore: () => subjectsStore }))

import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import LegacyPendingDrawer from '../LegacyPendingDrawer.vue'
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

const makeDialogStub = (name: string) => {
  return defineComponent({
    name,
    props: { modelValue: Boolean, lesson: Object, mode: String },
    emits: ['update:modelValue', 'success', 'invalidated'],
    setup() {
      return () => h('div', { class: `${name}-stub` })
    },
  })
};

const CompleteDialogStub = makeDialogStub('CompleteLessonDialog')
const PartialDialogStub = makeDialogStub('PartialLessonDialog')
const LeaveDialogStub = makeDialogStub('LeaveLessonDialog')

const makeRow = (overrides: Partial<LessonListItemVO> = {}): LessonListItemVO => {
  return {
    id: 21,
    studentId: 9,
    studentName: '张三',
    subjectId: 1,
    subjectName: '语文',
    courseId: 8,
    lessonDate: '2026-01-05',
    slotId: 1,
    slotName: '上午',
    slotStart: '09:00',
    slotEnd: '11:00',
    plannedMinutes: 120,
    actualMinutes: null,
    shortMinutes: 0,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    originType: 'NEW',
    originTypeLabel: '新增排课',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    deferredFromDate: null,
    billId: null,
    billMonth: null,
    remark: '',
    hasNote: false,
    createdAt: '2025-12-01T00:00:00',
    updatedAt: '2025-12-01T00:00:00',
    ...overrides,
  }
};

const pageResult = (rows: LessonListItemVO[], total = rows.length) => {
  return { list: rows, total, page: 1, size: 20 }
};

const mountDrawer = () => {
  return mount(LegacyPendingDrawer, {
    props: { modelValue: true },
    global: {
      plugins: [ElementPlus],
      stubs: {
        ElDrawer: ElDrawerStub,
        ElTable: ElTableStub,
        ElTableColumn: ElTableColumnStub,
        StudentSelect: StudentSelectStub,
        CompleteLessonDialog: CompleteDialogStub,
        PartialLessonDialog: PartialDialogStub,
        LeaveLessonDialog: LeaveDialogStub,
      },
    },
  })
};

beforeEach(() => {
  vi.clearAllMocks()
  subjectsStore.loadAll.mockResolvedValue(undefined)
  lessonApi.listLegacyPendingLessons.mockReset()
  lessonApi.listLegacyPendingLessons.mockResolvedValue(pageResult([makeRow()]))
})

describe('views/admin/lessons/LegacyPendingDrawer', () => {
  it('展示历史课次行并可打开补录完成弹窗', async () => {
    const wrapper = mountDrawer()
    await flushPromises()

    expect(lessonApi.listLegacyPendingLessons).toHaveBeenCalledWith({ page: 1, size: 20 })
    expect(wrapper.find('.el-drawer-title').text()).toBe('历史遗留待上课')
    const row = wrapper.find('.el-table__row')
    expect(row.exists()).toBe(true)
    expect(row.text()).toContain('2026-01-05')
    expect(row.text()).toContain('张三')
    expect(row.text()).toContain('语文')
    expect(row.text()).toContain('2 小时')

    const completeButton = wrapper.findAll('button').find((b) => b.text() === '补录完成')
    expect(completeButton).toBeTruthy()
    await completeButton!.trigger('click')
    await flushPromises()

    const dialog = wrapper.findComponent(CompleteDialogStub)
    expect(dialog.props('mode')).toBe('legacy-backfill')
    expect(dialog.props('lesson')).toMatchObject({ lessonId: 21, studentName: '张三' })

    dialog.vm.$emit('success', { lesson: { id: 21 } })
    await flushPromises()
    expect(wrapper.emitted('changed')?.length).toBe(1)
    expect(lessonApi.listLegacyPendingLessons).toHaveBeenCalledTimes(2)
  })

  it('学生、学科与姓名筛选写入查询参数，重置后回到第一页', async () => {
    const wrapper = mountDrawer()
    await flushPromises()

    const studentSelect = wrapper.findComponent(StudentSelectStub)
    studentSelect.vm.$emit('update:modelValue', 9)
    await wrapper.vm.$nextTick()
    studentSelect.vm.$emit('change', 9)
    await flushPromises()

    const subjectSelect = wrapper
      .findAllComponents({ name: 'ElSelect' })
      .find((c) => c.props('placeholder') === '全部学科')!
    subjectSelect.vm.$emit('update:modelValue', 2)
    await wrapper.vm.$nextTick()
    subjectSelect.vm.$emit('change', 2)
    await flushPromises()

    const keyword = wrapper
      .findAllComponents({ name: 'ElInput' })
      .find((c) => c.props('placeholder') === '学生姓名')!
    keyword.vm.$emit('update:modelValue', '李')
    await wrapper.vm.$nextTick()
    keyword.vm.$emit('change', '李')
    await flushPromises()

    expect(lessonApi.listLegacyPendingLessons).toHaveBeenLastCalledWith({
      studentId: 9,
      subjectId: 2,
      keyword: '李',
      page: 1,
      size: 20,
    })

    const resetButton = wrapper.findAll('button').find((b) => b.text() === '重置')!
    await resetButton.trigger('click')
    await flushPromises()
    expect(lessonApi.listLegacyPendingLessons).toHaveBeenLastCalledWith({ page: 1, size: 20 })
  })

  it('分页与每页条数切换按当前筛选重新请求', async () => {
    lessonApi.listLegacyPendingLessons.mockResolvedValue(pageResult([makeRow()], 40))
    const wrapper = mountDrawer()
    await flushPromises()

    const pagination = wrapper.findComponent({ name: 'ElPagination' })
    pagination.vm.$emit('current-change', 2)
    await flushPromises()
    expect(lessonApi.listLegacyPendingLessons).toHaveBeenLastCalledWith({ page: 2, size: 20 })

    pagination.vm.$emit('size-change', 50)
    await flushPromises()
    expect(lessonApi.listLegacyPendingLessons).toHaveBeenLastCalledWith({ page: 1, size: 50 })
  })

  it('加载失败展示重试入口，重试成功后展示列表', async () => {
    lessonApi.listLegacyPendingLessons
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(pageResult([makeRow()]))
    const wrapper = mountDrawer()
    await flushPromises()

    expect(wrapper.text()).toContain('历史遗留待上课加载失败')
    const retryButton = wrapper.findAll('button').find((b) => b.text() === '重试')!
    expect(retryButton).toBeTruthy()
    await retryButton.trigger('click')
    await flushPromises()

    expect(lessonApi.listLegacyPendingLessons).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('张三')
    expect(wrapper.text()).not.toContain('历史遗留待上课加载失败')
  })
})
