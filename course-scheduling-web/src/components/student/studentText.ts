import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'

/**
 * 学生详情抽屉的只读行类型与展示文案（frontend-design §4.3.6）。
 * 类型只声明抽屉展示所需字段，字段名与契约 §1.6 / §7.1 / §9.1 / §10.1 保持一致。
 */

/** 课次列表项（契约 §1.6 LessonListItemVO 的抽屉展示所需字段） */
export interface StudentLessonRow {
  id: number
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  lessonDate: string | null
  slotName: string
  slotStart: string
  slotEnd: string
  plannedMinutes: number
  actualMinutes: number | null
  shortMinutes: number
  status: string
  statusLabel: string
  pausedPending: boolean
  isMakeup: boolean
  billId: number | null
  billMonth: string | null
  hasNote: boolean
}

/** 收费单明细行（契约 §1.6 BillItemVO 的抽屉展示所需字段） */
export interface StudentBillItemRow {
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

/** 收费单列表项（契约 §1.6 BillListItemVO 的抽屉展示所需字段） */
export interface StudentBillRow {
  id: number
  month: string
  totalAmount: number
  status: string
  statusLabel: string
  paidDate: string | null
  remark: string
  items: StudentBillItemRow[]
  deductionTotal: number
}

/** 退费单明细行（契约 §1.6 RefundItemVO） */
export interface StudentRefundItemRow {
  id: number
  subjectId: number
  subjectName: string
  lessonCount: number
  unitPrice: number
  subtotal: number
}

/** 退费单列表项（契约 §1.6 RefundListItemVO 的抽屉展示所需字段） */
export interface StudentRefundRow {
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
  items: StudentRefundItemRow[]
}

/** 收费单明细摘要：各学科节数 × 单价（往月补计标注来源月）+ 少上折价扣减（无明细返回 '—'） */
export const billSummaryText = (bill: Pick<StudentBillRow, 'items' | 'deductionTotal'>): string => {
  const parts: string[] = []
  for (const item of bill.items ?? []) {
    const prefix = item.itemType === 'PRIOR_MONTH' ? `（往月补计 ${item.sourceMonth}）` : ''
    parts.push(`${item.subjectName}${prefix} ${item.lessonCount} 节 × ${formatYuan(item.unitPrice)}`)
  }
  if ((bill.deductionTotal ?? 0) > 0) {
    parts.push(`少上折价 ${formatYuan(-Math.abs(bill.deductionTotal))}`)
  }
  return parts.join('，') || '—'
};

/** 退费单明细摘要：各学科退费节数 × 单价（无明细返回 '—'） */
export const refundDetailText = (refund: Pick<StudentRefundRow, 'items'>): string => {
  const parts = (refund.items ?? []).map(
    (item) => `${item.subjectName} ${item.lessonCount} 节 × ${formatYuan(item.unitPrice)}`,
  )
  return parts.join('，') || '—'
};

/** 课次时长文案：部分上课显示「实上 x / 少 y」，其余显示计划时长 */
export const lessonDurationText = (
  lesson: Pick<StudentLessonRow, 'status' | 'plannedMinutes' | 'actualMinutes' | 'shortMinutes'>,
): string => {
  if (lesson.status === 'PARTIAL') {
    return `实上 ${formatMinutes(lesson.actualMinutes ?? 0)} / 少 ${formatMinutes(lesson.shortMinutes ?? 0)}`
  }
  return formatMinutes(lesson.plannedMinutes)
};

/** 课次计费归属文案：已计费显示收费单月份，未计费显示「未计费」 */
export const lessonBillingText = (lesson: Pick<StudentLessonRow, 'billId' | 'billMonth'>): string => {
  if (lesson.billId === null || lesson.billId === undefined) return '未计费'
  return lesson.billMonth ? `${lesson.billMonth} 收费单` : '已计费'
};
