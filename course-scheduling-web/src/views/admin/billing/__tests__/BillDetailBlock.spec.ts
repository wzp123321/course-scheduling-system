import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import BillDetailBlock from '@/components/billing/BillDetailBlock.vue'
import type { BillListItemVO } from '@/types/billing'

const makeBill = (overrides: Partial<BillListItemVO> = {}): BillListItemVO => {
  return {
    id: 201,
    month: '2026-12',
    studentId: 9,
    studentName: '小明',
    totalAmount: 0,
    status: 'UNPAID',
    statusLabel: '未收',
    paidDate: null,
    remark: '',
    items: [],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2026-12-01 08:00:00',
    updatedAt: '2026-12-01 08:00:00',
    ...overrides,
  }
};

describe('BillDetailBlock 收费单明细块', () => {
  it('无任何明细与折价时展示空状态', () => {
    const wrapper = mount(BillDetailBlock, { props: { bill: makeBill() } })
    expect(wrapper.find('.bill-detail-block').exists()).toBe(true)
    expect(wrapper.find('.empty-line').text()).toBe('暂无明细')
    expect(wrapper.findAll('.exp-row')).toHaveLength(0)
  })

  it('正常计费明细行展示学科/类型/节数×单价快照与小计', () => {
    const wrapper = mount(BillDetailBlock, {
      props: {
        bill: makeBill({
          totalAmount: 80000,
          items: [
            {
              id: 1,
              subjectId: 1,
              subjectName: '语文',
              itemType: 'NORMAL',
              itemTypeLabel: '正常计费',
              sourceMonth: '2026-12',
              lessonCount: 4,
              unitPrice: 20000,
              subtotal: 80000,
            },
          ],
        }),
      },
    })

    const rows = wrapper.findAll('.exp-row')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toBe('语文 · 正常计费 · 4 节 × ¥200（单价快照）¥800')
    expect(rows[0].find('.prior-text').exists()).toBe(false)
    expect(rows[1].text()).toBe('合计¥800')
  })

  it('往月补计行展示来源月份并带补计标记样式', () => {
    const wrapper = mount(BillDetailBlock, {
      props: {
        bill: makeBill({
          totalAmount: 15050,
          items: [
            {
              id: 2,
              subjectId: 1,
              subjectName: '语文',
              itemType: 'PRIOR_MONTH',
              itemTypeLabel: '',
              sourceMonth: '2026-11',
              lessonCount: 1,
              unitPrice: 15050,
              subtotal: 15050,
            },
          ],
        }),
      },
    })

    const first = wrapper.findAll('.exp-row')[0]
    expect(first.find('.prior-text').exists()).toBe(true)
    expect(first.text()).toContain('（来源 2026-11）')
    // 类型文案缺省回落「正常计费」
    expect(first.text()).toContain('· 正常计费（来源 2026-11）')
    expect(first.text()).toContain('¥150.50')
  })

  it('少上折价以负向行展示，来源日期缺省回落月份', () => {
    const wrapper = mount(BillDetailBlock, {
      props: {
        bill: makeBill({
          totalAmount: 60000,
          items: [
            {
              id: 1,
              subjectId: 1,
              subjectName: '语文',
              itemType: 'NORMAL',
              itemTypeLabel: '正常计费',
              sourceMonth: '2026-12',
              lessonCount: 3,
              unitPrice: 20000,
              subtotal: 60000,
            },
          ],
          deductionTotal: 5000,
          deductions: [
            {
              id: 1,
              lessonId: 11,
              subjectId: 1,
              subjectName: '语文',
              sourceMonth: '2026-12',
              sourceLessonDate: '2026-12-08',
              shortMinutes: 30,
              plannedMinutes: 120,
              deductionAmount: 5000,
            },
            {
              id: 2,
              lessonId: 12,
              subjectId: 1,
              subjectName: '语文',
              sourceMonth: '2026-11',
              sourceLessonDate: null,
              shortMinutes: 60,
              plannedMinutes: 120,
              deductionAmount: 10000,
            },
          ],
        }),
      },
    })

    const rows = wrapper.findAll('.exp-row')
    expect(rows).toHaveLength(4)
    const firstDeduction = rows[1]
    expect(firstDeduction.classes()).toContain('deduction-row')
    expect(firstDeduction.text()).toBe(
      '少上折价扣减 · 语文 · 来源 2026-12-08 · 少上 0.5 小时 / 计划 2 小时−¥50'
    )
    const secondDeduction = rows[2]
    expect(secondDeduction.text()).toContain('来源 2026-11')
    expect(secondDeduction.text()).toContain('少上 1 小时 / 计划 2 小时')
    expect(secondDeduction.text()).toContain('−¥100')
    expect(rows[3].text()).toBe('合计¥600')
  })
})
