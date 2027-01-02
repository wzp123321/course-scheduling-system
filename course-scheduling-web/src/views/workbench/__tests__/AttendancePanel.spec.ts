import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { AttendanceLessonVO, AttendanceMonthVO } from '@/types/workbench'

const workbenchApi = vi.hoisted(() => ({ getWorkbenchAttendance: vi.fn() }))
vi.mock('@/api/workbench', () => workbenchApi)
vi.mock('@/api/request', () => ({
  cleanParams: (params: Record<string, unknown>) =>
    Object.fromEntries(Object.entries(params).filter(([, value]) => value !== undefined && value !== null && value !== '')),
}))

import AttendancePanel from '../components/AttendancePanel.vue'

const ElButton = defineComponent({
  name: 'ElButton',
  emits: ['click'],
  setup(_, { slots, emit }) {
    return () => h('button', { onClick: (event: MouseEvent) => emit('click', event) }, slots.default?.())
  },
})
const ElDatePicker = defineComponent({ name: 'ElDatePicker', render: () => h('div') })
const ElImage = defineComponent({ name: 'ElImage', render: () => h('div') })
const ElDrawer = defineComponent({
  name: 'ElDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue', 'closed'],
  setup(props, { slots }) {
    return () => h('div', { class: 'drawer-stub' }, props.modelValue ? slots.default?.() : undefined)
  },
})
const AttendanceDetailStub = defineComponent({
  name: 'AttendanceDetailStub',
  props: { item: Object },
  setup(props) {
    return () => {
      const item = props.item as AttendanceLessonVO
      return h('div', { class: 'attendance-detail-stub' }, `${item.lesson.id} ${item.reason.typeLabel ?? ''}`)
    }
  },
})
const row = (
  lesson: Record<string, unknown>,
  reason: Partial<AttendanceLessonVO['reason']> = {},
): AttendanceLessonVO => {
  return {
    lesson: {
      id: 0,
      studentId: 1,
      studentName: '甲同学',
      subjectName: '语文',
      lessonDate: null,
      slotName: '上午',
      slotStart: '09:00:00',
      slotEnd: '11:00:00',
      plannedMinutes: 120,
      actualMinutes: null,
      shortMinutes: 0,
      status: 'PENDING',
      statusLabel: '待上',
      pausedPending: false,
      originType: 'NEW',
      isMakeup: false,
      ...lesson,
    },
    reason: { state: 'NONE', type: null, typeLabel: null, detail: null, attachments: [], ...reason },
    relatedDeferredLessonId: null,
    originalDate: null,
    makeup: null,
    actorName: null,
    operatedAt: null,
    action: null,
    actionLabel: null,
  } as unknown as AttendanceLessonVO
};

const slot = { key: '上午|09:00:00|11:00:00', slotName: '上午', slotStart: '09:00:00', slotEnd: '11:00:00' }
const summary = {
  completedCount: 1,
  partialCount: 1,
  leaveCount: 1,
  pausedPendingCount: 0,
  waitingCount: 1,
  attendedCount: 2,
  notAttendedCount: 1,
  actualMinutes: 210,
  shortMinutes: 30,
  makeupAttendedCount: 1,
}

const data = (overrides: Partial<AttendanceMonthVO> = {}): AttendanceMonthVO => {
  return {
    month: '2026-12',
    today: '2026-12-28',
    slots: [slot],
    lessons: [
      row({ id: 101, lessonDate: '2026-12-05', status: 'COMPLETED', statusLabel: '已上', actualMinutes: 120 }),
      row({ id: 104, lessonDate: '2026-12-05', status: 'CANCELLED', statusLabel: '已取消' }),
      row({ id: 102, lessonDate: '2026-12-06', status: 'LEAVE', statusLabel: '请假' },
        { state: 'STRUCTURED', type: 'ILLNESS', typeLabel: '生病', detail: '发烧' }),
      row({ id: 103, lessonDate: '2026-12-07', status: 'PENDING', statusLabel: '待上' }),
      row({ id: 105, lessonDate: '2026-12-08', status: 'PARTIAL', statusLabel: '部分上课', actualMinutes: 90, originType: 'MAKEUP', isMakeup: true }),
    ],
    deferrals: {
      items: [],
      currentPendingCount: 0,
      currentScheduledCount: 0,
      historyPendingCount: 2,
      historyPendingMonths: [{ month: '2026-11', count: 2 }],
    },
    summary,
    ...overrides,
  }
};

