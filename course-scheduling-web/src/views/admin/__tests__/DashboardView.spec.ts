import { beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

const dashboardApi = vi.hoisted(() => ({ getDashboardStats: vi.fn(), getDashboardTrend: vi.fn() }))
vi.mock('@/api/dashboard', () => dashboardApi)

const lessonApi = vi.hoisted(() => ({ listLessons: vi.fn() }))
vi.mock('@/api/lesson', () => lessonApi)

const echartsMock = vi.hoisted(() => {
  const instances: Array<{
    setOption: ReturnType<typeof vi.fn>
    clear: ReturnType<typeof vi.fn>
    dispose: ReturnType<typeof vi.fn>
  }> = []
  const init = vi.fn()
  const use = vi.fn()
  return { instances, init, use }
})
vi.mock('echarts/core', () => ({ init: echartsMock.init, use: echartsMock.use }))
vi.mock('echarts/charts', () => ({ LineChart: {}, BarChart: {}, PieChart: {} }))
vi.mock('echarts/components', () => ({ GridComponent: {}, TooltipComponent: {}, LegendComponent: {} }))
vi.mock('echarts/renderers', () => ({ CanvasRenderer: {} }))

import DashboardView from '../DashboardView.vue'
import MonthSwitcher from '@/components/MonthSwitcher.vue'
import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import { useThemeStore } from '@/stores/theme'
import { addMonths, currentMonth } from '@/utils/date'
import type { DashboardStatsVO, DashboardTrendMonthVO, DashboardTrendVO } from '@/types/dashboard'
import type { LessonListItemVO } from '@/types/lesson'

/** 测试用的 CSS 变量替身（用可辨识的标记值证明图表配色来自 getComputedStyle 读取的变量，而非写死色值） */
const LIGHT_VARS: Record<string, string> = {
  '--el-color-primary': 'light-primary',
  '--el-color-success': 'light-success',
  '--el-color-warning': 'light-warning',
  '--el-color-danger': 'light-danger',
  '--el-color-info': 'light-info',
  '--el-text-color-primary': 'light-text-primary',
  '--el-text-color-regular': 'light-text-regular',
  '--el-text-color-secondary': 'light-text-secondary',
  '--el-border-color-light': 'light-border-light',
  '--el-border-color-lighter': 'light-border-lighter',
  '--el-bg-color-overlay': 'light-bg-overlay',
}
const DARK_VARS: Record<string, string> = {
  '--el-color-primary': 'dark-primary',
  '--el-color-success': 'dark-success',
  '--el-color-warning': 'dark-warning',
  '--el-color-danger': 'dark-danger',
  '--el-color-info': 'dark-info',
  '--el-text-color-primary': 'dark-text-primary',
  '--el-text-color-regular': 'dark-text-regular',
  '--el-text-color-secondary': 'dark-text-secondary',
  '--el-border-color-light': 'dark-border-light',
  '--el-border-color-lighter': 'dark-border-lighter',
  '--el-bg-color-overlay': 'dark-bg-overlay',
}

const mockCssVars = (): void => {
  const original = window.getComputedStyle.bind(window)
  vi.spyOn(window, 'getComputedStyle').mockImplementation((el: Element, pseudo?: string | null) => {
    if (el === document.documentElement) {
      const vars = document.documentElement.classList.contains('dark') ? DARK_VARS : LIGHT_VARS
      return { getPropertyValue: (name: string) => vars[name] ?? '' } as unknown as CSSStyleDeclaration
    }
    return original(el, pseudo)
  })
};

const sixMonths = (endMonth: string): string[] => {
  return Array.from({ length: 6 }, (_, i) => addMonths(endMonth, i - 5))
};

const makeStats = (month: string, overrides: Partial<DashboardStatsVO> = {}): DashboardStatsVO => {
  return {
    month,
    scheduledLessonCount: 8,
    completedLessonCount: 5,
    actualIncome: 186000,
    activeStudentCount: 3,
    ...overrides,
  }
};

const makeTrend = (endMonth: string, overrides: Partial<DashboardTrendMonthVO> = {}): DashboardTrendVO => {
  return {
    months: sixMonths(endMonth).map((month) => ({
      month,
      scheduledLessons: 8,
      completedLessons: 5,
      actualIncome: 186000,
      ...overrides,
    })),
  }
};

const makeLesson = (overrides: Partial<LessonListItemVO> = {}): LessonListItemVO => {
  return {
    id: 1,
    studentId: 9,
    studentName: '学生甲',
    subjectId: 1,
    subjectName: '语文',
    courseId: 1,
    lessonDate: '2026-12-05',
    slotId: 1,
    slotName: '上午',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: 90,
    shortMinutes: 0,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    status: 'COMPLETED',
    statusLabel: '已完成',
    pausedPending: false,
    originType: 'NORMAL',
    originTypeLabel: '正常排课',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    deferredFromDate: null,
    billId: null,
    billMonth: null,
    remark: '',
    hasNote: false,
    createdAt: '2026-12-01 10:00:00',
    updatedAt: '2026-12-01 10:00:00',
    ...overrides,
  }
};

const lessonsPage = (list: LessonListItemVO[]) => {
  return { list, total: list.length, page: 1, size: 100 }
};

const mountView = () => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const wrapper = mount(DashboardView, {
    global: {
      plugins: [pinia, ElementPlus],
      stubs: { ElTable: ElTableStub, ElTableColumn: ElTableColumnStub },
    },
  })
  return { wrapper, pinia }
};

