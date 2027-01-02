import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import type { PropType } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'

const elMessage = vi.hoisted(() => ({
  info: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
  error: vi.fn(),
}))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

const workbenchApi = vi.hoisted(() => ({
  getWorkbenchOverview: vi.fn(),
  getWorkbenchMonthLessons: vi.fn(),
  getWorkbenchMissedLessons: vi.fn(),
  getWorkbenchMonthSummary: vi.fn(),
  getWorkbenchAttendance: vi.fn(),
  listWorkbenchStudents: vi.fn(),
}))
const billingApi = vi.hoisted(() => ({
  transferRefundPending: vi.fn(),
  getPaidMonthBills: vi.fn(),
  getBill: vi.fn(),
}))
const lessonApi = vi.hoisted(() => ({ getLesson: vi.fn() }))
const subjectApi = vi.hoisted(() => ({ listSubjects: vi.fn() }))
vi.mock('@/api/workbench', () => workbenchApi)
vi.mock('@/api/billing', () => billingApi)
vi.mock('@/api/lesson', () => lessonApi)
vi.mock('@/api/subject', () => subjectApi)
vi.mock('@/api/request', () => ({
  cleanParams: (params: Record<string, unknown>) =>
    Object.fromEntries(Object.entries(params).filter(([, v]) => v !== undefined && v !== null && v !== '')),
  request: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn(), upload: vi.fn() },
}))
// 学生目录有独立的数据装载与档案抽屉；这里只验证工作台路由能落到该视图，避免带入整串管理端依赖。
vi.mock('@/views/workbench/components/StudentsDirectory.vue', async () => {
  const { h: createElement } = await import('vue')
  return {
    default: {
      name: 'StudentsDirectory',
      render: () => createElement('div', { class: 'students-directory-stub' }, '学生与课程'),
    },
  }
})

import WorkbenchView from '../WorkbenchView.vue'
import { useAgentContextStore } from '@/stores/agentContext'
import type { BillPaidMonthVO, RefundPendingVO } from '@/types/billing'
import type {
  WorkbenchLessonVO,
  WorkbenchMissedLessonsVO,
  WorkbenchMonthLessonsVO,
  WorkbenchMonthSummaryVO,
  WorkbenchOverviewVO,
} from '@/types/workbench'

/* ------------------------------ Element Plus / 子组件替身 ------------------------------ */
const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon' }, slots.default?.())
  },
})
const ElAvatar = defineComponent({
  name: 'ElAvatar',
  inheritAttrs: false,
  props: { size: { type: [Number, String], default: 40 } },
  setup(props, { slots, attrs }) {
    return () => {
      const { class: cls, ...rest } = attrs
      return h(
        'span',
        { ...rest, class: ['el-avatar', cls], 'data-size': String(props.size) },
        slots.default?.(),
      )
    }
  },
})
const ElSelect = defineComponent({
  name: 'ElSelect',
  props: { modelValue: [Number, String] },
  emits: ['update:modelValue'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-select-stub' }, slots.default?.())
  },
})
const ElOption = defineComponent({
  name: 'ElOption',
  props: { label: String, value: [Number, String] },
  setup(props) {
    return () => h('option', { value: String(props.value) }, props.label)
  },
})
const ElDrawer = defineComponent({
  name: 'ElDrawer',
  props: { modelValue: Boolean, title: String },
  emits: ['update:modelValue'],
  setup(props, { slots }) {
    return () =>
      props.modelValue
        ? h('div', { class: 'el-drawer-stub' }, [h('div', { class: 'el-drawer-title' }, props.title), slots.default?.()])
        : null
  },
})
const ElButton = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        {
          type: 'button',
          disabled: props.disabled || props.loading,
          onClick: (event: MouseEvent) => emit('click', event),
        },
        slots.default?.(),
      )
  },
})
const ElButtonGroup = defineComponent({
  name: 'ElButtonGroup',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-button-group' }, slots.default?.())
  },
})
const ElPagination = defineComponent({
  name: 'ElPagination',
  props: { currentPage: Number, pageSize: Number, total: Number, disabled: Boolean },
  emits: ['update:currentPage', 'current-change'],
  setup(props, { emit }) {
    return () => {
      const count = Math.max(1, Math.ceil((props.total ?? 0) / (props.pageSize ?? 10)))
      const go = (page: number) => {
        emit('update:currentPage', page)
        emit('current-change', page)
      }
      return h('div', { class: 'el-pagination-stub' }, [
        h(
          'button',
          {
            type: 'button',
            'aria-label': '上一页',
            disabled: props.disabled || (props.currentPage ?? 1) <= 1,
            onClick: () => go((props.currentPage ?? 1) - 1),
          },
          '上一页',
        ),
        ...Array.from({ length: count }, (_, index) =>
          h(
            'button',
            {
              type: 'button',
              key: index,
              class: { active: props.currentPage === index + 1 },
              onClick: () => go(index + 1),
            },
            String(index + 1),
          ),
        ),
        h(
          'button',
          {
            type: 'button',
            'aria-label': '下一页',
            disabled: props.disabled || (props.currentPage ?? 1) >= count,
            onClick: () => go((props.currentPage ?? 1) + 1),
          },
          '下一页',
        ),
      ])
    }
  },
})