const options = () => {
  return {
    global: {
      components: { ElButton, ElDatePicker, ElImage, ElDrawer },
      stubs: { teleport: true, StudentSelect: true, AttendanceDetail: AttendanceDetailStub },
    },
  }
};

const summaryCard = (wrapper: ReturnType<typeof mount>, label: string): string => {
  const card = wrapper.findAll('.attendance-summary-card').find((node) => node.find('.attendance-summary-label').text() === label)
  return card?.text() ?? ''
};

beforeEach(() => {
  workbenchApi.getWorkbenchAttendance.mockReset()
  workbenchApi.getWorkbenchAttendance.mockResolvedValue(data())
})

describe('views/workbench AttendancePanel 上课情况', () => {
  it('默认请求当月全部学生，按月历和时段快照渲染活课次、顺延角标与汇总', async () => {
    const wrapper = mount(AttendancePanel, options())
    await flushPromises()
    expect(workbenchApi.getWorkbenchAttendance).toHaveBeenCalledWith({})
    expect(wrapper.findAll('.attendance-grid tbody tr')).toHaveLength(31)
    expect(wrapper.findAll('.attendance-slot-head')).toHaveLength(1)
    expect(wrapper.find('.attendance-slot-head').text()).toContain('上午')
    expect(wrapper.find('.attendance-slot-head').text()).toContain('09:00:00-11:00:00')
    expect(wrapper.findAll('.attendance-card').map((node) => node.attributes('data-attendance-lesson'))).toEqual(['101', '102', '103', '105'])
    expect(wrapper.find('[data-attendance-lesson="104"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('请假')
    expect(wrapper.text()).toContain('生病 · 发烧')
    expect(wrapper.text()).toContain('部分 90/120')
    expect(wrapper.find('[data-attendance-lesson="105"]').text()).toContain('顺延')
    expect(summaryCard(wrapper, '已上')).toContain('1节')
    expect(summaryCard(wrapper, '部分上课')).toContain('1节')
    expect(summaryCard(wrapper, '实上')).toContain('3.5 小时')
    expect(summaryCard(wrapper, '少上')).toContain('0.5 小时')
    expect(summaryCard(wrapper, '顺延已上')).toContain('1节')
    // 主界面默认只展示核心数字；已到课 / 未到课收在“完整汇总”展开层。
    expect(wrapper.find('.attendance-summary-list').text()).not.toContain('已到课')
    expect(wrapper.find('.attendance-summary-more').text()).toContain('完整汇总')
    expect(summaryCard(wrapper, '已到课')).toContain('2节')
    expect(summaryCard(wrapper, '未到课')).toContain('1节')

    await wrapper.find('[data-attendance-lesson="102"]').trigger('click')
    // 抽屉以固定详情展示，测试环境用 stub 保留实际 AttendanceDetail 的具名插槽内容。
    expect(wrapper.find('.drawer-stub').text()).toContain('102 生病')
    wrapper.unmount()
  })

  it('顺延明细收在抽屉；历史待补可展开原月份并切换查询，未补待排不提供补课跳转', async () => {
    const next = data({
      month: '2026-11',
      lessons: [],
      slots: [],
      summary: {
        completedCount: 0, partialCount: 0, leaveCount: 0, pausedPendingCount: 0, waitingCount: 0,
        attendedCount: 0, notAttendedCount: 0, actualMinutes: 0, shortMinutes: 0, makeupAttendedCount: 0,
      },
      deferrals: {
        items: [row({ id: 201, lessonDate: null, status: 'DEFERRED_PENDING', statusLabel: '顺延待排', studentName: '甲同学' }, { state: 'MISSING' })],
        currentPendingCount: 1,
        currentScheduledCount: 0,
        historyPendingCount: 0,
        historyPendingMonths: [],
      },
    })
    workbenchApi.getWorkbenchAttendance.mockReset().mockResolvedValueOnce(data()).mockResolvedValue(next)
    const wrapper = mount(AttendancePanel, options())
    await flushPromises()
    expect(wrapper.find('.attendance-deferrals').exists()).toBe(false)
    expect(wrapper.find('.attendance-summary-list').text()).not.toContain('历史遗留')
    await wrapper.find('.attendance-deferral-entry').trigger('click')
    const toggle = wrapper.findAll('button').find((node) => node.text().includes('查看原月份'))
    expect(toggle).toBeTruthy()
    expect(wrapper.text()).toContain('还有 2 条更早月份')
    await toggle!.trigger('click')
    const monthEntry = wrapper.findAll('button').find((node) => node.text().includes('2026-11 · 待补 2 条'))
    expect(monthEntry).toBeTruthy()
    await monthEntry!.trigger('click')
    await flushPromises()
    expect(workbenchApi.getWorkbenchAttendance).toHaveBeenLastCalledWith({ month: '2026-11' })
    expect(wrapper.emitted('update:month')).toEqual([['2026-11']])
    expect(wrapper.text()).toContain('2026-11 上课情况')
    expect(wrapper.find('.attendance-deferrals').exists()).toBe(false)
    await wrapper.find('.attendance-deferral-entry').trigger('click')
    expect(wrapper.text()).toContain('尚未安排已上的补课')
    expect(wrapper.findAll('button').some((node) => node.text().includes('查看补课'))).toBe(false)
    expect(wrapper.findAll('.attendance-card')).toHaveLength(0)
    wrapper.unmount()
  })

  it('外部月份变化会按新月份重新查询，不需要重建面板', async () => {
    const wrapper = mount(AttendancePanel, { ...options(), props: { month: '2026-12' } })
    await flushPromises()
    expect(workbenchApi.getWorkbenchAttendance).toHaveBeenLastCalledWith({ month: '2026-12' })

    await wrapper.setProps({ month: '2027-01' })
    await flushPromises()
    expect(workbenchApi.getWorkbenchAttendance).toHaveBeenLastCalledWith({ month: '2027-01' })
    wrapper.unmount()
  })

  it('查看补课跳到补课月份并可返回原月份，月份变更通过 update:month 上抛', async () => {
    const item = row(
      { id: 301, lessonDate: null, status: 'DEFERRED_SCHEDULED', statusLabel: '已排待上', isMakeup: true },
      { state: 'STRUCTURED', type: 'ILLNESS', typeLabel: '生病', detail: '发烧' },
    )
    item.makeup = {
      lessonId: 401,
      lessonDate: '2027-01-06',
      slotName: '上午',
      slotStart: '09:00:00',
      slotEnd: '11:00:00',
      status: 'COMPLETED',
    }
    const december = data({
      deferrals: {
        items: [item],
        currentPendingCount: 0,
        currentScheduledCount: 1,
        historyPendingCount: 0,
        historyPendingMonths: [],
      },
    })
    const january = data({
      month: '2027-01',
      today: '2027-01-10',
      lessons: [],
      slots: [],
      deferrals: {
        items: [],
        currentPendingCount: 0,
        currentScheduledCount: 0,
        historyPendingCount: 0,
        historyPendingMonths: [],
      },
    })
    workbenchApi.getWorkbenchAttendance.mockReset()
      .mockResolvedValueOnce(december)
      .mockResolvedValueOnce(january)
      .mockResolvedValue(december)
    const wrapper = mount(AttendancePanel, options())
    await flushPromises()

    await wrapper.find('.attendance-deferral-entry').trigger('click')
    const makeupButton = wrapper.findAll('button').find((node) => node.text().includes('查看补课'))
    expect(makeupButton).toBeTruthy()
    await makeupButton!.trigger('click')
    await flushPromises()
    expect(workbenchApi.getWorkbenchAttendance).toHaveBeenLastCalledWith({ month: '2027-01' })
    expect(wrapper.emitted('update:month')?.at(-1)).toEqual(['2027-01'])
    expect(wrapper.find('.attendance-return').text()).toContain('返回原月份 2026-12')

    await wrapper.find('.attendance-return button').trigger('click')
    await flushPromises()
    expect(workbenchApi.getWorkbenchAttendance).toHaveBeenLastCalledWith({ month: '2026-12' })
    expect(wrapper.emitted('update:month')?.at(-1)).toEqual(['2026-12'])
    expect(wrapper.find('.attendance-return').exists()).toBe(false)
    wrapper.unmount()
  })
})
