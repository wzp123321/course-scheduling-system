import { describe, expect, it } from 'vitest'
import type { BoardChip, BoardDayView } from '../useScheduleBoard'
import { summarizeScheduleBoard } from '../scheduleInfo'

const chip = (overrides: Partial<BoardChip>): BoardChip => {
  return {
    key: 'k',
    kind: 'server',
    studentId: 1,
    studentName: '学生',
    subjectId: 1,
    subjectName: '语文',
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    isMakeup: false,
    billId: 1,
    movable: true,
    ...overrides,
  }
};

const day = (date: string, editable: boolean, chips: BoardChip[]): BoardDayView => {
  return {
    date,
    day: Number(date.slice(-2)),
    weekdayLabel: '',
    weekend: false,
    editable,
    cells: [{ slotId: 1, key: `${date}#1`, editable, chips }],
  }
};

describe('views/admin/schedule/scheduleInfo', () => {
  it('汇总当前课表、草稿、顺延、其他学科与可编辑天数', () => {
    const days = [
      day('2026-04-01', true, [chip({ key: 'a' }), chip({ key: 'b', kind: 'added' })]),
      day('2026-04-02', false, [
        chip({ key: 'c', kind: 'makeup', isMakeup: true }),
        chip({ key: 'd', subjectId: 2, subjectName: '数学' }),
      ]),
    ]

    expect(summarizeScheduleBoard(days, 1)).toEqual({
      total: 4,
      draft: 2,
      makeup: 1,
      otherSubject: 1,
      editableDays: 1,
    })
  })
})