const TodayLessonsPanel = defineComponent({
  name: 'TodayLessonsPanel',
  props: {
    lessons: Array as PropType<WorkbenchLessonVO[]>,
    date: String,
    dayLabel: String,
    guidedLessonId: Number,
  },
  setup(props) {
    return () =>
      h('div', { class: 'today-lessons-panel-stub' }, [
        props.guidedLessonId &&
        (props.lessons ?? []).some((lesson) => lesson.lessonId === props.guidedLessonId)
          ? h('div', { class: 'agent-guided-lesson', 'data-lesson-id': String(props.guidedLessonId) })
          : null,
      ])
  },
})
/** 按真实面板 rowClassName 口径：仅目标行带 .agent-guided-lesson */
const MonthLessonsPanel = defineComponent({
  name: 'MonthLessonsPanel',
  props: { data: Object as PropType<WorkbenchMonthLessonsVO | null>, guidedLessonId: Number },
  emits: ['update:subjectId', 'complete', 'partial', 'leave'],
  setup(props) {
    return () =>
      h(
        'div',
        { class: 'month-lessons-panel-stub' },
        (props.data?.lessons ?? []).map((lesson) =>
          h(
            'div',
            {
              class: lesson.lessonId === props.guidedLessonId ? 'agent-guided-lesson' : 'lesson-row',
              'data-lesson-id': String(lesson.lessonId),
            },
            lesson.studentName,
          ),
        ),
      )
  },
})
const MissedLessonsPanel = defineComponent({
  name: 'MissedLessonsPanel',
  props: { data: Object as PropType<WorkbenchMissedLessonsVO | null>, guidedLessonId: Number },
  emits: ['complete', 'partial', 'leave'],
  setup(props) {
    return () =>
      h(
        'div',
        { class: 'missed-lessons-panel-stub' },
        (props.data?.lessons ?? []).map((lesson) =>
          h(
            'div',
            {
              class: lesson.lessonId === props.guidedLessonId ? 'agent-guided-lesson' : 'lesson-row',
              'data-lesson-id': String(lesson.lessonId),
            },
            lesson.studentName,
          ),
        ),
      )
  },
})
const AttentionPanel = defineComponent({
  name: 'AttentionPanel',
  props: {
    pendingLessons: Array as PropType<WorkbenchLessonVO[]>,
    pendingCount: Number,
    missedLessons: Array as PropType<WorkbenchLessonVO[]>,
    missedCount: Number,
    missedMonth: String,
    todos: Array as PropType<RefundPendingVO[]>,
    loading: Boolean,
  },
  emits: ['open-month', 'open-missed', 'transfer'],
  setup() {
    return () => h('div', { class: 'attention-panel-stub' })
  },
})
const AttendancePanel = defineComponent({
  name: 'AttendancePanel',
  props: { month: String },
  emits: ['update:month'],
  setup() {
    return () => h('div', { class: 'attendance-panel-stub' })
  },
})

