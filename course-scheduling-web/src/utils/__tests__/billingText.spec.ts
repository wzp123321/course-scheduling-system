import { describe, expect, it } from 'vitest'
import { billSummaryText } from '../billingText'
import type { BillListItemVO } from '@/types/billing'

const makeBill = (overrides: Partial<BillListItemVO> = {}): BillListItemVO => {
  return {
    id: 1,
    month: '2027-02',
    studentId: 3,
    studentName: '张伟',
    totalAmount: 0,
    status: 'UNPAID',
    statusLabel: '未收',
    paidDate: null,
    remark: '',
    items: [],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2027-02-01T00:00:00',
    updatedAt: '2027-02-01T00:00:00',
    ...overrides,
  }
};

describe('utils/billingText billSummaryText', () => {
  it('无明细且无折价为 —', () => {
    expect(billSummaryText(makeBill())).toBe('—')
  })

  it('按学科拼接节数 × 单价，往月补计标注来源月', () => {
    const bill = makeBill({
      items: [
        {
          id: 1,
          subjectId: 1,
          subjectName: '语文',
          itemType: 'NORMAL',
          itemTypeLabel: '正常计费',
          sourceMonth: '2027-02',
          lessonCount: 2,
          unitPrice: 20000,
          subtotal: 40000,
        },
        {
          id: 2,
          subjectId: 2,
          subjectName: '数学',
          itemType: 'PRIOR_MONTH',
          itemTypeLabel: '往月补计',
          sourceMonth: '2026-12',
          lessonCount: 1,
          unitPrice: 15050,
          subtotal: 15050,
        },
      ],
    })
    expect(billSummaryText(bill)).toBe('语文 2 节 × ¥200，数学 1 节 × ¥150.50（往月补计 2026-12）')
  })

  it('deductionTotal>0 才追加折价行，金额走 formatYuan', () => {
    expect(billSummaryText(makeBill({ deductionTotal: 15000 }))).toBe('少上扣减 −¥150')
    expect(billSummaryText(makeBill({ deductionTotal: 0 }))).toBe('—')
    expect(billSummaryText(makeBill({ deductionTotal: 100 }))).toBe('少上扣减 −¥1')
  })
})
