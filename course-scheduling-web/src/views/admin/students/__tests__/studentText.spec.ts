import { describe, expect, it } from 'vitest'
import {
  billSummaryText,
  lessonBillingText,
  lessonDurationText,
  refundDetailText,
} from '@/components/student/studentText'
import type { StudentBillRow, StudentLessonRow, StudentRefundRow } from '@/components/student/studentText'

const makeBill = (overrides: Partial<StudentBillRow> = {}): StudentBillRow => {
  return {
    id: 1,
    month: '2027-01',
    totalAmount: 40000,
    status: 'UNPAID',
    statusLabel: '未收',
    paidDate: null,
    remark: '',
    items: [],
    deductionTotal: 0,
    ...overrides,
  }
};

const makeLesson = (overrides: Partial<StudentLessonRow> = {}): StudentLessonRow => {
  return {
    id: 1,
    studentId: 1,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: '2027-01-05',
    slotName: '上午',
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
    billMonth: null,
    hasNote: false,
    ...overrides,
  }
};

const makeRefund = (overrides: Partial<StudentRefundRow> = {}): StudentRefundRow => {
  return {
    id: 1,
    studentId: 1,
    studentName: '张伟',
    billId: 12,
    billMonth: '2026-12',
    totalAmount: 40000,
    status: 'PENDING_REFUND',
    statusLabel: '待退',
    refundDate: null,
    remark: '',
    items: [],
    ...overrides,
  }
};

describe('students/studentText 详情抽屉展示文案', () => {
  it('billSummaryText：学科明细 + 往月补计 + 少上折价扣减；无明细为 —', () => {
    expect(billSummaryText(makeBill())).toBe('—')
    expect(
      billSummaryText(
        makeBill({
          items: [
            {
              id: 1,
              subjectId: 1,
              subjectName: '语文',
              itemType: 'NORMAL',
              itemTypeLabel: '正常计费',
              sourceMonth: '2027-01',
              lessonCount: 2,
              unitPrice: 20000,
              subtotal: 40000,
            },
            {
              id: 2,
              subjectId: 1,
              subjectName: '语文',
              itemType: 'PRIOR_MONTH',
              itemTypeLabel: '往月补计',
              sourceMonth: '2026-12',
              lessonCount: 1,
              unitPrice: 15050,
              subtotal: 15050,
            },
          ],
          deductionTotal: 15000,
        }),
      ),
    ).toBe('语文 2 节 × ¥200，语文（往月补计 2026-12） 1 节 × ¥150.50，少上折价 −¥150')
  })

  it('refundDetailText：各学科退费节数 × 单价；无明细为 —', () => {
    expect(refundDetailText(makeRefund())).toBe('—')
    expect(
      refundDetailText(
        makeRefund({
          items: [
            { id: 1, subjectId: 1, subjectName: '语文', lessonCount: 2, unitPrice: 20000, subtotal: 40000 },
            { id: 2, subjectId: 2, subjectName: '数学', lessonCount: 1, unitPrice: 18000, subtotal: 18000 },
          ],
        }),
      ),
    ).toBe('语文 2 节 × ¥200，数学 1 节 × ¥180')
  })

  it('lessonDurationText：部分上课显示实上 / 少上，其余显示计划时长', () => {
    expect(lessonDurationText(makeLesson())).toBe('1.5 小时')
    expect(
      lessonDurationText(makeLesson({ status: 'PARTIAL', plannedMinutes: 120, actualMinutes: 30, shortMinutes: 90 })),
    ).toBe('实上 0.5 小时 / 少 1.5 小时')
  })

  it('lessonBillingText：未计费 / 已计费显示收费单月份', () => {
    expect(lessonBillingText(makeLesson())).toBe('未计费')
    expect(lessonBillingText(makeLesson({ billId: 12, billMonth: '2027-01' }))).toBe('2027-01 收费单')
    expect(lessonBillingText(makeLesson({ billId: 12, billMonth: null }))).toBe('已计费')
  })
})