const makeDialogStub = (name: string, className: string, emitsList: string[]) => {
  return defineComponent({
    name,
    props: { modelValue: Boolean, billId: Number },
    emits: emitsList,
    setup(props) {
      return () => h('div', { class: className, 'data-visible': String(props.modelValue) })
    },
  })
};
const CompleteLessonDialog = makeDialogStub('CompleteLessonDialog', 'complete-dialog-stub', [
  'update:modelValue',
  'success',
  'invalidated',
])
const PartialLessonDialog = makeDialogStub('PartialLessonDialog', 'partial-dialog-stub', [
  'update:modelValue',
  'success',
  'invalidated',
])
const LeaveLessonDialog = makeDialogStub('LeaveLessonDialog', 'leave-dialog-stub', [
  'update:modelValue',
  'success',
  'invalidated',
])
const BatchLessonDialog = makeDialogStub('BatchLessonDialog', 'batch-lesson-dialog-stub', [
  'update:modelValue',
  'success',
  'invalidated',
])
const OpConfirmDialog = makeDialogStub('OpConfirmDialog', 'op-confirm-dialog-stub', ['update:modelValue', 'confirm'])
const BillDetailDialog = makeDialogStub('BillDetailDialog', 'bill-detail-dialog-stub', ['update:modelValue'])

/* ------------------------------ 测试数据 ------------------------------ */
const TODAY = '2026-12-25'
const MONTH = '2026-12'
const PREV_MONTH = '2026-11'

const makeLesson = (overrides: Partial<WorkbenchLessonVO> = {}): WorkbenchLessonVO => {
  return {
    lessonId: 7,
    studentId: 3,
    studentName: '小明',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: TODAY,
    slotName: '周五上午',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: null,
    shortMinutes: 0,
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    isMakeup: false,
    billId: null,
    operable: true,
    ...overrides,
  }
};
const makeTodo = (id: number): RefundPendingVO => {
  return {
    id,
    studentId: 3 + id,
    studentName: `学生${id}`,
    sourceLessonId: 300 + id,
    sourceMonth: PREV_MONTH,
    sourceLessonDate: '2026-11-20',
    subjectId: 1,
    subjectName: '语文',
    shortMinutes: 30,
    plannedMinutes: 90,
    amount: 5000,
    status: 'PENDING',
    statusLabel: '未挂账',
    processedAt: null,
    remark: '',
    createdAt: '2026-12-01 10:00:00',
  }
};
const makeOverview = (overrides: Partial<WorkbenchOverviewVO> = {}): WorkbenchOverviewVO => {
  return {
    date: TODAY,
    month: MONTH,
    stats: {
      todayLessonCount: 3,
      monthPendingCount: 4,
      todoCount: 2,
      missedCount: 5,
      legacyPendingCount: 0,
      deferredPendingCount: 0,
      pausedStudentCount: 0,
    },
    todayLessons: [
      makeLesson({ lessonId: 7 }),
      makeLesson({ lessonId: 8, status: 'COMPLETED', statusLabel: '已完成', actualMinutes: 90, operable: false }),
      makeLesson({ lessonId: 9 }),
    ],
    todos: [makeTodo(1), makeTodo(2)],
    ...overrides,
  }
};
const makeMonthData = (overrides: Partial<WorkbenchMonthLessonsVO> = {}): WorkbenchMonthLessonsVO => {
  return {
    month: MONTH,
    subjectId: null,
    total: 12,
    page: 1,
    size: 20,
    weeklyCounts: [1, 2, 3, 4, 5],
    lessons: [
      makeLesson({ lessonId: 101, lessonDate: '2026-12-10' }),
      makeLesson({ lessonId: 102, lessonDate: '2026-12-12' }),
    ],
    ...overrides,
  }
};
const makeMissedData = (overrides: Partial<WorkbenchMissedLessonsVO> = {}): WorkbenchMissedLessonsVO => {
  return {
    month: PREV_MONTH,
    total: 8,
    page: 1,
    size: 20,
    lessons: [
      makeLesson({ lessonId: 201, lessonDate: '2026-11-20' }),
      makeLesson({ lessonId: 202, lessonDate: '2026-11-22' }),
    ],
    ...overrides,
  }
};
const makeSummary = (overrides: Partial<WorkbenchMonthSummaryVO> = {}): WorkbenchMonthSummaryVO => {
  return {
    month: MONTH,
    taughtCount: 18,
    scheduledCount: 22,
    partialCount: 2,
    receivedAmount: 684000,
    receivedCount: 5,
    trend: [
      { month: '2026-07', taughtCount: 10, receivedAmount: 300000 },
      { month: '2026-08', taughtCount: 16, receivedAmount: 520000 },
      { month: '2026-09', taughtCount: 18, receivedAmount: 684000 },
      { month: '2026-10', taughtCount: 12, receivedAmount: 420000 },
      { month: '2026-11', taughtCount: 14, receivedAmount: 500000 },
      { month: '2026-12', taughtCount: 18, receivedAmount: 684000 },
    ],
    ...overrides,
  }
};
const makeBillData = (overrides: Partial<BillPaidMonthVO> = {}): BillPaidMonthVO => {
  const bill = {
    id: 11,
    month: MONTH,
    studentId: 3,
    studentName: '小明',
    totalAmount: 108000,
    status: 'PAID',
    statusLabel: '已收',
    paidDate: '2026-12-06',
    remark: '',
    items: [],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2026-12-01 10:00:00',
    updatedAt: '2026-12-06 10:00:00',
  }
  return {
    month: MONTH,
    total: 2,
    totalAmount: 168000,
    page: 1,
    size: 10,
    bills: [bill, { ...bill, id: 12, studentName: '小红' }] as unknown as BillPaidMonthVO['bills'],
    ...overrides,
  }
};