beforeEach(() => {
  vi.restoreAllMocks()
  localStorage.clear()
  document.documentElement.classList.remove('dark')

  echartsMock.instances.length = 0
  echartsMock.init.mockReset()
  echartsMock.init.mockImplementation(() => {
    const instance = { setOption: vi.fn(), clear: vi.fn(), dispose: vi.fn() }
    echartsMock.instances.push(instance)
    return instance
  })
  echartsMock.use.mockClear()

  dashboardApi.getDashboardStats.mockReset()
  dashboardApi.getDashboardTrend.mockReset()
  lessonApi.listLessons.mockReset()

  dashboardApi.getDashboardStats.mockImplementation(async (month: string) => makeStats(month))
  dashboardApi.getDashboardTrend.mockImplementation(async (endMonth: string) => makeTrend(endMonth))
  lessonApi.listLessons.mockResolvedValue(lessonsPage([makeLesson()]))

  mockCssVars()
})

describe('views/admin/DashboardView', () => {
  it('进入首页并行请求 stats / trend / 当月课次，渲染四项指标、最近课次与四张图表', async () => {
    const { wrapper } = mountView()
    await flushPromises()

    const month = currentMonth()
    expect(dashboardApi.getDashboardStats).toHaveBeenCalledWith(month)
    expect(dashboardApi.getDashboardTrend).toHaveBeenCalledWith(month)
    expect(lessonApi.listLessons).toHaveBeenCalledWith({ month, page: 1, size: 100 })

    const statText = wrapper.findAll('.stat').map((el) => el.text())
    expect(statText[0]).toContain('8')
    expect(statText[1]).toContain('5')
    expect(statText[2]).toContain('¥1,860')
    expect(statText[3]).toContain('3')

    expect(wrapper.find('.el-table__row').text()).toContain('学生甲')

    expect(echartsMock.init).toHaveBeenCalledTimes(4)
    expect(echartsMock.instances).toHaveLength(4)
    for (const instance of echartsMock.instances) {
      expect(instance.setOption).toHaveBeenCalledTimes(1)
    }
    const lessonsOption = echartsMock.instances[0].setOption.mock.calls[0][0]
    expect(lessonsOption.xAxis.data).toEqual(sixMonths(month))
    expect(lessonsOption.series[0].data).toEqual([8, 8, 8, 8, 8, 8])
    expect(lessonsOption.series[1].data).toEqual([5, 5, 5, 5, 5, 5])
    // 有数据时不显示空态覆盖
    expect(wrapper.find('.chart-empty').exists()).toBe(false)
    expect(wrapper.find('.error-panel').exists()).toBe(false)
  })

  it('切换月份时四项指标、四张图表与最近课次同步刷新', async () => {
    const { wrapper } = mountView()
    await flushPromises()

    const nextMonth = addMonths(currentMonth(), -1)
    dashboardApi.getDashboardStats.mockImplementation(async (month: string) =>
      makeStats(month, { scheduledLessonCount: 12, completedLessonCount: 9, actualIncome: 250000, activeStudentCount: 4 }),
    )
    dashboardApi.getDashboardTrend.mockImplementation(async (endMonth: string) =>
      makeTrend(endMonth, { scheduledLessons: 12, completedLessons: 9, actualIncome: 250000 }),
    )
    lessonApi.listLessons.mockResolvedValue(
      lessonsPage([makeLesson({ id: 2, studentName: '学生乙', lessonDate: '2026-11-08' })]),
    )

    wrapper.findComponent(MonthSwitcher).vm.$emit('update:modelValue', nextMonth)
    await flushPromises()

    expect(dashboardApi.getDashboardStats).toHaveBeenLastCalledWith(nextMonth)
    expect(dashboardApi.getDashboardTrend).toHaveBeenLastCalledWith(nextMonth)
    expect(lessonApi.listLessons).toHaveBeenLastCalledWith({ month: nextMonth, page: 1, size: 100 })

    const statText = wrapper.findAll('.stat').map((el) => el.text())
    expect(statText[0]).toContain('12')
    expect(statText[1]).toContain('9')
    expect(statText[2]).toContain('¥2,500')
    expect(wrapper.find('.el-table__row').text()).toContain('学生乙')
    expect(wrapper.find('.el-table__row').text()).not.toContain('学生甲')

    // 复用已有实例重绘，不重复 init
    expect(echartsMock.init).toHaveBeenCalledTimes(4)
    expect(echartsMock.instances[0].setOption).toHaveBeenCalledTimes(2)
    const refreshed = echartsMock.instances[0].setOption.mock.calls[1][0]
    expect(refreshed.xAxis.data).toEqual(sixMonths(nextMonth))
    expect(refreshed.series[0].data).toEqual([12, 12, 12, 12, 12, 12])
  })

  it('空月份不画 0 值图：展示空态说明，四项指标显示 0', async () => {
    dashboardApi.getDashboardStats.mockResolvedValue(
      makeStats(currentMonth(), {
        scheduledLessonCount: 0,
        completedLessonCount: 0,
        actualIncome: 0,
        activeStudentCount: 0,
      }),
    )
    dashboardApi.getDashboardTrend.mockImplementation(async (endMonth: string) =>
      makeTrend(endMonth, { scheduledLessons: 0, completedLessons: 0, actualIncome: 0 }),
    )
    lessonApi.listLessons.mockResolvedValue(lessonsPage([]))

    const { wrapper } = mountView()
    await flushPromises()

    const statText = wrapper.findAll('.stat').map((el) => el.text())
    expect(statText[0]).toContain('0')
    expect(statText[1]).toContain('0')
    expect(statText[2]).toContain('¥0')
    expect(statText[3]).toContain('0')

    for (const instance of echartsMock.instances) {
      expect(instance.setOption).not.toHaveBeenCalled()
      expect(instance.clear).toHaveBeenCalledTimes(1)
    }
    expect(wrapper.findAll('.chart-empty')).toHaveLength(4)
    expect(wrapper.text()).toContain('近 6 个月暂无排课与完成数据')
    expect(wrapper.text()).toContain('近 6 个月暂无实收数据')
    expect(wrapper.text()).toContain('本月暂无课次')
  })

  it('趋势请求失败时清空指标 / 图表 / 最近课次，展示失败说明与重试入口，重试成功后恢复', async () => {
    const { wrapper } = mountView()
    await flushPromises()
    expect(wrapper.find('.el-table__row').text()).toContain('学生甲')

    const nextMonth = addMonths(currentMonth(), -1)
    dashboardApi.getDashboardTrend.mockRejectedValueOnce(new Error('trend failed'))
    lessonApi.listLessons.mockResolvedValue(
      lessonsPage([makeLesson({ id: 3, studentName: '学生丙' })]),
    )

    wrapper.findComponent(MonthSwitcher).vm.$emit('update:modelValue', nextMonth)
    await flushPromises()

    // 失败态：不保留上一个查询条件的数据
    const errorPanel = wrapper.find('.error-panel')
    expect(errorPanel.exists()).toBe(true)
    expect(errorPanel.text()).toContain('首页数据加载失败')
    expect(errorPanel.text()).toContain('重试')
    expect(wrapper.findAll('.stat').map((el) => el.text()).every((text) => text.includes('—'))).toBe(true)
    expect(wrapper.find('.el-table__row').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('学生甲')
    expect(wrapper.find('.chart-canvas').exists()).toBe(false)
    for (const instance of echartsMock.instances) {
      expect(instance.dispose).toHaveBeenCalled()
    }

    // 重试成功：重新拉取并重建图表
    dashboardApi.getDashboardTrend.mockImplementation(async (endMonth: string) => makeTrend(endMonth))
    const retryButton = wrapper.findAll('button').find((button) => button.text() === '重试')
    expect(retryButton).toBeDefined()
    await retryButton!.trigger('click')
    await flushPromises()

    expect(wrapper.find('.error-panel').exists()).toBe(false)
    expect(wrapper.find('.el-table__row').text()).toContain('学生丙')
    expect(dashboardApi.getDashboardTrend).toHaveBeenLastCalledWith(nextMonth)
    expect(echartsMock.init).toHaveBeenCalledTimes(8)
    expect(wrapper.findAll('.chart-canvas')).toHaveLength(4)
  })

  it('请求序号防竞态：慢的旧响应不覆盖新月份的指标、图表与最近课次', async () => {
    const monthNow = currentMonth()
    const prev = addMonths(monthNow, -1)
    let resolveStats!: (value: DashboardStatsVO) => void
    let resolveTrend!: (value: DashboardTrendVO) => void
    let resolveLessons!: (value: ReturnType<typeof lessonsPage>) => void

    dashboardApi.getDashboardStats
      .mockImplementationOnce(() => new Promise<DashboardStatsVO>((resolve) => { resolveStats = resolve }))
      .mockImplementation(async (month: string) => makeStats(month, { scheduledLessonCount: 12 }))
    dashboardApi.getDashboardTrend
      .mockImplementationOnce(() => new Promise<DashboardTrendVO>((resolve) => { resolveTrend = resolve }))
      .mockImplementation(async (endMonth: string) => makeTrend(endMonth))
    lessonApi.listLessons
      .mockImplementationOnce(() => new Promise<ReturnType<typeof lessonsPage>>((resolve) => { resolveLessons = resolve }))
      .mockResolvedValue(lessonsPage([makeLesson({ id: 5, studentName: '学生乙' })]))

    const { wrapper } = mountView()
    wrapper.findComponent(MonthSwitcher).vm.$emit('update:modelValue', prev)
    await flushPromises()

    expect(wrapper.findAll('.stat').map((el) => el.text())[0]).toContain('12')
    expect(wrapper.find('.el-table__row').text()).toContain('学生乙')

    // 旧月份（第一个请求）的慢响应后到，应被丢弃
    resolveStats(makeStats(monthNow, { scheduledLessonCount: 99 }))
    resolveTrend(makeTrend(monthNow, { scheduledLessons: 99 }))
    resolveLessons(lessonsPage([makeLesson({ id: 6, studentName: '旧响应' })]))
    await flushPromises()

    const statText = wrapper.findAll('.stat').map((el) => el.text())
    expect(statText[0]).toContain('12')
    expect(statText[0]).not.toContain('99')
    expect(wrapper.text()).not.toContain('旧响应')
    expect(wrapper.find('.el-table__row').text()).toContain('学生乙')
    expect(echartsMock.instances[0].setOption).toHaveBeenCalledTimes(1)
  })

  it('首页顶部平铺挂载新手指引卡片，不提供弹窗入口', async () => {
    const { wrapper } = mountView()
    await flushPromises()

    expect(wrapper.findComponent({ name: 'OnboardingChecklist' }).exists()).toBe(true)
    expect(wrapper.find('.sched-bar .guide-entry').exists()).toBe(false)
    expect(wrapper.find('.guide-dialog-stub').exists()).toBe(false)
  })

  it('主题切换后图表配色从 CSS 变量重新派生并重绘（复用实例）', async () => {
    // 默认主题已改为深色；本用例从浅色出发验证切换重绘，显式从浅色起
    localStorage.setItem('css-ui-theme', 'light')
    mountView()
    await flushPromises()

    const lightOption = echartsMock.instances[0].setOption.mock.calls[0][0]
    expect(lightOption.color).toEqual([LIGHT_VARS['--el-color-primary'], LIGHT_VARS['--el-color-success']])

    const themeStore = useThemeStore()
    themeStore.toggle()
    await nextTick()
    await flushPromises()

    expect(document.documentElement.classList.contains('dark')).toBe(true)
    expect(echartsMock.init).toHaveBeenCalledTimes(4)
    expect(echartsMock.instances[0].setOption).toHaveBeenCalledTimes(2)
    const darkOption = echartsMock.instances[0].setOption.mock.calls[1][0]
    expect(darkOption.color).toEqual([DARK_VARS['--el-color-primary'], DARK_VARS['--el-color-success']])
    // 饼图配色同样来自当前主题变量
    const pieOption = echartsMock.instances[2].setOption.mock.calls.at(-1)![0]
    expect(pieOption.series[0].data[0].itemStyle.color).toBe(DARK_VARS['--el-color-success'])
  })
})
