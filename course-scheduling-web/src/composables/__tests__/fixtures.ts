import type { SlotVO } from '@/types/slot'
import type {
  DraftContext,
  ScheduleConflictVO,
  ScheduleGridVO,
  ScheduleSavedItemVO,
} from '@/types/schedule'

/** 最小可用网格：1 学科、2 时段、2 天、1 名学生、1 条课次、1 条顺延卡片 */
export const makeGrid = (overrides: Partial<ScheduleGridVO> = {}): ScheduleGridVO => {
  const slots: SlotVO[] = [
    { id: 1, name: '上午', startTime: '09:00', endTime: '10:30', plannedMinutes: 90, sortOrder: 1 },
    { id: 2, name: '下午', startTime: '14:00', endTime: '15:30', plannedMinutes: 90, sortOrder: 2 },
  ]
  const base: ScheduleGridVO = {
    month: '2027-02',
    today: '2027-02-01',
    editable: true,
    editableFromDate: '2027-02-01',
    editableToDate: '2027-02-28',
    subject: { id: 1, name: '语文' },
    slots,
    days: [
      {
        date: '2027-02-06',
        day: 6,
        weekday: 6,
        weekdayLabel: '周六',
        editable: true,
        cells: [
          {
            slotId: 1,
            lesson: {
              id: 101,
              studentId: 3,
              studentName: '张伟',
              subjectId: 1,
              subjectName: '语文',
              status: 'PENDING',
              statusLabel: '待上课',
              pausedPending: false,
              originType: 'NEW',
              isMakeup: false,
              billId: null,
              slotStart: '09:00',
              slotEnd: '10:30',
            },
          },
          { slotId: 2, lesson: null },
        ],
      },
      {
        date: '2027-02-07',
        day: 7,
        weekday: 7,
        weekdayLabel: '周日',
        editable: true,
        cells: [
          { slotId: 1, lesson: null },
          { slotId: 2, lesson: null },
        ],
      },
    ],
    students: [{ id: 3, name: '张伟', gradeCode: 'SENIOR_1', gradeLabel: '高一', unitPrice: 20000 }],
    deferred: [
      {
        originLessonId: 88,
        studentId: 3,
        studentName: '张伟',
        subjectId: 1,
        subjectName: '语文',
        sourceMonth: '2026-12',
        plannedMinutes: 90,
        slotName: '下午',
        createdAt: '2026-12-01T10:00:00Z',
      },
    ],
    deferredTotal: 1,
  }
  return { ...base, ...overrides }
};

export const makeCtx = (overrides: Partial<DraftContext> = {}): DraftContext => {
  return { teacherId: 1, month: '2027-02', subjectId: 1, ...overrides }
};

export const makeConflict = (clientId: string, reason = 'CELL_OCCUPIED'): ScheduleConflictVO => {
  return {
    clientId,
    type: 'ADD',
    lessonId: null,
    originLessonId: null,
    date: '2027-02-06',
    slotId: 2,
    studentId: 3,
    reason,
    reasonLabel: '该格已有排课',
    occupant: null,
  }
};

export const makeSaved = (clientId: string): ScheduleSavedItemVO => {
  return { clientId, type: 'ADD', lessonId: 201, newLessonId: null, originLessonId: null }
};