/* ------------------------------ 挂载辅助 ------------------------------ */
let activeWrapper: VueWrapper | null = null
let scrollIntoViewMock = vi.fn()

const settle = async (): Promise<void> => {
  for (let i = 0; i < 6; i += 1) {
    await flushPromises()
    await nextTick()
  }
};

/** 默认带 view=today：驾驶舱成为无参默认视图后，本文件聚焦既有四视图行为，显式指定视图 */
const mountWorkbench = async (path = '/workbench?view=today') => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/workbench', name: 'workbench-home', component: { render: () => h('div') } },
      { path: '/admin/:any(.*)', name: 'admin-stub', component: { render: () => h('div') } },
    ],
  })
  await router.push(path)
  await router.isReady()

  const wrapper = mount(WorkbenchView, {
    attachTo: document.body,
    global: {
      plugins: [pinia, router],
      components: { ElIcon, ElAvatar, ElSelect, ElOption, ElDrawer, ElButton, ElButtonGroup, ElPagination },
      stubs: {
        TodayLessonsPanel,
        MonthLessonsPanel,
        MissedLessonsPanel,
        AttentionPanel,
        AttendancePanel,
        CockpitDashboard: true,
        CompleteLessonDialog,
        PartialLessonDialog,
        LeaveLessonDialog,
        BatchLessonDialog,
        OpConfirmDialog,
        BillDetailDialog,
      },
      directives: {
        loading: {
          mounted(el: HTMLElement, binding: { value: unknown }) {
            el.dataset.loading = String(binding.value)
          },
        },
      },
    },
  })
  activeWrapper = wrapper
  await settle()
  return { wrapper, router }
};

