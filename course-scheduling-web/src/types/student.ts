import type { PageQuery } from './common'

/** 学生状态（契约 §1.7.2 studentStatus） */
export type StudentStatus = 'ACTIVE' | 'PAUSED' | 'CLOSED' | 'WITHDRAWN'

/** 学生状态操作（frontend-design §4.3.4）：结课 / 暂停 / 恢复 / 退课 / 复课 */
export type StudentAction = 'close' | 'pause' | 'resume' | 'withdraw' | 'reopen'

/** 分学科收费标准（契约 §5.1 StudentPriceVO；unitPrice 单位分） */
export interface StudentPriceVO {
  subjectId: number
  subjectName: string
  unitPrice: number
}

/** 学生列表项（契约 §5.1 StudentListItemVO） */
export interface StudentListItemVO {
  id: number
  name: string
  gender: string
  genderLabel: string
  gradeCode: string
  gradeLabel: string
  status: StudentStatus
  statusLabel: string
  parentName: string
  parentPhone: string
  school: string
  address: string
  provinceCode?: string
  provinceName?: string
  cityCode?: string
  cityName?: string
  districtCode?: string
  districtName?: string
  remark: string
  prices: StudentPriceVO[]
  createdAt: string
  updatedAt: string
}

/** 学生名下课程（契约 §5.4） */
export interface StudentCourseVO {
  id: number
  subjectId: number
  subjectName: string
  status: string
  statusLabel: string
  round: number
  createdAt: string
}

/** 学生课次汇总（契约 §5.4 summary，实时统计） */
export interface StudentSummaryVO {
  taughtCount: number
  completedCount: number
  partialCount: number
  pendingCount: number
  pausedPendingCount: number
  deferredPendingCount: number
  liveLessonCount: number
}

/** 学生详情（契约 §5.4 StudentDetailVO） */
export interface StudentDetailVO extends StudentListItemVO {
  courses: StudentCourseVO[]
  summary: StudentSummaryVO
}

/** 学生列表查询（契约 §5.1） */
export interface StudentListQuery extends PageQuery {
  /** 按姓名模糊搜索 */
  keyword?: string
  /** 年级精确匹配 */
  gradeCode?: string
  /** studentStatus code */
  status?: StudentStatus | string
  /** 按当前学科收费标准筛选 */
  subjectId?: number
}

/** 建档 / 复课时提交的分学科单价（契约 §5.2、§5.6；单位分，1–9999900） */
export interface StudentPriceInput {
  subjectId: number
  unitPrice: number
}

/** 学生导入失败行 */
export interface StudentImportErrorVO {
  row: number
  name: string
  message: string
}

/** 学生批量导入结果 */
export interface StudentImportResultVO {
  total: number
  success: number
  failed: number
  errors: StudentImportErrorVO[]
}

/** 学生批量导入（支持更新与查重）结果 */
export interface StudentImportUpsertResultVO {
  total: number
  created: number
  updated: number
  failed: number
  errors: StudentImportErrorVO[]
}

/** 新增学生（契约 §5.2） */
export interface StudentCreateReq {
  name: string
  gender?: string
  gradeCode: string
  address?: string
  parentName?: string
  parentPhone?: string
  school?: string
  remark?: string
  prices: StudentPriceInput[]
}

/** 编辑档案（契约 §5.3：档案字段同 §5.2，不含 prices 与状态） */
export type StudentUpdateReq = Omit<StudentCreateReq, 'prices'>

/** 改单价（契约 §5.5；单位分） */
export interface StudentPriceUpdateReq {
  unitPrice: number
}

/** 既有学生新增学科（单位分） */
export interface StudentSubjectAddReq {
  subjectId: number
  unitPrice: number
}

/** 状态操作请求体（契约 §5.6：close / pause / resume / withdraw 共用） */
export interface StudentStateReq {
  remark?: string
  attachmentIds?: number[]
  reasonType?: string
  reasonDetail?: string
}

/** 复课请求体（契约 §5.6：按当天单价重新收费） */
export interface StudentReopenReq extends StudentStateReq {
  prices: StudentPriceInput[]
}

/** 退课结算：重算收费单明细行（与契约 §1.6 BillItemVO 字段一致） */
export interface WithdrawBillItemVO {
  id: number
  subjectId: number
  subjectName: string
  itemType: string
  itemTypeLabel: string
  sourceMonth: string
  lessonCount: number
  unitPrice: number
  subtotal: number
}

/** 退课结算：新生成退费单摘要（待退） */
export interface WithdrawRefundVO {
  refundId: number
  billId: number
  billMonth: string
  totalAmount: number
}

/** 退课结算：重算后仍为未收的收费单 */
export interface WithdrawRecalculatedBillVO {
  billId: number
  month: string
  oldTotalAmount: number
  newTotalAmount: number
  items: WithdrawBillItemVO[]
}

/** 退课结算：未绑定收费单的已上课次（线下收取提示） */
export interface WithdrawOfflineCollectLessonVO {
  lessonId: number
  lessonDate: string
  subjectId: number
  subjectName: string
  unitPrice: number
}

/** 退课结算结果（契约 §5.6 WithdrawSettlementVO） */
export interface WithdrawSettlementVO {
  refunds: WithdrawRefundVO[]
  cancelledBillIds: number[]
  recalculatedBills: WithdrawRecalculatedBillVO[]
  voidedLessonCount: number
  offlineCollectLessons: WithdrawOfflineCollectLessonVO[]
  refundPendingIds: number[]
}

/** 学生状态操作响应（契约 §5.6 StudentStateResultVO） */
export interface StudentStateResultVO {
  studentId: number
  fromStatus: string
  fromStatusLabel: string
  toStatus: string
  toStatusLabel: string
  courseIds: number[]
  affectedLessonCount: number
  /** 仅退课非空 */
  settlement: WithdrawSettlementVO | null
}

/** 学生批量状态操作（仅支持共享同一原因的安全流转） */
export type StudentBatchStatusAction = 'pause' | 'resume' | 'close'

export interface StudentBatchGradeReq {
  studentIds: number[]
  targetGradeCode: string
}

export interface StudentBatchStatusReq {
  studentIds: number[]
  action: StudentBatchStatusAction
  remark?: string
  attachmentIds?: number[]
  reasonType?: string
  reasonDetail?: string
}

export interface StudentBatchResultVO {
  count: number
  studentIds: number[]
}
