import type { OperationLogVO, PageQuery } from './common'

/**
 * 账务域类型（契约 §1.6 / §9–§11）。金额单位一律为「分」，前端展示时经 formatYuan 转元。
 * 状态 code 仅作引用，中文标签优先用后端下发的 *Label 字段（枚举字典来自 GET /api/meta/enums）。
 */

/** 收费单明细行类型 code（契约 §1.7.5），标签由后端 itemTypeLabel 给出 */
export type BillItemType = 'NORMAL' | 'PRIOR_MONTH'

export interface BillItemVO {
  id: number
  subjectId: number
  subjectName: string
  itemType: BillItemType
  itemTypeLabel: string
  sourceMonth: string
  lessonCount: number
  /** 单价快照（分） */
  unitPrice: number
  subtotal: number
}

export interface BillDeductionVO {
  id: number
  lessonId: number
  subjectId: number
  subjectName: string
  sourceMonth: string
  sourceLessonDate: string | null
  /** 少上 / 计划时长（分钟） */
  shortMinutes: number
  plannedMinutes: number
  /** 折价金额（分，正数；列表以负向行展示） */
  deductionAmount: number
}

export interface BillListItemVO {
  id: number
  month: string
  studentId: number
  studentName: string
  /** 总额（分）= Σ items.subtotal − deductionTotal */
  totalAmount: number
  status: string
  statusLabel: string
  paidDate: string | null
  remark: string
  items: BillItemVO[]
  /** 少上折价扣减合计（分，正数） */
  deductionTotal: number
  deductions: BillDeductionVO[]
  createdAt: string
  updatedAt: string
}

/** 收费单详情 = 列表项 + 对象维度操作记录（objectType=BILL，倒序） */
export interface BillDetailVO extends BillListItemVO {
  operationLogs: OperationLogVO[]
}

/** GET /api/bills/paid-month：按实际收款日期所在月筛选的已收收费单。 */
export interface BillPaidMonthVO {
  month: string
  total: number
  totalAmount: number
  page: number
  size: number
  bills: BillListItemVO[]
}

export interface RefundItemVO {
  id: number
  subjectId: number
  subjectName: string
  lessonCount: number
  /** 原收费单单价快照（分） */
  unitPrice: number
  subtotal: number
}

export interface RefundListItemVO {
  id: number
  studentId: number
  studentName: string
  billId: number
  billMonth: string
  totalAmount: number
  status: string
  statusLabel: string
  refundDate: string | null
  remark: string
  items: RefundItemVO[]
  createdAt: string
  updatedAt: string
}

/** 退费单详情 = 列表项 + 对象维度操作记录（objectType=REFUND，倒序） */
export interface RefundDetailVO extends RefundListItemVO {
  operationLogs: OperationLogVO[]
}

export interface RefundPendingVO {
  id: number
  studentId: number
  studentName: string
  sourceLessonId: number
  sourceMonth: string
  sourceLessonDate: string | null
  subjectId: number
  subjectName: string
  shortMinutes: number
  plannedMinutes: number
  amount: number
  status: string
  statusLabel: string
  processedAt: string | null
  remark: string
  createdAt: string
}

/* ------------------------------ 查询参数 ------------------------------ */

/** §9.1 GET /api/bills */
export interface BillListQuery extends PageQuery {
  month?: string
  studentId?: number
  status?: string
  keyword?: string
}

/** §10.1 GET /api/refunds */
export interface RefundListQuery extends PageQuery {
  status?: string
  studentId?: number
}

/** §11.1 GET /api/refund-pendings（跨月返回，无月份过滤） */
export interface RefundPendingListQuery extends PageQuery {
  status?: string
  studentId?: number
}

/* ------------------------------ 请求体 ------------------------------ */

/** §9.3 POST /api/bills/{id}/mark-paid；paidDate 不得晚于今天 */
export interface BillMarkPaidReq {
  paidDate: string
  remark?: string
  attachmentIds?: number[]
}

/** §9.4 POST /api/bills/{id}/revoke-paid */
export interface BillRevokePaidReq {
  remark?: string
  attachmentIds?: number[]
}

/** §10.3 POST /api/refunds/{id}/mark-refunded；refundDate 不得晚于今天 */
export interface RefundMarkRefundedReq {
  refundDate: string
  remark?: string
  attachmentIds?: number[]
}

/** §11.2 POST /api/refund-pendings/{id}/transfer */
export interface RefundPendingTransferReq {
  remark?: string
  attachmentIds?: number[]
}