beforeEach(() => {
  localStorage.clear()
  scrollIntoViewMock = vi.fn()
  HTMLElement.prototype.scrollIntoView = scrollIntoViewMock as unknown as typeof HTMLElement.prototype.scrollIntoView
  for (const fn of Object.values(elMessage)) fn.mockClear()
  subjectApi.listSubjects.mockReset().mockResolvedValue([])
  workbenchApi.getWorkbenchOverview.mockReset().mockResolvedValue(makeOverview())
  workbenchApi.getWorkbenchMonthLessons.mockReset().mockResolvedValue(makeMonthData())
  workbenchApi.getWorkbenchMissedLessons.mockReset().mockResolvedValue(makeMissedData())
  workbenchApi.getWorkbenchMonthSummary.mockReset().mockResolvedValue(makeSummary())
  workbenchApi.getWorkbenchAttendance.mockReset().mockResolvedValue({})
  workbenchApi.listWorkbenchStudents.mockReset().mockResolvedValue({ list: [], total: 0, page: 1, size: 10 })
  billingApi.transferRefundPending.mockReset().mockResolvedValue(null)
  billingApi.getPaidMonthBills.mockReset().mockResolvedValue(makeBillData())
  billingApi.getBill.mockReset().mockResolvedValue(null)
  lessonApi.getLesson.mockReset().mockResolvedValue({ lessonId: 101, lessonDate: '2026-12-10' })
})

afterEach(() => {
  activeWrapper?.unmount()
  activeWrapper = null
})

