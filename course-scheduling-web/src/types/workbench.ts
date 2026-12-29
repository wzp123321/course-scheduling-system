import type { RefundPendingVO } from './billing'
import type { AttachmentVO } from './common'
import type { LessonListItemVO } from './lesson'
import type { StudentPriceVO, StudentStatus } from './student'

/**
 * 工作台类型（契约 §14 / frontend-design §3.4）。
 * 金额单位「分」、时长单位「分钟」；operable 由服务端按东八区今天判定，前端只读遵从。
 */

/** 工作台课次项（契约 §14 WorkbenchLessonVO） */
export interface WorkbenchLessonVO {
  lessonId: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  lessonDate: string
  slotName: string
  slotStart: string
  slotEnd: string
  /** 计划时长（分钟） */
  plannedMinutes: number
  /** 实上时长（分钟），未上为 null */
  actualMinutes: number | null
  /** 少上时长（分钟） */
  shortMinutes: number
  status: string
  statusLabel: string
  /** 暂停待排标记（不可操作） */
  pausedPending: boolean
  /** 顺延课次（originType=MAKEUP） */
  isMakeup: boolean
  billId: number | null
  /** 服务端判定：PENDING 且非暂停待排，且日期在本月已过或上月 */
  operable: boolean
}

/** 顶部三项指标 + 上月漏点数量（漏点仅作入口角标，不单独出指标卡） */
export interface WorkbenchStatsVO {
  todayLessonCount: number
  monthPendingCount: number
  todoCount: number
  missedCount: number
  /** 早于上月第一天、仍未办理的历史待上课 */
  legacyPendingCount: number
  /** 全部顺延待补记录 */
  deferredPendingCount: number
  /** 当前停课学生数 */
  pausedStudentCount: number
}

/** #45 GET /api/workbench/overview */
export interface WorkbenchOverviewVO {
  date: string
  month: string
  stats: WorkbenchStatsVO
  todayLessons: WorkbenchLessonVO[]
  todos: RefundPendingVO[]
}

/** #46 GET /api/workbench/month-lessons（lessons 为当前页，weeklyCounts 为整月 5 个周桶） */
export interface WorkbenchMonthLessonsVO {
  month: string
  subjectId: number | null
  total: number
  lessons: WorkbenchLessonVO[]
  page: number
  size: number
  weeklyCounts: number[]
}

/** #47 GET /api/workbench/missed-lessons（lessons 为当前页） */
export interface WorkbenchMissedLessonsVO {
  month: string
  total: number
  lessons: WorkbenchLessonVO[]
  page: number
  size: number
}

/* ------------------------------ 查询参数 ------------------------------ */

export interface WorkbenchQuery {
  /** YYYY-MM-DD，默认服务端今天 */
  date?: string
  /** YYYY-MM，默认 date 所在月 */
  month?: string
}

export interface WorkbenchMonthQuery {
  month?: string
  /** 不传 = 全部学科 */
  subjectId?: number
  /** 默认 false：仅有日期活记录 */
  includeDead?: boolean
  /** 从 1 起，默认 1 */
  page?: number
  /** 1–100，默认 20 */
  size?: number
}

export interface WorkbenchMissedQuery {
  /** 默认服务端当前月的上一自然月 */
  month?: string
  /** 从 1 起，默认 1 */
  page?: number
  /** 1–100，默认 20 */
  size?: number
}

/** GET /api/workbench/month-summary：已上按课程日期、实收按收款日期归属。 */
export interface WorkbenchMonthTrendVO {
  month: string
  taughtCount: number
  receivedAmount: number
}

export interface WorkbenchMonthSummaryVO {
  month: string
  taughtCount: number
  scheduledCount: number
  partialCount: number
  receivedAmount: number
  receivedCount: number
  trend: WorkbenchMonthTrendVO[]
}

/** GET /api/workbench/students：工作台快捷目录项。 */
export interface WorkbenchStudentVO {
  id: number
  name: string
  status: StudentStatus
  statusLabel: string
  prices: StudentPriceVO[]
  lastLessonDate: string | null
  lastLessonStatus: string | null
  lastLessonStatusLabel: string | null
}

export interface WorkbenchStudentQuery {
  keyword?: string
  status?: string
  page?: number
  size?: number
}

/* ------------------------------ 上课情况（只读月度聚合） ------------------------------ */
export interface AttendanceSlotVO {
  key: string
  slotName: string
  slotStart: string
  slotEnd: string
}

export interface AttendanceReasonVO {
  state: 'STRUCTURED' | 'LEGACY' | 'MISSING' | 'NONE' | string
  type: string | null
  typeLabel: string | null
  detail: string | null
  attachments: AttachmentVO[]
}

export interface AttendanceMakeupVO {
  lessonId: number
  lessonDate: string
  slotName: string
  slotStart: string
  slotEnd: string
  status: string
}

export interface AttendanceLessonVO {
  lesson: LessonListItemVO
  reason: AttendanceReasonVO
  relatedDeferredLessonId: number | null
  originalDate: string | null
  makeup: AttendanceMakeupVO | null
  actorName: string | null
  operatedAt: string | null
  action: string | null
  actionLabel: string | null
}

export interface AttendanceDeferralsVO {
  items: AttendanceLessonVO[]
  currentPendingCount: number
  currentScheduledCount: number
  historyPendingCount: number
  /** 更早月份仍待补的入口，按月份倒序。 */
  historyPendingMonths: { month: string; count: number }[]
}

export interface AttendanceSummaryVO {
  completedCount: number
  partialCount: number
  leaveCount: number
  pausedPendingCount: number
  waitingCount: number
  attendedCount: number
  notAttendedCount: number
  actualMinutes: number
  shortMinutes: number
  makeupAttendedCount: number
}

export interface AttendanceMonthVO {
  month: string
  today: string
  slots: AttendanceSlotVO[]
  lessons: AttendanceLessonVO[]
  deferrals: AttendanceDeferralsVO
  summary: AttendanceSummaryVO
}

export interface AttendanceQuery {
  /** 不传由服务端按今天默认；YYYY-MM */
  month?: string
  studentId?: number
}
