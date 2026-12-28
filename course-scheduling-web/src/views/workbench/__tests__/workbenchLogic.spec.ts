import { describe, expect, it } from 'vitest'
import { estimateDeductionCents, findLessonPage, toActionTarget, weeklyBucketOf } from '../workbenchLogic'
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

describe('weeklyBucketOf', () => {
  it('1–31 日归入 5 个周桶，月末 29–31 日进第 5 桶', () => {
    expect(weeklyBucketOf('2026-12-01')).toBe(0)
    expect(weeklyBucketOf('2026-12-07')).toBe(0)
    expect(weeklyBucketOf('2026-12-08')).toBe(1)
    expect(weeklyBucketOf('2026-12-22')).toBe(3)
    expect(weeklyBucketOf('2026-12-29')).toBe(4)
    expect(weeklyBucketOf('2026-12-31')).toBe(4)
  })

  it('非法日期返回 null', () => {
    expect(weeklyBucketOf(null)).toBeNull()
    expect(weeklyBucketOf('2026-12-32')).toBeNull()
  })
})

describe('findLessonPage', () => {
  const all = Array.from({ length: 125 }, (_, i) => ({ lessonId: i + 1 }))
  const fetchPage = async (page: number) => {
    const start = (page - 1) * 20
    return { lessons: all.slice(start, start + 20), total: all.length }
  }

  it('定位第 2 页与最后一页课次', async () => {
    expect(await findLessonPage(25, fetchPage, 20)).toBe(2)
    expect(await findLessonPage(125, fetchPage, 20)).toBe(7)
  })

  it('课次不在列表中返回 null', async () => {
    expect(await findLessonPage(999, fetchPage, 20)).toBeNull()
  })
})