describe('views/workbench/WorkbenchView 四视图与月度口径', () => {
  it('默认「今日课程」：只拉今日所需数据，待处理条数按服务端总数扣除今日待记录', async () => {
    const { wrapper } = await mountWorkbench()

    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMissedLessons).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledTimes(1)
    // 今日首次加载不为概况/收费/月度课程明细发请求；唯一一次 month-lessons 是待处理旁的 100 条摘要。
    expect(workbenchApi.getWorkbenchMonthLessons.mock.calls[0]?.[0]).toMatchObject({ size: 100 })
    expect(workbenchApi.getWorkbenchMonthSummary).not.toHaveBeenCalled()
    expect(billingApi.getPaidMonthBills).not.toHaveBeenCalled()
    expect(wrapper.find('.today-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.attention-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(false)
    expect(wrapper.find('.wbv-head h1').text()).toContain('12月25日')

    const attention = wrapper.findComponent(AttentionPanel)
    expect(attention.props('pendingCount')).toBe(2)
    expect(attention.props('missedCount')).toBe(5)
    expect(attention.props('todos')).toHaveLength(2)
    expect((attention.props('pendingLessons') as WorkbenchLessonVO[]).map((l) => l.lessonId)).toEqual([101, 102])
  })

  it('今日视图支持前后日切换并按所选日期重查，点击「今天」复位', async () => {
    const { wrapper } = await mountWorkbench()

    workbenchApi.getWorkbenchOverview.mockResolvedValueOnce(
      makeOverview({ date: '2026-12-24', todayLessons: [] }),
    )
    await wrapper.find('button[aria-label="前一天"]').trigger('click')
    await settle()

    expect(workbenchApi.getWorkbenchOverview).toHaveBeenLastCalledWith({ date: '2026-12-24' })
    expect(wrapper.find('.wbv-head h1').text()).toContain('12月24日')
    const panel = wrapper.findComponent(TodayLessonsPanel)
    expect(panel.props('date')).toBe('2026-12-24')
    expect(panel.props('dayLabel')).toBe('当天')
    expect(panel.props('lessons')).toEqual([])

    workbenchApi.getWorkbenchOverview.mockResolvedValueOnce(makeOverview())
    await wrapper.find('.wbv-date-today').trigger('click')
    await settle()

    expect(workbenchApi.getWorkbenchOverview).toHaveBeenLastCalledWith({})
    expect(wrapper.find('.wbv-head h1').text()).toContain('12月25日')
    expect(wrapper.findComponent(TodayLessonsPanel).props('dayLabel')).toBe('今天')
  })

  it('月度概况：已上/实收采用新接口的日期口径，并展示 6 个月对照表', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=overview')

    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMonthSummary).toHaveBeenCalledWith({ month: MONTH })
    expect(workbenchApi.getWorkbenchMonthLessons).not.toHaveBeenCalled()
    expect(billingApi.getPaidMonthBills).not.toHaveBeenCalled()
    expect(wrapper.find('.wbv-summary-band').text()).toContain('已排 22 节')
    expect(wrapper.find('.wbv-summary-band').text()).toContain('¥6,840')
    expect(wrapper.findAll('.wbv-history-table tbody tr')).toHaveLength(6)
  })

  it('月度概况切换月份：按新月份重新请求概况，而不是沿用旧数据', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=overview')
    await wrapper.find('button[aria-label="下个月"]').trigger('click')
    await settle()

    expect(workbenchApi.getWorkbenchMonthSummary).toHaveBeenLastCalledWith({ month: '2027-01' })
  })

  it('月度明细·课程：按所选月分页加载，学科筛选会带着筛选条件重查', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=detail-course')

    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledWith(
      expect.objectContaining({ month: MONTH, page: 1, size: 10, includeDead: false }),
    )
    expect(billingApi.getPaidMonthBills).not.toHaveBeenCalled()
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.wbv-detail-card').text()).toContain('每节计 1 条')

    wrapper.findComponent(ElSelect).vm.$emit('update:modelValue', 1)
    await settle()
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenLastCalledWith(
      expect.objectContaining({ subjectId: 1, page: 1, month: MONTH }),
    )

    wrapper.findComponent(MonthLessonsPanel).vm.$emit('complete', makeLesson({ lessonId: 101 }))
    await settle()
    expect(wrapper.findComponent(CompleteLessonDialog).props('modelValue')).toBe(true)
  })

  it('月度明细·收费：按收款日期查询，展示合计并可打开收费单详情', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=detail-bill')

    expect(billingApi.getPaidMonthBills).toHaveBeenCalledWith({ month: MONTH, page: 1, size: 10 })
    expect(workbenchApi.getWorkbenchMonthLessons).not.toHaveBeenCalled()
    expect(wrapper.find('.wbv-bill-table').text()).toContain('小明')
    expect(wrapper.find('.wbv-pager').text()).toContain('合计 ¥1,680')
    const avatars = wrapper.findAll('.wbv-bill-student .role-avatar--student')
    expect(avatars).toHaveLength(2)
    expect(avatars[0].classes()).toContain('el-avatar')
    expect(avatars[0].attributes('data-size')).toBe('24')

    await wrapper.find('.wbv-row-link').trigger('click')
    await settle()
    const dialog = wrapper.findComponent(BillDetailDialog)
    expect(dialog.props('modelValue')).toBe(true)
    expect(dialog.props('billId')).toBe(11)
  })

  it('月度明细·收费：学生姓名为空时显示占位符且头像仍渲染', async () => {
    const data = makeBillData()
    billingApi.getPaidMonthBills.mockResolvedValue({
      ...data,
      bills: [{ ...data.bills[0], id: 21, studentName: '' }],
    })
    const { wrapper } = await mountWorkbench('/workbench?view=detail-bill')

    const row = wrapper.find('.wbv-bill-student')
    expect(row.text()).toContain('未命名学生')
    expect(row.find('.role-avatar--student').exists()).toBe(true)
    expect(row.find('.el-avatar').exists()).toBe(true)
  })

  it('月度明细·上课情况：沿用原有上课情况面板并带入所选月份', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=detail-attendance')
    const panel = wrapper.findComponent(AttendancePanel)
    expect(panel.exists()).toBe(true)
    expect(panel.props('month')).toBe(MONTH)
    expect(wrapper.find('.wbv-detail-card').text()).toContain('上课情况')
  })

  it('上课情况月份由月度明细统一控制，面板上报月份后不重建并刷新概况', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=detail-attendance')
    const panel = wrapper.findComponent(AttendancePanel)
    const instance = panel.vm
    panel.vm.$emit('update:month', '2027-01')
    await settle()
    expect(wrapper.findComponent(AttendancePanel).props('month')).toBe('2027-01')
    expect(wrapper.findComponent(AttendancePanel).vm).toBe(instance)
    expect(workbenchApi.getWorkbenchMonthSummary).toHaveBeenLastCalledWith({ month: '2027-01' })
  })

  it('今日没有待处理事项时收起右侧栏，今日课表独立占满宽度', async () => {
    workbenchApi.getWorkbenchOverview.mockResolvedValue(
      makeOverview({
        stats: {
          todayLessonCount: 3,
          monthPendingCount: 2,
          todoCount: 0,
          missedCount: 0,
          legacyPendingCount: 0,
          deferredPendingCount: 0,
          pausedStudentCount: 0,
        },
        todos: [],
      }),
    )
    const { wrapper } = await mountWorkbench()
    expect(wrapper.find('.attention-panel-stub').exists()).toBe(false)
    expect(wrapper.find('.wbv-today-grid').classes()).not.toContain('has-aside')
    expect(wrapper.find('.today-lessons-panel-stub').exists()).toBe(true)
  })

  it('学生与课程：路由落到快捷目录', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=students')
    expect(wrapper.find('.students-directory-stub').exists()).toBe(true)
    expect(workbenchApi.getWorkbenchMonthSummary).not.toHaveBeenCalled()
  })

  it('课程明细加载失败展示错误与重试，重试成功后渲染列表', async () => {
    workbenchApi.getWorkbenchMonthLessons.mockRejectedValueOnce(new Error('boom'))
    const { wrapper } = await mountWorkbench('/workbench?view=detail-course')

    expect(wrapper.find('.wbv-error-inset').text()).toContain('课程明细加载失败')
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(false)
    await wrapper.find('.wbv-error-inset button').trigger('click')
    await settle()
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.wbv-error-inset').exists()).toBe(false)
  })

  it('办理课次成功后刷新当前概况与已加载的月度数据', async () => {
    const { wrapper } = await mountWorkbench('/workbench?view=detail-course')
    const beforeOverview = workbenchApi.getWorkbenchOverview.mock.calls.length
    const beforeSummary = workbenchApi.getWorkbenchMonthSummary.mock.calls.length
    const beforeLessons = workbenchApi.getWorkbenchMonthLessons.mock.calls.length

    workbenchApi.getWorkbenchOverview.mockResolvedValueOnce(makeOverview({ todayLessons: [makeLesson({ lessonId: 7 })] }))
    workbenchApi.getWorkbenchMonthLessons.mockResolvedValueOnce(makeMonthData({ total: 20 }))
    wrapper.findComponent(CompleteLessonDialog).vm.$emit('success')
    await settle()

    expect(workbenchApi.getWorkbenchOverview.mock.calls.length).toBe(beforeOverview + 1)
    expect(workbenchApi.getWorkbenchMonthSummary.mock.calls.length).toBe(beforeSummary + 1)
    expect(workbenchApi.getWorkbenchMonthLessons.mock.calls.length).toBe(beforeLessons + 1)
  })
})

