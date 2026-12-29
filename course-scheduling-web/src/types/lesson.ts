import type { OperationLogVO, PageQuery } from './common'

/** 课次状态（契约 §1.7.1 lessonStatus；PAUSED_PENDING 为派生展示/筛选态，不落库） */
export type LessonStatus =
  | 'PENDING'
  | 'COMPLETED'
  | 'PARTIAL'
  | 'DEFERRED_PENDING'
  | 'DEFERRED_SCHEDULED'
  | 'RESCHEDULED'
  | 'LEAVE'
  | 'CANCELLED'

/** 课次列表项（契约 §1.6 LessonListItemVO） */
export interface LessonListItemVO {
  id: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  courseId: number
  /** 上课日期；顺延待排为 null */
  lessonDate: string | null
  slotId: number | null
  slotName: string
  slotStart: string
  slotEnd: string
  /** 计划时长（分钟） */
  plannedMinutes: number
  /** 实上时长（分钟），未上为 null */
  actualMinutes: number | null
  /** 少上时长（分钟） */
  shortMinutes: number
  /** 少上折价状态（null 表示无折价） */
  deductionState: string | null
  deductionStateLabel: string | null
  /** 少上折价金额（分），无折价为 0 */
  deductionAmount: number
  status: LessonStatus
  statusLabel: string
  pausedPending: boolean
  originType: string
  originTypeLabel: string
  /** 是否顺延课次（originType = MAKEUP） */
  isMakeup: boolean
  originLessonId: number | null
  originLessonDate: string | null
  /** 顺延原日期；历史不可追溯为 null */
  deferredFromDate: string | null
  billId: number | null
  billMonth: string | null
  remark: string
  hasNote: boolean
  createdAt: string
  updatedAt: string
}

/** 课后记录（契约 §1.6 LessonNoteVO） */
export interface LessonNoteVO {
  lessonId: number
  content: string
  homework: string
  feedback: string
  createdAt: string
  updatedAt: string
}

/** 课次详情（契约 §1.6 LessonDetailVO = 列表项 + note + operationLogs） */
export interface LessonDetailVO extends LessonListItemVO {
  note: LessonNoteVO | null
  operationLogs: OperationLogVO[]
}

/** 课次操作响应（契约 §1.6 LessonActionVO） */
export interface LessonActionVO {
  lesson: LessonDetailVO
  deferredLessonId: number | null
  cancelledDeferredLessonId: number | null
}

/** 课后记录字段（内容 ≤500 / 作业 ≤200 / 反馈 ≤300，均选填） */
export interface LessonNoteInput {
  content?: string
  homework?: string
  feedback?: string
}

/** 课次列表查询（契约 §7.1） */
export interface LessonListQuery extends PageQuery {
  /** YYYY-MM；lessonDate=null 的顺延待排不命中 */
  month?: string
  /** 闭区间起（YYYY-MM-DD） */
  startDate?: string
  /** 闭区间止（YYYY-MM-DD） */
  endDate?: string
  studentId?: number
  keyword?: string
  subjectId?: number
  status?: LessonStatus | 'PAUSED_PENDING'
  /** 默认 false：仅活记录；true 返回含留痕/作废记录 */
  includeDead?: boolean
}

/** 管理端历史遗留待上课列表查询（当前教师范围内，服务端过滤后分页） */
export interface LessonLegacyQuery extends PageQuery {
  studentId?: number
  subjectId?: number
  /** 学生姓名关键词 */
  keyword?: string
}

/** 完成课次请求（契约 §7.3.1） */
export interface LessonCompleteReq {
  remark?: string
  attachmentIds?: number[]
  note?: LessonNoteInput
}

/** 部分上课请求（契约 §7.3.2） */
export interface LessonPartialReq extends LessonCompleteReq {
  /** 1 ≤ actualMinutes < plannedMinutes */
  actualMinutes: number
}

/** 请假请求（契约 §7.3.3） */
export interface LessonLeaveReq {
  reasonType: string
  reasonDetail: string
  remark?: string
  attachmentIds?: number[]
}

/** 后台纠错请求（契约 §7.4） */
export interface LessonCorrectReq {
  targetStatus: 'LEAVE' | 'COMPLETED' | 'PARTIAL'
  /** targetStatus=PARTIAL 时必填 */
  actualMinutes?: number
  remark?: string
  attachmentIds?: number[]
  note?: LessonNoteInput
  /** 仅 targetStatus=LEAVE 必填 */
  reasonType?: string
  reasonDetail?: string
}

/** 课次批量办理请求：仅完成或请假，请假共用原因 */
export interface LessonBatchReq {
  lessonIds: number[]
  action: 'COMPLETED' | 'LEAVE'
  remark?: string
  attachmentIds?: number[]
  reasonType?: string
  reasonDetail?: string
}

/** 课次批量办理结果 */
export interface LessonBatchResultVO {
  successCount: number
  lessonIds: number[]
}

/** 历史遗留待上课补录请求：目标状态仅支持三种，备注说明必填 */
export interface LessonBackfillReq {
  targetStatus: 'LEAVE' | 'COMPLETED' | 'PARTIAL'
  /** targetStatus=PARTIAL 时必填 */
  actualMinutes?: number
  remark: string
  attachmentIds?: number[]
  note?: LessonNoteInput
  /** 仅 targetStatus=LEAVE 必填 */
  reasonType?: string
  reasonDetail?: string
}

/** 课后记录补录 / 修改请求（契约 §7.5） */
export type LessonNoteReq = LessonNoteInput

/** 弹窗通用课次目标（WorkbenchLessonVO / LessonListItemVO / LessonDetailVO 均可映射） */
export interface LessonActionTarget {
  lessonId: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  lessonDate: string | null
  slotName: string
  slotStart: string
  slotEnd: string
  plannedMinutes: number
}

/* ------------------------------ 任务书命名别名（与详设命名等价） ------------------------------ */
/** LessonQueryParam = LessonListQuery */
export type LessonQueryParam = LessonListQuery
/** CompleteReq = LessonCompleteReq */
export type CompleteReq = LessonCompleteReq
/** PartialReq = LessonPartialReq */
export type PartialReq = LessonPartialReq
/** LeaveReq = LessonLeaveReq */
export type LeaveReq = LessonLeaveReq
/** CorrectReq = LessonCorrectReq */
export type CorrectReq = LessonCorrectReq
/** NoteReq = LessonNoteReq */
export type NoteReq = LessonNoteReq
