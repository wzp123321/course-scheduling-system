import { describe, expect, it } from 'vitest'
import { formatOperationExtra } from '../oplog'

describe('utils/oplog formatOperationExtra', () => {
  it('extra 为空 / null 时返回空串', () => {
    expect(formatOperationExtra(null)).toBe('')
    expect(formatOperationExtra({ extra: null })).toBe('')
    expect(formatOperationExtra({ extra: {} })).toBe('')
  })

  it('未知键不展示', () => {
    expect(formatOperationExtra({ extra: { foo: 'bar', originLessonId: 12 } })).toBe('')
  })

  it('日期 / 时间类键', () => {
    expect(formatOperationExtra({ extra: { paidDate: '2027-01-05' } })).toBe('收款日期：2027-01-05')
    expect(formatOperationExtra({ extra: { originalPaidDate: '2026-12-28' } })).toBe('原收款日期：2026-12-28')
    expect(formatOperationExtra({ extra: { refundDate: '2027-02-01' } })).toBe('到账日期：2027-02-01')
    expect(formatOperationExtra({ extra: { processedAt: '2027-02-03 10:00:00' } })).toBe(
      '处理时间：2027-02-03 10:00:00',
    )
  })

  it('部分上课：实上 / 少上 / 折价（时长走 formatMinutes，金额走 formatYuan）', () => {
    expect(
      formatOperationExtra({ extra: { actualMinutes: 30, shortMinutes: 90, deductionAmount: 15000 } }),
    ).toBe('实上 0.5 小时，少上 1.5 小时，折价 ¥150')
    expect(formatOperationExtra({ extra: { actualMinutes: 60, shortMinutes: 30, deductionAmount: 15050 } })).toBe(
      '实上 1 小时，少上 0.5 小时，折价 ¥150.50',
    )
    // 仅部分字段存在时只拼已有项
    expect(formatOperationExtra({ extra: { deductionAmount: 0 } })).toBe('折价 ¥0')
  })

  it('改单价：原单价 → 新单价', () => {
    expect(formatOperationExtra({ extra: { originalUnitPrice: 20000, newUnitPrice: 22000 } })).toBe(
      '单价：¥200 → ¥220',
    )
    expect(formatOperationExtra({ extra: { originalUnitPrice: 15050, newUnitPrice: 20000 } })).toBe(
      '单价：¥150.50 → ¥200',
    )
    expect(formatOperationExtra({ extra: { originalUnitPrice: 20000 } })).toBe('')
  })

  it('多个已知键组合', () => {
    expect(formatOperationExtra({ extra: { paidDate: '2027-01-05', processedAt: '2027-01-06 09:00:00' } })).toBe(
      '收款日期：2027-01-05；处理时间：2027-01-06 09:00:00',
    )
  })
})