describe('views/workbench/WorkbenchView 待处理与漏点抽屉', () => {
  it('打开上月漏点抽屉并保留原有办理入口', async () => {
    const { wrapper } = await mountWorkbench()
    wrapper.findComponent(AttentionPanel).vm.$emit('open-missed')
    await settle()
    expect(wrapper.find('.el-drawer-stub').exists()).toBe(true)
    expect(wrapper.find('.missed-lessons-panel-stub').exists()).toBe(true)

    wrapper.findComponent(MissedLessonsPanel).vm.$emit('partial', makeLesson({ lessonId: 201 }))
    await settle()
    expect(wrapper.findComponent(PartialLessonDialog).props('modelValue')).toBe(true)
  })

  it('「查看本月」跳转月度明细课程，且不重复加载已加载的月份数据', async () => {
    const { wrapper, router } = await mountWorkbench()
    wrapper.findComponent(AttentionPanel).vm.$emit('open-month')
    await settle()
    expect(router.currentRoute.value.query.view).toBe('detail-course')
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(workbenchApi.getWorkbenchMonthSummary).toHaveBeenCalledTimes(1)
  })

  it('标记已转账后刷新 overview 与待处理，关闭确认弹窗', async () => {
    const { wrapper } = await mountWorkbench()
    const todo = makeTodo(3)
    wrapper.findComponent(AttentionPanel).vm.$emit('transfer', todo)
    await settle()
    expect(wrapper.findComponent(OpConfirmDialog).props('modelValue')).toBe(true)

    workbenchApi.getWorkbenchOverview.mockResolvedValueOnce(makeOverview({ todos: [makeTodo(1)] }))
    wrapper.findComponent(OpConfirmDialog).vm.$emit('confirm', { remark: '已核对', attachmentIds: [] })
    await settle()

    expect(billingApi.transferRefundPending).toHaveBeenCalledWith(todo.id, {
      remark: '已核对',
      attachmentIds: [],
    })
    expect(elMessage.success).toHaveBeenCalled()
    expect(wrapper.findComponent(OpConfirmDialog).props('modelValue')).toBe(false)
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(2)
    expect(workbenchApi.getWorkbenchMonthSummary).not.toHaveBeenCalled()
  })
})

