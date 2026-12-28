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
}))
const billingApi = vi.hoisted(() => ({ transferRefundPending: vi.fn() }))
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

import WorkbenchView from '../WorkbenchView.vue'
import { useAgentContextStore } from '@/stores/agentContext'
import type { RefundPendingVO } from '@/types/billing'
import type {
  WorkbenchLessonVO,
  WorkbenchMissedLessonsVO,
  WorkbenchMonthLessonsVO,
  WorkbenchOverviewVO,
} from '@/types/workbench'

/* ------------------------------ Element Plus / 子组件替身 ------------------------------ */
const ElTabs = defineComponent({
  name: 'ElTabs',
  props: { modelValue: String, lazy: Boolean },
  emits: ['update:modelValue'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-tabs' }, slots.default?.())
  },
})

const ElTabPane = defineComponent({
  name: 'ElTabPane',
  props: { name: String, label: String, lazy: Boolean },
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'el-tab-pane', 'data-name': props.name }, [
        h('div', { class: 'el-tab-pane-label' }, slots.label?.()),
        h('div', { class: 'el-tab-pane-body' }, slots.default?.()),
      ])
  },
})

const ElButton = defineComponent({
  name: 'ElButton',
  props: { type: String, size: String, text: Boolean, link: Boolean, loading: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h('button', { class: 'el-button', 'data-type': props.type, onClick: () => emit('click') }, slots.default?.())
  },
})

const ElCard = defineComponent({
  name: 'ElCard',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-card' }, slots.default?.())
  },
})

const ElStatistic = defineComponent({
  name: 'ElStatistic',
  props: { title: String, value: [Number, String], suffix: String },
  setup(props) {
    return () => h('div', { class: 'el-statistic', 'data-title': props.title }, [String(props.value), props.suffix ?? ''])
  },
})

const ElProgress = defineComponent({
  name: 'ElProgress',
  props: { percentage: Number },
  setup(props) {
    return () => h('div', { class: 'el-progress', 'data-percentage': String(props.percentage) })
  },
})

const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon' }, slots.default?.())
  },
})

