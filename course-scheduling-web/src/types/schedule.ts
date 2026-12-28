import type { SlotVO } from './slot'

/**
 * 排课域类型（契约 §8.1 / §8.2、frontend-design §4.6 / §5）。
 * 金额单位一律为「分」；状态 code 仅作引用，展示用后端下发的 *Label 字段。
 */

/* ------------------------------ 网格数据（§8.1） ------------------------------ */

/** 网格格子里的有日期活课次（不分学科；跨学科占用同一格也返回） */
export interface GridLessonVO {
  id: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  /** PENDING / COMPLETED / PARTIAL */
  status: string
  statusLabel: string
  /** status=PENDING 且暂停待排 */
  pausedPending: boolean
  originType: string
  isMakeup: boolean
  billId: number | null
  /** 'HH:mm'（当前时段模板或快照） */
  slotStart: string
  slotEnd: string
}

/** 学生池项：在读且该学科有在读课程 */
export interface ScheduleStudentVO {
  id: number
  name: string
  gradeCode: string
  gradeLabel: string
  /** 该生该学科当前单价（分） */
  unitPrice: number
}

/** 顺延待补卡片（教师全部学科 DEFERRED_PENDING） */
export interface DeferredCardVO {
  originLessonId: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  /** 原月份 YYYY-MM（belongMonth） */
  sourceMonth: string
  plannedMinutes: number
  slotName: string
  createdAt: string
}

export interface ScheduleCellVO {
  slotId: number
  lesson: GridLessonVO | null
}

export interface ScheduleDayVO {
  date: string
  day: number
  /** 1–7（周一=1） */
  weekday: number
  weekdayLabel: string
  editable: boolean
  /** 与 slots 一一对应 */
  cells: ScheduleCellVO[]
}

/** GET /api/schedule 响应 data */
export interface ScheduleGridVO {
  month: string
  today: string
  editable: boolean
  /** 不可编辑月为 null */
  editableFromDate: string | null
  editableToDate: string | null
  subject: { id: number; name: string }
  slots: SlotVO[]
  days: ScheduleDayVO[]
  students: ScheduleStudentVO[]
  deferred: DeferredCardVO[]
  deferredTotal: number
}

export interface ScheduleGridQuery {
  subjectId: number
  /** YYYY-MM */
  month: string
}

/** 任务书命名别名 */
export type ScheduleQueryParam = ScheduleGridQuery

/* ------------------------------ 变更队列（§8.2） ------------------------------ */

export type ScheduleChangeType = 'ADD' | 'MOVE' | 'REMOVE' | 'UPDATE' | 'DEFER_MAKEUP'
/** 草稿队列只含四种可本地构造的变更 */
export type DraftChangeType = Exclude<ScheduleChangeType, 'UPDATE'>

export interface ScheduleAddChange {
  clientId: string
  type: 'ADD'
  studentId: number
  date: string
  slotId: number
}

export interface ScheduleMoveChange {
  clientId: string
  type: 'MOVE'
  lessonId: number
  toDate: string
  toSlotId: number
}

export interface ScheduleRemoveChange {
  clientId: string
  type: 'REMOVE'
  lessonId: number
}

export interface ScheduleDeferMakeupChange {
  clientId: string
  type: 'DEFER_MAKEUP'
  originLessonId: number
  date: string
  slotId: number
}

/** 契约保留 UPDATE 语义：改日期/时段按 MOVE；改学生仅 billId=null 允许 */
export interface ScheduleUpdateChange {
  clientId: string
  type: 'UPDATE'
  lessonId: number
  studentId?: number
  date?: string
  slotId?: number
}

export type DraftChange =
  | ScheduleAddChange
  | ScheduleMoveChange
  | ScheduleRemoveChange
  | ScheduleDeferMakeupChange

export type ScheduleChange = DraftChange | ScheduleUpdateChange

/** POST /api/schedule/save 请求体 */
export interface ScheduleSaveReq {
  subjectId: number
  month: string
  changes: ScheduleChange[]
}

/** 任务书命名别名 */
export type ScheduleSaveRequest = ScheduleSaveReq

export interface ScheduleSavedItemVO {
  clientId: string
  type: ScheduleChangeType
  lessonId: number
  newLessonId: number | null
  originLessonId: number | null
}

export interface ScheduleConflictOccupantVO {
  studentId: number
  studentName: string
  lessonId: number
  lessonDate: string
  slotId: number
  slotName: string
  slotStart: string
  slotEnd: string
}

export interface ScheduleConflictVO {
  clientId: string
  type: ScheduleChangeType
  lessonId: number | null
  originLessonId: number | null
  date: string | null
  slotId: number | null
  studentId: number | null
  reason: string
  reasonLabel: string
  occupant: ScheduleConflictOccupantVO | null
}

export interface ScheduleBillResultVO {
  billId: number
  studentId: number
  studentName: string
  month: string
  /** CREATED / UPDATED / REVIVED / SKIPPED_PAID */
  action: string
  actionLabel: string
  totalAmount: number
  status: string
}

export interface DeferredSummaryItemVO {
  originLessonId: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  sourceMonth: string
  /** PLACED / CONFLICT / NOT_PLACED */
  outcome: string
  reason: string | null
  reasonLabel: string | null
  newLessonId: number | null
  date: string | null
  slotId: number | null
}

export interface DeferredSummaryVO {
  totalCount: number
  placedCount: number
  leftCount: number
  items: DeferredSummaryItemVO[]
}

/** POST /api/schedule/save 响应 data */
export interface ScheduleSaveResultVO {
  saved: ScheduleSavedItemVO[]
  conflicts: ScheduleConflictVO[]
  bills: ScheduleBillResultVO[]
  deferredSummary: DeferredSummaryVO
}

/* ------------------------------ 草稿持久化（§4.6.8） ------------------------------ */

export interface DraftContext {
  teacherId: number
  month: string
  subjectId: number
}

/** 网格基线指纹元组：[id, status, lessonDate, slotId, billId] */
export type DraftLessonSnapshot = [number, string, string | null, number | null, number | null]

export interface DraftBaseSnapshot {
  lessons: DraftLessonSnapshot[]
  deferredIds: number[]
}

export interface ScheduleDraft extends DraftContext {
  schemaVersion: 1
  changes: DraftChange[]
  baseSnapshot: DraftBaseSnapshot
  /** ISO 8601 */
  updatedAt: string
}

export interface DraftRestoreResult {
  restored: boolean
  restoredCount: number
  dropped: DraftChange[]
  stale: boolean
  warning: string | null
}

/** 顺延待补区派生落点（由 useScheduleBoard 从 DEFER_MAKEUP 变更派生） */
export interface DeferredPlacement {
  clientId: string
  date: string
  slotId: number
  slotName: string
  slotStart: string
  slotEnd: string
  conflict?: ScheduleConflictVO
}