describe('views/workbench/WorkbenchView 助手 LESSON_DAILY 引导', () => {
  it('引导本月课次：进入课程明细并定位目标行，清理引导 query', async () => {
    const { wrapper, router } = await mountWorkbench(
      '/workbench?intent=daily&lessonId=101&date=2026-12-10&from=assistant',
    )

    expect(router.currentRoute.value.query).toEqual({ view: 'detail-course', from: 'assistant' })
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.findComponent(CompleteLessonDialog).props('modelValue')).toBe(false)
    expect(wrapper.findComponent(PartialLessonDialog).props('modelValue')).toBe(false)
    expect(wrapper.findComponent(LeaveLessonDialog).props('modelValue')).toBe(false)
    expect(wrapper.findAll('.agent-guided-lesson')).toHaveLength(1)
    expect(wrapper.find('.agent-guided-lesson').attributes('data-lesson-id')).toBe('101')
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' })
    expect(scrollIntoViewMock.mock.instances[0]?.getAttribute('data-lesson-id')).toBe('101')
    expect(useAgentContextStore().snapshot('workbench')).toMatchObject({
      routeName: 'workbench-home',
      lessonId: 101,
    })
  })

  it('引导上月漏点课次：打开漏点抽屉并定位，清理引导 query', async () => {
    lessonApi.getLesson.mockResolvedValue({ lessonId: 201, lessonDate: '2026-11-20' })
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=201&date=2026-11-20')

    expect(router.currentRoute.value.query).toEqual({ view: 'today' })
    expect(wrapper.find('.el-drawer-stub').exists()).toBe(true)
    expect(wrapper.find('.missed-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.findAll('.agent-guided-lesson')).toHaveLength(1)
    expect(wrapper.find('.agent-guided-lesson').attributes('data-lesson-id')).toBe('201')
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' })
  })

  it('引导今日课次：保持今日课程并按 data-lesson-id 定位', async () => {
    lessonApi.getLesson.mockResolvedValue({ lessonId: 7, lessonDate: TODAY })
    const { wrapper, router } = await mountWorkbench(`/workbench?intent=daily&lessonId=7&date=${TODAY}`)

    expect(router.currentRoute.value.query).toEqual({ view: 'today' })
    expect(wrapper.find('.today-lessons-panel-stub').exists()).toBe(true)
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' })
    expect(scrollIntoViewMock.mock.instances[0]?.getAttribute('data-lesson-id')).toBe('7')
  })

  it('引导参数非法：提示且不切视图（留在默认驾驶舱），清理引导 query', async () => {
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=abc&from=assistant')

    expect(elMessage.warning).toHaveBeenCalledWith('引导已失效，请在原页面重新办理')
    expect(lessonApi.getLesson).not.toHaveBeenCalled()
    expect(wrapper.find('cockpit-dashboard-stub').exists()).toBe(true)
    expect(router.currentRoute.value.query).toEqual({ from: 'assistant' })
  })

  it('引导课次不在可查列表：给出提示并清理引导 query', async () => {
    lessonApi.getLesson.mockResolvedValue({ lessonId: 999, lessonDate: '2026-12-10' })
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=999&date=2026-12-10')

    expect(elMessage.info).toHaveBeenCalledWith(
      '该课次不在当前课程明细列表中，请切换到对应日期/列表后，按页面原有按钮办理',
    )
    expect(router.currentRoute.value.query).toEqual({ view: 'detail-course' })
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
  })
})
