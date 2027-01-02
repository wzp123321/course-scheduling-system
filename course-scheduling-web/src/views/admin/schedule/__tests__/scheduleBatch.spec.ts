import { describe, expect, it } from 'vitest'
import type { DraftChange, GridLessonVO, ScheduleDayVO, ScheduleGridVO } from '@/types/schedule'
import {
  copyPreviousMonthAdditions,
  filterNewAdditions,
  repeatWeeklyAdditions,
  type ScheduleAddition,
} from '../scheduleBatch'

const SUBJECT = 1
const SLOT = 1

const lesson = (overrides: Partial<GridLessonVO>): GridLessonVO => {
  return {
    id: 1,
    studentId: 1,
    studentName: '学生1',
    subjectId: SUBJECT,
    subjectName: '语文',
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    originType: 'NORMAL',
    isMakeup: false,
    billId: 1,
    slotStart: '09:00',
    slotEnd: '11:00',
    ...overrides,
  }
};

const day = (date: string, weekday: number, editable: boolean, cells: { slotId: number; lesson: GridLessonVO | null }[]): ScheduleDayVO => {
  return {
    date,
    day: Number(date.slice(-2)),
    weekday,
    weekdayLabel: '',
    editable,
    cells,
  }
};

const grid = (month: string, days: ScheduleDayVO[], editable = true): ScheduleGridVO => {
  return {
    month,
    today: `${month}-01`,
    editable,
    editableFromDate: null,
    editableToDate: null,
    subject: { id: SUBJECT, name: '语文' },
    slots: [{ id: SLOT, name: '上午', start: '09:00', end: '11:00' }],
    days,
    students: [{ id: 1, name: '学生1', gradeCode: 'G1', gradeLabel: '一年级', unitPrice: 10000 }],
    deferred: [],
    deferredTotal: 0,
  } as unknown as ScheduleGridVO
};

describe('views/admin/schedule/scheduleBatch', () => {
  it('复制上月课表按第几个星期几映射，并跳过其他学科、顺延、暂停与不可编辑日期', () => {
    const source = grid('2026-03', [
      day('2026-03-01', 7, true, [
        { slotId: 1, lesson: lesson({ id: 1, studentId: 1 }) },
        { slotId: 2, lesson: lesson({ id: 2, studentId: 2, isMakeup: true }) },
        { slotId: 3, lesson: lesson({ id: 3, studentId: 3, pausedPending: true }) },
        { slotId: 4, lesson: lesson({ id: 4, studentId: 4, subjectId: 2 }) },
      ]),
      day('2026-03-08', 7, true, [{ slotId: 1, lesson: lesson({ id: 5, studentId: 5 }) }]),
    ])
    const target = grid('2026-04', [
      day('2026-04-05', 7, true, [
        { slotId: 1, lesson: null },
        { slotId: 2, lesson: null },
        { slotId: 3, lesson: null },
        { slotId: 4, lesson: null },
      ]),
      day('2026-04-12', 7, false, [{ slotId: 1, lesson: null }]),
    ])

    expect(copyPreviousMonthAdditions(source, target, SUBJECT)).toEqual([
      { studentId: 1, date: '2026-04-05', slotId: 1 },
    ])
  })

  it('复制上月课表在目标月只读时返回空列表', () => {
    const source = grid('2026-03', [day('2026-03-01', 7, true, [{ slotId: 1, lesson: lesson({}) }])])
    const target = grid('2026-04', [day('2026-04-05', 7, true, [{ slotId: 1, lesson: null }])], false)

    expect(copyPreviousMonthAdditions(source, target, SUBJECT)).toEqual([])
  })

  it('按周重复跨月截断，并跳过不可编辑周次', () => {
    const target = grid('2026-04', [
      day('2026-04-20', 1, true, [{ slotId: 1, lesson: null }]),
      day('2026-04-27', 1, false, [{ slotId: 1, lesson: null }]),
    ])

    expect(
      repeatWeeklyAdditions(target, { studentId: 1, slotId: 1, startDate: '2026-04-20', weeks: 4 }, []),
    ).toEqual([{ studentId: 1, date: '2026-04-20', slotId: 1 }])
  })

  it('按周重复过滤草稿与网格中已存在的同学生同格课次', () => {
    const target = grid('2026-04', [
      day('2026-04-06', 1, true, [{ slotId: 1, lesson: null }]),
      day('2026-04-13', 1, true, [{ slotId: 1, lesson: lesson({ studentId: 1 }) }]),
      day('2026-04-20', 1, true, [{ slotId: 1, lesson: null }]),
    ])
    const changes = [
      { clientId: 'draft-1', type: 'ADD', studentId: 1, date: '2026-04-06', slotId: 1 },
    ] as DraftChange[]

    expect(
      repeatWeeklyAdditions(target, { studentId: 1, slotId: 1, startDate: '2026-04-06', weeks: 3 }, changes),
    ).toEqual([{ studentId: 1, date: '2026-04-20', slotId: 1 }])
  })

  it('过滤重复新增项（同批重复、草稿已有、服务端已有）', () => {
    const target = grid('2026-04', [
      day('2026-04-06', 1, true, [{ slotId: 1, lesson: lesson({ studentId: 1 }) }]),
    ])
    const additions: ScheduleAddition[] = [
      { studentId: 1, date: '2026-04-06', slotId: 1 },
      { studentId: 2, date: '2026-04-06', slotId: 1 },
      { studentId: 2, date: '2026-04-06', slotId: 1 },
    ]

    expect(filterNewAdditions(target, [], additions)).toEqual([
      { studentId: 2, date: '2026-04-06', slotId: 1 },
    ])
  })
})
