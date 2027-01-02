import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'

const lessonApi = vi.hoisted(() => ({
  correctLesson: vi.fn(),
  correctLessonActual: vi.fn(),
  getLesson: vi.fn(),
  listLessons: vi.fn(),
}))
vi.mock('@/api/lesson', () => lessonApi)

const exportApi = vi.hoisted(() => ({ exportLessons: vi.fn(() => Promise.resolve(1)) }))
vi.mock('@/views/admin/exports/adminExport', () => exportApi)

const enumsStore = vi.hoisted(() => ({
  options: vi.fn(() => [
    { value: 'COMPLETED', label: '已完成' },
    { value: 'LEAVE', label: '请假' },
  ]),
  ensureLoaded: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/enums', () => ({ useEnumsStore: () => enumsStore }))

const dictsStore = vi.hoisted(() => ({
  options: vi.fn(() => [{ value: 'SICK', label: '病假' }]),
  ensureLoaded: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/dicts', () => ({ useDictsStore: () => dictsStore }))

const subjectsStore = vi.hoisted(() => ({
  all: [{ id: 1, name: '语文' }],
  loadAll: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/subjects', () => ({ useSubjectsStore: () => subjectsStore }))

const agentContext = vi.hoisted(() => ({ setPageContext: vi.fn(), clearPageContext: vi.fn() }))
vi.mock('@/stores/agentContext', () => ({ useAgentContextStore: () => agentContext }))

const router = vi.hoisted(() => ({ replace: vi.fn() }))
const route = vi.hoisted(() => ({ query: {} as Record<string, unknown>, path: '/admin/lessons', fullPath: '/admin/lessons' }))
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => router }))

import { ElButtonStub } from '@/components/__tests__/epFormStubs'
import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import LessonsView from '../LessonsView.vue'
import { currentMonth } from '@/utils/date'
import type { LessonListItemVO } from '@/types/lesson'

const makeLesson = (overrides: Partial<LessonListItemVO> = {}): LessonListItemVO => {
  return {
    id: 101,
    studentId: 9,
    studentName: '小明',
    subjectId: 1,
    subjectName: '语文',
    courseId: 5,
    lessonDate: '2026-12-28',
    slotId: 1,
    slotName: '16:00-18:00',
    slotStart: '16:00',
    slotEnd: '18:00',
    plannedMinutes: 120,
    actualMinutes: 120,
    shortMinutes: 0,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    status: 'COMPLETED',
    statusLabel: '已完成',
    pausedPending: false,
    originType: 'NORMAL',
    originTypeLabel: '正常',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    deferredFromDate: null,
    billId: null,
    billMonth: null,
    remark: '',
    hasNote: false,
    createdAt: '',
    updatedAt: '',
    ...overrides,
  }
};

const DrawerStub = defineComponent({
  name: 'LessonDetailDrawer',
  props: { modelValue: Boolean, lessonId: Number },
  emits: ['update:modelValue', 'edit-note'],
  setup() {
    return () => h('div', { class: 'lesson-drawer-stub' })
  },
})

const LegacyStub = defineComponent({
  name: 'LegacyPendingDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue', 'changed'],
  setup() {
    return () => h('div')
  },
})

const DeferredStub = defineComponent({
  name: 'DeferredPendingDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue'],
  setup() {
    return () => h('div')
  },
})

const mountView = () => {
  return mount(LessonsView, {
    global: {
      components: {
        ElTable: ElTableStub,
        ElTableColumn: ElTableColumnStub,
        ElButton: ElButtonStub,
      },
      stubs: {
        StudentSelect: true,
        StatusTag: defineComponent({
          name: 'StatusTag',
          props: { label: String },
          setup: (props) => () => h('span', { class: 'status-tag-stub' }, props.label),
        }),
        LessonDetailDrawer: DrawerStub,
        LegacyPendingDrawer: LegacyStub,
        DeferredPendingDrawer: DeferredStub,
        CorrectLessonDialog: true,
        LessonNoteDialog: true,
        OpConfirmDialog: defineComponent({
          name: 'OpConfirmDialog',
          props: { modelValue: Boolean, title: String },
          emits: ['update:modelValue', 'confirm'],
          setup(_, { slots }) {
            return () => h('div', { class: 'op-confirm-stub' }, slots.default?.())
          },
        }),
      },
    },
  })
};

const COMPLETED_ROW = makeLesson()
const DEFERRED_ROW = makeLesson({
  id: 900,
  studentName: '顺延生',
  lessonDate: null,
  status: 'DEFERRED_PENDING',
  statusLabel: '顺延待排',
  originLessonDate: '2026-12-20',
  slotName: '待安排',
})

beforeEach(() => {
  vi.clearAllMocks()
  route.query = {}
  lessonApi.listLessons.mockImplementation(async (params: { status?: string }) => {
    if (params.status === 'DEFERRED_PENDING') {
      return { list: [DEFERRED_ROW], total: 1, page: 1, size: 100 }
    }
    return { list: [COMPLETED_ROW], total: 1, page: 1, size: 20 }
  })
})

describe('views/admin/LessonsView', () => {
  it('挂载加载主列表与顺延待排虚拟行', async () => {
    mountView()
    await flushPromises()
    expect(lessonApi.listLessons).toHaveBeenCalledWith({ month: currentMonth(), page: 1, size: 20 })
    expect(lessonApi.listLessons).toHaveBeenCalledWith({ status: 'DEFERRED_PENDING', page: 1, size: 100 })
    expect(enumsStore.ensureLoaded).toHaveBeenCalled()
    expect(subjectsStore.loadAll).toHaveBeenCalled()
  })

  it('第 1 页未指定状态时把顺延待排虚拟行置顶并展示底部提示', async () => {
    const wrapper = mountView()
    await flushPromises()
    const rows = wrapper.findAll('.el-table__row')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('顺延生')
    expect(rows[0].text()).toContain('顺延待排')
    expect(rows[0].text()).toContain('无日期 · 原 2026-12-20')
    expect(rows[1].text()).toContain('小明')
    expect(rows[1].text()).toContain('已完成')
    expect(wrapper.text()).toContain('另有顺延待排 1 条，管理顺延待补')
  })

  it('「详情」打开课次详情抽屉并传入课次 ID', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '详情')!.trigger('click')
    const drawer = wrapper.findComponent(DrawerStub)
    expect(drawer.props('lessonId')).toBe(900)
    expect(drawer.props('modelValue')).toBe(true)
  })

  it('「历史遗留待上课」打开补录抽屉，「重置」重新查询当月', async () => {
    const wrapper = mountView()
    await flushPromises()
    lessonApi.listLessons.mockClear()
    await wrapper.findAll('button').find((b) => b.text() === '历史遗留待上课')!.trigger('click')
    expect(wrapper.findComponent(LegacyStub).props('modelValue')).toBe(true)

    await wrapper.findAll('button').find((b) => b.text() === '重置')!.trigger('click')
    await flushPromises()
    expect(lessonApi.listLessons).toHaveBeenCalledWith({ month: currentMonth(), page: 1, size: 20 })
  })

  it('已完成课次展示改判入口与补录入口', async () => {
    const wrapper = mountView()
    await flushPromises()
    const row = wrapper.findAll('.el-table__row')[1]
    expect(row.text()).toContain('修正')
    expect(row.text()).toContain('补录')
    expect(row.text()).not.toContain('改记录')
  })
})