const TodayLessonsPanel = defineComponent({
  name: 'TodayLessonsPanel',
  props: { guidedLessonId: Number },
  setup(props) {
    return () =>
      h('div', { class: 'today-lessons-panel-stub' }, [
        props.guidedLessonId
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

const TodoPanel = defineComponent({
  name: 'TodoPanel',
  emits: ['open-missed', 'transfer'],
  setup() {
    return () => h('div', { class: 'todo-panel-stub' })
  },
})

function makeDialogStub(name: string, className: string, emitsList: string[]) {
  return defineComponent({
    name,
    props: { modelValue: Boolean },
    emits: emitsList,
    setup(props) {
      return () => h('div', { class: className, 'data-visible': String(props.modelValue) })
    },
  })
}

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
const OpConfirmDialog = makeDialogStub('OpConfirmDialog', 'op-confirm-dialog-stub', [
  'update:modelValue',
  'confirm',
])

/* ------------------------------ 测试数据 ------------------------------ */
const TODAY = '2026-12-25'
const MONTH = '2026-12'
const PREV_MONTH = '2026-11'

function makeLesson(overrides: Partial<WorkbenchLessonVO> = {}): WorkbenchLessonVO {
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
}

function makeTodo(id: number): RefundPendingVO {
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
}

function makeOverview(overrides: Partial<WorkbenchOverviewVO> = {}): WorkbenchOverviewVO {
  return {
    date: TODAY,
    month: MONTH,
    stats: { todayLessonCount: 3, monthPendingCount: 4, todoCount: 2, missedCount: 5 },
    todayLessons: [
      makeLesson({ lessonId: 7 }),
      makeLesson({ lessonId: 8, status: 'COMPLETED', statusLabel: '已完成', actualMinutes: 90, operable: false }),
      makeLesson({ lessonId: 9 }),
    ],
    todos: [makeTodo(1), makeTodo(2)],
    ...overrides,
  }
}

function makeMonthData(overrides: Partial<WorkbenchMonthLessonsVO> = {}): WorkbenchMonthLessonsVO {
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
}

function makeMissedData(overrides: Partial<WorkbenchMissedLessonsVO> = {}): WorkbenchMissedLessonsVO {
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
}

/* ------------------------------ 挂载辅助 ------------------------------ */
let activeWrapper: VueWrapper | null = null
let scrollIntoViewMock = vi.fn()

async function settle(): Promise<void> {
  for (let i = 0; i < 5; i += 1) {
    await flushPromises()
    await nextTick()
  }
}

async function mountWorkbench(path = '/workbench') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/workbench', name: 'workbench-home', component: { render: () => h('div') } }],
  })
  await router.push(path)
  await router.isReady()

  const wrapper = mount(WorkbenchView, {
    attachTo: document.body,
    global: {
      plugins: [pinia, router],
      components: { ElTabs, ElTabPane, ElCard, ElButton, ElStatistic, ElProgress, ElIcon },
      stubs: {
        TodayLessonsPanel,
        MonthLessonsPanel,
        MissedLessonsPanel,
        TodoPanel,
        CompleteLessonDialog,
        PartialLessonDialog,
        LeaveLessonDialog,
        OpConfirmDialog,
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
}

function badgeNumbers(wrapper: VueWrapper): string[] {
  return wrapper.findAll('.el-tab-pane-label .num').map((el) => el.text())
}

beforeEach(() => {
  localStorage.clear()
  scrollIntoViewMock = vi.fn()
  HTMLElement.prototype.scrollIntoView = scrollIntoViewMock as unknown as typeof HTMLElement.prototype.scrollIntoView
  for (const fn of Object.values(elMessage)) fn.mockClear()
  subjectApi.listSubjects.mockReset().mockResolvedValue([])
  workbenchApi.getWorkbenchOverview.mockReset().mockResolvedValue(makeOverview())
  workbenchApi.getWorkbenchMonthLessons.mockReset().mockResolvedValue(makeMonthData())
  workbenchApi.getWorkbenchMissedLessons.mockReset().mockResolvedValue(makeMissedData())
  billingApi.transferRefundPending.mockReset().mockResolvedValue(null)
  lessonApi.getLesson.mockReset().mockResolvedValue({ lessonId: 101, lessonDate: '2026-12-10' })
})

afterEach(() => {
  activeWrapper?.unmount()
  activeWrapper = null
})

describe('views/workbench/WorkbenchView 三视图菜单', () => {
  it('默认进入「今日」视图：只拉 overview，展示今日指标/课表/待办与唯一主操作', async () => {
    const { wrapper } = await mountWorkbench()

    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('today')
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMonthLessons).not.toHaveBeenCalled()
    expect(workbenchApi.getWorkbenchMissedLessons).not.toHaveBeenCalled()
    expect(badgeNumbers(wrapper)).toEqual(['2', '—', '5'])
    expect(wrapper.find('.wb-metrics').exists()).toBe(true)
    expect(wrapper.find('.today-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.todo-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(false)
    expect(wrapper.find('.missed-lessons-panel-stub').exists()).toBe(false)
    expect(wrapper.findAll('.wb-metric-actions button[data-type="primary"]')).toHaveLength(1)
  })

  it('切换「本月排课」/「上月漏点」：仅呈现当前视图内容，角标与列表总数一致', async () => {
    const { wrapper } = await mountWorkbench()
    const tabs = wrapper.findComponent(ElTabs)

    tabs.vm.$emit('update:modelValue', 'month')
    await settle()
    expect(tabs.props('modelValue')).toBe('month')
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMissedLessons).not.toHaveBeenCalled()
    expect(badgeNumbers(wrapper)).toEqual(['2', '12', '5'])
    expect(wrapper.find('.wb-metrics').exists()).toBe(false)
    expect(wrapper.find('.today-lessons-panel-stub').exists()).toBe(false)
    expect(wrapper.find('.todo-panel-stub').exists()).toBe(false)
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.missed-lessons-panel-stub').exists()).toBe(false)

    tabs.vm.$emit('update:modelValue', 'missed')
    await settle()
    expect(tabs.props('modelValue')).toBe('missed')
    expect(workbenchApi.getWorkbenchMissedLessons).toHaveBeenCalledTimes(1)
    expect(badgeNumbers(wrapper)).toEqual(['2', '12', '8'])
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(false)
    expect(wrapper.find('.missed-lessons-panel-stub').exists()).toBe(true)
  })

  it('按需加载：首次切视图各拉一次，来回切换不重复请求', async () => {
    const { wrapper } = await mountWorkbench()
    const tabs = wrapper.findComponent(ElTabs)

    for (const view of ['month', 'missed', 'month', 'today', 'missed', 'today']) {
      tabs.vm.$emit('update:modelValue', view)
      await settle()
    }
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMissedLessons).toHaveBeenCalledTimes(1)
  })

  it('待办漏点入口切到「上月漏点」，办理成功后刷新 overview 与已加载视图并同步角标', async () => {
    const { wrapper } = await mountWorkbench()
    wrapper.findComponent(TodoPanel).vm.$emit('open-missed')
    await settle()
    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('missed')

    wrapper.findComponent(ElTabs).vm.$emit('update:modelValue', 'month')
    await settle()
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledTimes(1)

    workbenchApi.getWorkbenchOverview.mockResolvedValueOnce(
      makeOverview({ todayLessons: [makeLesson({ lessonId: 7 })] }),
    )
    workbenchApi.getWorkbenchMonthLessons.mockResolvedValueOnce(makeMonthData({ total: 20 }))
    workbenchApi.getWorkbenchMissedLessons.mockResolvedValueOnce(makeMissedData({ total: 9 }))
    wrapper.findComponent(CompleteLessonDialog).vm.$emit('success')
    await settle()

    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(2)
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledTimes(2)
    expect(workbenchApi.getWorkbenchMissedLessons).toHaveBeenCalledTimes(2)
    expect(badgeNumbers(wrapper)).toEqual(['1', '20', '9'])
  })

  it('标记已转账后仅刷新 overview 与已加载视图，关闭确认弹窗', async () => {
    const { wrapper } = await mountWorkbench()
    const todo = makeTodo(3)
    wrapper.findComponent(TodoPanel).vm.$emit('transfer', todo)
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
    expect(workbenchApi.getWorkbenchMonthLessons).not.toHaveBeenCalled()
    expect(workbenchApi.getWorkbenchMissedLessons).not.toHaveBeenCalled()
  })

  it('月度加载失败展示错误与重试入口，重试成功后渲染列表', async () => {
    const { wrapper } = await mountWorkbench()
    workbenchApi.getWorkbenchMonthLessons.mockRejectedValueOnce(new Error('boom'))
    wrapper.findComponent(ElTabs).vm.$emit('update:modelValue', 'month')
    await settle()

    expect(wrapper.find('.wb-view-error').text()).toContain('本月排课加载失败')
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(false)
    await wrapper.find('.wb-view-error button').trigger('click')
    await settle()
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.wb-view-error').exists()).toBe(false)
  })

  it('点击「处理今日课程」滚动定位到今日课表区域', async () => {
    const { wrapper } = await mountWorkbench()
    await wrapper.findAll('.wb-metric-actions button')[0].trigger('click')
    await settle()
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'start' })
  })
})

describe('views/workbench/WorkbenchView 助手 LESSON_DAILY 引导', () => {
  it('引导本月课次：切到「本月排课」并按类定位，不打开办理弹窗，清理引导 query', async () => {
    const { wrapper, router } = await mountWorkbench(
      '/workbench?intent=daily&lessonId=101&date=2026-12-10&from=assistant',
    )

    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('month')
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.month-lessons-panel-stub').exists()).toBe(true)
    expect(wrapper.find('.wb-metrics').exists()).toBe(false)
    expect(workbenchApi.getWorkbenchMonthLessons).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMissedLessons).not.toHaveBeenCalled()
    expect(wrapper.findComponent(CompleteLessonDialog).props('modelValue')).toBe(false)
    expect(wrapper.findComponent(PartialLessonDialog).props('modelValue')).toBe(false)
    expect(wrapper.findComponent(LeaveLessonDialog).props('modelValue')).toBe(false)
    expect(wrapper.findAll('.agent-guided-lesson')).toHaveLength(1)
    expect(wrapper.find('.agent-guided-lesson').attributes('data-lesson-id')).toBe('101')
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' })
    expect(scrollIntoViewMock.mock.instances[0]?.getAttribute('data-lesson-id')).toBe('101')
    expect(router.currentRoute.value.query).toEqual({ from: 'assistant' })
    expect(useAgentContextStore().snapshot('workbench')).toMatchObject({
      routeName: 'workbench-home',
      lessonId: 101,
    })
  })

  it('引导上月漏点课次：切到「上月漏点」并定位，清理引导 query', async () => {
    lessonApi.getLesson.mockResolvedValue({ lessonId: 201, lessonDate: '2026-11-20' })
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=201&date=2026-11-20')

    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('missed')
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.missed-lessons-panel-stub').exists()).toBe(true)
    expect(workbenchApi.getWorkbenchMissedLessons).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMonthLessons).not.toHaveBeenCalled()
    expect(wrapper.findAll('.agent-guided-lesson')).toHaveLength(1)
    expect(wrapper.find('.agent-guided-lesson').attributes('data-lesson-id')).toBe('201')
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' })
    expect(scrollIntoViewMock.mock.instances[0]?.getAttribute('data-lesson-id')).toBe('201')
    expect(router.currentRoute.value.query).toEqual({})
  })

  it('引导今日课次：保持「今日」视图并按 data-lesson-id 定位', async () => {
    lessonApi.getLesson.mockResolvedValue({ lessonId: 7, lessonDate: TODAY })
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=7&date=' + TODAY)

    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('today')
    expect(wrapper.find('.wb-metrics').exists()).toBe(true)
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(workbenchApi.getWorkbenchMonthLessons).not.toHaveBeenCalled()
    expect(workbenchApi.getWorkbenchMissedLessons).not.toHaveBeenCalled()
    expect(scrollIntoViewMock).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' })
    expect(scrollIntoViewMock.mock.instances[0]?.getAttribute('data-lesson-id')).toBe('7')
    expect(router.currentRoute.value.query).toEqual({})
  })

  it('引导参数非法：提示且不切视图，清理引导 query', async () => {
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=abc&from=assistant')

    expect(elMessage.warning).toHaveBeenCalledWith('引导已失效，请在原页面重新办理')
    expect(lessonApi.getLesson).not.toHaveBeenCalled()
    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('today')
    expect(router.currentRoute.value.query).toEqual({ from: 'assistant' })
  })

  it('引导课次不在可查列表：给出提示、不切视图并清理引导 query', async () => {
    lessonApi.getLesson.mockResolvedValue({ lessonId: 999, lessonDate: '2026-12-10' })
    const { wrapper, router } = await mountWorkbench('/workbench?intent=daily&lessonId=999&date=2026-12-10')

    expect(elMessage.info).toHaveBeenCalledWith(
      '该课次不在当前日期或列表中，请切换到对应日期/列表后，按页面原有按钮办理',
    )
    expect(wrapper.findComponent(ElTabs).props('modelValue')).toBe('today')
    expect(wrapper.find('.wb-metrics').exists()).toBe(true)
    expect(workbenchApi.getWorkbenchOverview).toHaveBeenCalledTimes(1)
    expect(router.currentRoute.value.query).toEqual({})
  })
})
