import { describe, expect, it } from 'vitest'
import { estimateDeductionCents, toActionTarget } from '../workbenchLogic'
import type { WorkbenchLessonVO } from '@/types/workbench'

const lesson: WorkbenchLessonVO = {
  lessonId: 7,
  studentId: 3,
  studentName: '小明',
  subjectId: 1,
  subjectName: '语文',
  lessonDate: '2026-12-20',
  slotName: '周日上午',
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
}

describe('toActionTarget', () => {
  it('把工作台课次映射为操作弹窗目标（字段逐项对齐）', () => {
    expect(toActionTarget(lesson)).toEqual({
      lessonId: 7,
      studentId: 3,
      studentName: '小明',
      subjectId: 1,
      subjectName: '语文',
      lessonDate: '2026-12-20',
      slotName: '周日上午',
      slotStart: '09:00',
      slotEnd: '10:30',
      plannedMinutes: 90,
    })
  })
})

describe('estimateDeductionCents', () => {
  it('按 short / planned × 单价计算并四舍五入到分', () => {
    expect(estimateDeductionCents(30, 90, 20000)).toBe(6667)
    expect(estimateDeductionCents(45, 90, 20000)).toBe(10000)
  })

  it('少上 0 分钟折价为 0', () => {
    expect(estimateDeductionCents(0, 90, 20000)).toBe(0)
  })

  it('单价取不到或计划时长非法时不估算', () => {
    expect(estimateDeductionCents(30, 90, null)).toBeNull()
    expect(estimateDeductionCents(30, 0, 20000)).toBeNull()
    expect(estimateDeductionCents(-1, 90, 20000)).toBeNull()
  })
})
