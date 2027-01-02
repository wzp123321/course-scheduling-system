import { describe, expect, it } from 'vitest'
import {
  correctHint,
  correctSuccessText,
  correctionOptions,
  correctionTargetStatus,
  isLessonCorrectionAct,
  lessonBillingText,
  lessonDurationText,
} from '../lessonActions'
import type { LessonListItemVO } from '@/types/lesson'

const makeRow = (patch: Partial<LessonListItemVO> = {}): LessonListItemVO => {
  return {
    id: 1,
    studentId: 1,
    studentName: '小明',
    subjectId: 1,
    subjectName: '语文',
    courseId: 1,
    lessonDate: '2026-12-20',
    slotId: 1,
    slotName: '上午',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: null,
    shortMinutes: 0,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    status: 'COMPLETED',
    statusLabel: '已完成',
    pausedPending: false,
    originType: 'NEW',
    originTypeLabel: '新增排课',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    deferredFromDate: null,
    billId: 9,
    billMonth: '2026-12',
    remark: '',
    hasNote: false,
    createdAt: '2026-12-01T00:00:00',
    updatedAt: '2026-12-01T00:00:00',
    ...patch,
  }
};

describe('correctionOptions', () => {
  it('COMPLETED 可改判部分上课或请假，PARTIAL 可改回已完成、调整时长或请假', () => {
    expect(correctionOptions(makeRow({ status: 'COMPLETED' })).map((o) => o.act)).toEqual(['partial', 'leave'])
    expect(correctionOptions(makeRow({ status: 'PARTIAL' })).map((o) => o.act)).toEqual([
      'completed',
      'partial',
      'leave',
    ])
  })

  it('LEAVE 可改判已完成 / 部分上课', () => {
    expect(correctionOptions(makeRow({ status: 'LEAVE' })).map((o) => o.act)).toEqual(['completed', 'partial'])
  })

  it('PENDING / DEFERRED_* / CANCELLED 无修正项', () => {
    expect(correctionOptions(makeRow({ status: 'PENDING' }))).toEqual([])
    expect(correctionOptions(makeRow({ status: 'DEFERRED_PENDING' }))).toEqual([])
    expect(correctionOptions(makeRow({ status: 'RESCHEDULED' }))).toEqual([])
    expect(correctionOptions(makeRow({ status: 'CANCELLED' }))).toEqual([])
  })
})

describe('correction helpers', () => {
  it('isLessonCorrectionAct 仅识别三类动作', () => {
    expect(isLessonCorrectionAct('leave')).toBe(true)
    expect(isLessonCorrectionAct('completed')).toBe(true)
    expect(isLessonCorrectionAct('partial')).toBe(true)
    expect(isLessonCorrectionAct('other')).toBe(false)
    expect(isLessonCorrectionAct(null)).toBe(false)
  })

  it('correctionTargetStatus 映射目标状态，partial 无 targetStatus', () => {
    expect(correctionTargetStatus('leave')).toBe('LEAVE')
    expect(correctionTargetStatus('completed')).toBe('COMPLETED')
    expect(correctionTargetStatus('partial')).toBeNull()
  })

  it('correctHint 含对象摘要与影响说明', () => {
    const leave = correctHint('leave', makeRow({ status: 'PARTIAL' }))
    expect(leave).toContain('小明')
    expect(leave).toContain('顺延待补')
    expect(leave).toContain('折价将同时清除')
    const done = correctHint('completed', makeRow({ status: 'LEAVE' }))
    expect(done).toContain('顺延待排')
    const partialDone = correctHint('completed', makeRow({ status: 'PARTIAL' }))
    expect(partialDone).toContain('折价将清除')
    expect(partialDone).toContain('顺延待排不受影响')
  })

  it('correctSuccessText 按动作给出文案', () => {
    expect(correctSuccessText('leave', '小明')).toContain('已生成顺延待排')
    expect(correctSuccessText('completed', '小明')).toContain('顺延待排已撤销')
    expect(correctSuccessText('completed', '小明', 'PARTIAL')).toContain('折价已清除')
  })
})

describe('lesson cell text', () => {
  it('PARTIAL 展示实上 / 少上 / 折价并带折价状态', () => {
    const row = makeRow({
      status: 'PARTIAL',
      actualMinutes: 60,
      shortMinutes: 30,
      deductionAmount: 5000,
      deductionState: 'PENDING',
      deductionStateLabel: '待入账',
    })
    const text = lessonDurationText(row)
    expect(text).toContain('实上 1 小时')
    expect(text).toContain('少上 0.5 小时')
    expect(text).toContain('折价 ¥50（待入账）')
  })

  it('非 PARTIAL 展示计划时长', () => {
    expect(lessonDurationText(makeRow({ status: 'PENDING' }))).toBe('计划 1.5 小时')
  })

  it('计费归属区分未计费 / 顺延继承', () => {
    expect(lessonBillingText(makeRow({ billId: null }))).toBe('未计费')
    expect(lessonBillingText(makeRow())).toBe('2026-12 收费单')
    expect(lessonBillingText(makeRow({ isMakeup: true }))).toBe('2026-12 收费单 · 顺延继承')
  })
})
