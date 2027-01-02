import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'

const router = vi.hoisted(() => ({ push: vi.fn() }))
vi.mock('vue-router', () => ({ useRouter: () => router }))

import StatusDonut from '../StatusDonut.vue'
import TodayTimeline from '../TodayTimeline.vue'
import TodoStack from '../TodoStack.vue'
import WeekBars from '../WeekBars.vue'
import type { RefundPendingVO } from '@/types/billing'
import type { WorkbenchLessonVO, WorkbenchStatsVO } from '@/types/workbench'

const makeLesson = (overrides: Partial<WorkbenchLessonVO> = {}): WorkbenchLessonVO => {
  return {
    lessonId: 11,
    studentId: 3,
    studentName: '小明',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: '2027-01-05',
    slotName: '16:00-18:00',
    slotStart: '16:00:00',
    slotEnd: '18:00:00',
    plannedMinutes: 120,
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

const makePending = (overrides: Partial<RefundPendingVO> = {}): RefundPendingVO => {
  return {
    id: 21,
    studentId: 3,
    studentName: '小明',
    sourceLessonId: 5,
    sourceMonth: '2026-12',
    sourceLessonDate: '2026-12-18',
    subjectId: 1,
    subjectName: '语文',
    shortMinutes: 30,
    plannedMinutes: 120,
    amount: 2500,
    status: 'PENDING',
    statusLabel: '待转账',
    processedAt: null,
    remark: '',
    createdAt: '2026-12-19 10:00:00',
    ...overrides,
  }
};

const makeStats = (overrides: Partial<WorkbenchStatsVO> = {}): WorkbenchStatsVO => {
  return {
    todayLessonCount: 2,
    monthPendingCount: 4,
    todoCount: 1,
    missedCount: 2,
    legacyPendingCount: 1,
    deferredPendingCount: 3,
    pausedStudentCount: 1,
    ...overrides,
  }
};

describe('views/workbench/cockpit/StatusDonut', () => {
  const segments = [
    { label: '已完成', value: 12, color: '#2b62e6' },
    { label: '待上课', value: 4, color: '#00b42a' },
    { label: '已取消', value: 0, color: '#86909c' },
  ]

  it('加载中与无数据时展示可读空态，不伪造图形', () => {
    const loading = mount(StatusDonut, { props: { segments, total: 16, loading: true } })
    expect(loading.text()).toContain('加载中…')
    expect(loading.find('svg').exists()).toBe(false)

    const empty = mount(StatusDonut, { props: { segments: [], total: 0 } })
    expect(empty.text()).toContain('本月暂无课次')
    expect(empty.find('svg').exists()).toBe(false)
  })

  it('有数据时渲染三段弧、中心总数与图例', () => {
    const wrapper = mount(StatusDonut, { props: { segments, total: 16 } })
    expect(wrapper.find('svg').exists()).toBe(true)
    expect(wrapper.findAll('circle.donut-arc')).toHaveLength(3)
    expect(wrapper.find('.donut-total').text()).toBe('16')
    const legend = wrapper.findAll('.donut-legend li')
    expect(legend).toHaveLength(3)
    expect(legend[0].text()).toContain('已完成')
    expect(legend[0].text()).toContain('12')
    expect(legend[1].text()).toContain('待上课')
    expect(legend[1].text()).toContain('4')
  })
})

describe('views/workbench/cockpit/WeekBars', () => {
  it('加载中与空序列展示空态', () => {
    const loading = mount(WeekBars, { props: { data: [], loading: true } })
    expect(loading.text()).toContain('加载中…')
    const empty = mount(WeekBars, { props: { data: [] } })
    expect(empty.text()).toContain('暂无趋势数据')
    const allZero = mount(WeekBars, { props: { data: [{ label: '12月', value: 0 }] } })
    expect(allZero.text()).toContain('暂无趋势数据')
  })

  it('按最大值计算柱高，本月柱带高亮样式与 title 提示', () => {
    const wrapper = mount(WeekBars, {
      props: {
        data: [
          { label: '11月', value: 4 },
          { label: '12月', value: 8, current: true },
        ],
      },
    })
    const cols = wrapper.findAll('.s-col')
    expect(cols).toHaveLength(2)
    expect(cols[0].attributes('title')).toBe('11月 已完成 4 节')
    expect(cols[1].attributes('title')).toBe('12月 已完成 8 节')
    expect(cols[0].find('.s-bar').attributes('style')).toContain('height: 50%')
    expect(cols[1].find('.s-bar').attributes('style')).toContain('height: 100%')
    expect(cols[1].find('.s-bar').classes()).toContain('s-current')
    expect(cols[0].find('.s-bar').classes()).not.toContain('s-current')
  })
})

describe('views/workbench/cockpit/TodayTimeline', () => {
  it('无课次时展示空态并可跳去排课', async () => {
    const wrapper = mount(TodayTimeline, { props: { lessons: [], date: '2027-01-05' } })
    expect(wrapper.text()).toContain('今日暂无课次')
    await wrapper.find('button.tl-link').trigger('click')
    expect(wrapper.emitted('open-today')).toHaveLength(1)
  })

  it('加载中不渲染空态文案', () => {
    const wrapper = mount(TodayTimeline, { props: { lessons: [], date: '2027-01-05', loading: true } })
    expect(wrapper.text()).toContain('加载中…')
    expect(wrapper.text()).not.toContain('今日暂无课次')
  })

  it('渲染时间、学生、学科时段、状态 pill 与顺延标记，点击行发出 open-today', async () => {
    const wrapper = mount(TodayTimeline, {
      props: {
        lessons: [
          makeLesson(),
          makeLesson({
            lessonId: 12,
            studentName: '小红',
            slotStart: '18:00:00',
            status: 'COMPLETED',
            statusLabel: '已完成',
            isMakeup: true,
          }),
        ],
        date: '2027-01-05',
      },
    })
    const rows = wrapper.findAll('.tl-row')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('16:00')
    expect(rows[0].text()).toContain('小明')
    expect(rows[0].text()).toContain('语文 · 16:00-18:00')
    expect(rows[0].find('.status-pill').classes()).toContain('primary')
    expect(rows[1].text()).toContain('顺延')
    expect(rows[1].find('.status-pill').classes()).toContain('success')
    expect(wrapper.find('.tl-date').text()).toBe('1 月 5 日 · 周二')

    await rows[0].trigger('click')
    expect(wrapper.emitted('open-today')).toHaveLength(1)
  })
})

describe('views/workbench/cockpit/TodoStack', () => {
  beforeEach(() => {
    router.push.mockClear()
  })

  it('无任何待办时展示已清空文案', () => {
    const wrapper = mount(TodoStack, {
      props: { todos: [], stats: makeStats({ missedCount: 0, legacyPendingCount: 0, deferredPendingCount: 0, pausedStudentCount: 0, monthPendingCount: 0 }) },
    })
    expect(wrapper.text()).toContain('待办已清空，节奏很稳')
  })

  it('按资金 / 影响收入 / 排程三层分组并展示条目', () => {
    const wrapper = mount(TodoStack, { props: { todos: [makePending()], stats: makeStats() } })
    const titles = wrapper.findAll('.todo-title').map((t) => t.text())
    expect(titles[0]).toContain('资金待办')
    expect(titles[1]).toContain('影响收入')
    expect(titles[2]).toContain('排程')
    const text = wrapper.text()
    expect(text).toContain('小明 待转账')
    expect(text).toContain('¥25')
    expect(text).toContain('上月漏记 2 节')
    expect(text).toContain('历史遗留待上课 1 节')
    expect(text).toContain('顺延待补 3 节')
    expect(text).toContain('停课待复课 1 人')
    expect(text).toContain('本月待上课 4 节')
  })

  it('点击条目跳转对应处理页', async () => {
    const wrapper = mount(TodoStack, { props: { todos: [makePending()], stats: makeStats() } })
    const items = wrapper.findAll('button.todo-item')
    await items[0].trigger('click')
    expect(router.push).toHaveBeenCalledWith('/admin/refunds')
    await items[1].trigger('click')
    expect(router.push).toHaveBeenCalledWith('/workbench?view=missed')
    await items[2].trigger('click')
    expect(router.push).toHaveBeenCalledWith('/workbench?view=detail-attendance')
  })
})
