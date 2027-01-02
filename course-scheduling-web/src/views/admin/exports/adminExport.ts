import ExcelJS from 'exceljs'
import { listBills, listRefundPendings, listRefunds } from '@/api/billing'
import { listLessons } from '@/api/lesson'
import { listGlobalOperationLogs } from '@/api/oplog'
import type { GlobalOperationLogQuery } from '@/api/oplog'
import { cleanParams } from '@/api/request'
import { downloadBlob } from '@/utils/download'
import { centsToYuan } from '@/utils/money'
import type { PageResult } from '@/types/common'
import type {
  BillListItemVO,
  BillListQuery,
  RefundListItemVO,
  RefundListQuery,
  RefundPendingListQuery,
  RefundPendingVO,
} from '@/types/billing'
import type { LessonListItemVO, LessonListQuery } from '@/types/lesson'
import type { OperationLogVO } from '@/types/common'

export type ExportCell = string | number | null
export type ExportRow = ExportCell[]
export type PageFetcher<T> = (page: number, size: number) => Promise<PageResult<T>>

/** 后端每页上限 100；导出按当前筛选逐页拉全量 */
export const EXPORT_PAGE_SIZE = 100
const MAX_EXPORT_PAGES = 100
const FONT_NAME = 'Microsoft YaHei'

export const fetchAllPages = async <T>(fetcher: PageFetcher<T>): Promise<T[]> => {
  const first = await fetcher(1, EXPORT_PAGE_SIZE)
  const all = [...(first.list ?? [])]
  const pages = Math.min(Math.ceil((first.total ?? 0) / EXPORT_PAGE_SIZE), MAX_EXPORT_PAGES)
  if (pages <= 1) return all
  const rest = await Promise.all(
    Array.from({ length: pages - 1 }, (_, i) => fetcher(i + 2, EXPORT_PAGE_SIZE)),
  )
  for (const res of rest) all.push(...(res.list ?? []))
  return all
};

export const buildTableExcelBlob = async (
  headers: readonly string[],
  rows: readonly ExportRow[],
  sheetName: string,
): Promise<Blob> => {
  const workbook = new ExcelJS.Workbook()
  const sheet = workbook.addWorksheet(sheetName)
  sheet.columns = headers.map((title) => ({
    header: title,
    key: title,
    width: Math.min(42, Math.max(12, title.length * 2 + 4)),
  }))
  const headerRow = sheet.getRow(1)
  headerRow.height = 26
  headerRow.font = { name: FONT_NAME, size: 11, bold: true, color: { argb: 'FFFFFFFF' } }
  headerRow.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF2B62E6' } }
  headerRow.alignment = { vertical: 'middle', horizontal: 'center' }
  for (const data of rows) {
    const row = sheet.addRow(data)
    row.font = { name: FONT_NAME, size: 10 }
    row.alignment = { vertical: 'middle' }
  }
  sheet.views = [{ state: 'frozen', ySplit: 1 }]
  const buffer = await workbook.xlsx.writeBuffer()
  return new Blob([buffer], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  })
};

export const downloadTableExcel = async (
  baseName: string,
  headers: readonly string[],
  rows: readonly ExportRow[],
  sheetName: string,
): Promise<number> => {
  const blob = await buildTableExcelBlob(headers, rows, sheetName)
  downloadBlob(blob, `${baseName}.xlsx`)
  return rows.length
};

const text = (value: string | null | undefined): string => (value ?? '').trim()
const yuan = (cents: number | null | undefined): number | null =>
  cents === null || cents === undefined ? null : centsToYuan(cents)

/* -------------------------------- 收费单 -------------------------------- */

export const BILL_HEADERS = [
  '账单月份', '学生', '状态', '总金额(元)', '分学科明细', '少上扣减(元)',
  '扣减明细', '收款日期', '备注', '创建时间',
]

export const billExportRows = (data: readonly BillListItemVO[]): ExportRow[] => {
  return data.map((b) => [
    b.month,
    b.studentName,
    b.statusLabel,
    yuan(b.totalAmount),
    b.items.map((i) => `${i.subjectName}：${i.lessonCount}节 × ${centsToYuan(i.unitPrice)}元 = ${centsToYuan(i.subtotal)}元`).join('；'),
    yuan(b.deductionTotal),
    b.deductions.map((d) => `${d.sourceLessonDate ?? ''} ${d.subjectName} 少上${d.shortMinutes}分钟`).join('；'),
    text(b.paidDate),
    text(b.remark),
    text(b.createdAt),
  ])
};

export const exportBills = async (query: { month?: string | null; studentId?: number | null; status?: string }): Promise<number> => {
  const params = cleanParams({ month: query.month, studentId: query.studentId, status: query.status })
  const rows = await fetchAllPages<BillListItemVO>((page, size) =>
    listBills({ ...params, page, size } as BillListQuery))
  return downloadTableExcel(`收费单_${query.month || '全部'}`, BILL_HEADERS, billExportRows(rows), '收费单')
};

/* -------------------------------- 退费单 -------------------------------- */

export const REFUND_HEADERS = [
  '账单月份', '学生', '状态', '退费金额(元)', '退费明细', '退费日期', '备注', '创建时间',
]

export const refundExportRows = (data: readonly RefundListItemVO[]): ExportRow[] => {
  return data.map((r) => [
    r.billMonth,
    r.studentName,
    r.statusLabel,
    yuan(r.totalAmount),
    r.items.map((i) => `${i.subjectName}：${i.lessonCount}节 × ${centsToYuan(i.unitPrice)}元 = ${centsToYuan(i.subtotal)}元`).join('；'),
    text(r.refundDate),
    text(r.remark),
    text(r.createdAt),
  ])
};

export const exportRefunds = async (query: { status?: string; studentId?: number | null }): Promise<number> => {
  const params = cleanParams({ status: query.status, studentId: query.studentId })
  const rows = await fetchAllPages<RefundListItemVO>((page, size) =>
    listRefunds({ ...params, page, size } as RefundListQuery))
  return downloadTableExcel('退费单', REFUND_HEADERS, refundExportRows(rows), '退费单')
};

export const REFUND_PENDING_HEADERS = [
  '学生', '学科', '来源月份', '来源课次日期', '计划时长(分钟)', '少上时长(分钟)',
  '折价金额(元)', '状态', '处理时间', '备注', '创建时间',
]

export const refundPendingExportRows = (data: readonly RefundPendingVO[]): ExportRow[] => {
  return data.map((r) => [
    r.studentName,
    r.subjectName,
    r.sourceMonth,
    text(r.sourceLessonDate),
    r.plannedMinutes,
    r.shortMinutes,
    yuan(r.amount),
    r.statusLabel,
    text(r.processedAt),
    text(r.remark),
    text(r.createdAt),
  ])
};

export const exportRefundPendings = async (query: { status?: string; studentId?: number | null }): Promise<number> => {
  const params = cleanParams({ status: query.status, studentId: query.studentId })
  const rows = await fetchAllPages<RefundPendingVO>((page, size) =>
    listRefundPendings({ ...params, page, size } as RefundPendingListQuery))
  return downloadTableExcel('未挂账退款', REFUND_PENDING_HEADERS, refundPendingExportRows(rows), '未挂账退款')
};

/* -------------------------------- 课次 -------------------------------- */

export const LESSON_HEADERS = [
  '上课日期', '时段', '起止时间', '学生', '学科', '状态', '计划时长(分钟)',
  '实上时长(分钟)', '少上时长(分钟)', '折价状态', '折价金额(元)', '来源',
  '顺延原日期', '账单月份', '备注', '课后记录',
]

export const lessonExportRows = (data: readonly LessonListItemVO[]): ExportRow[] => {
  return data.map((l) => [
    text(l.lessonDate),
    text(l.slotName),
    l.slotStart && l.slotEnd ? `${l.slotStart}-${l.slotEnd}` : '',
    l.studentName,
    l.subjectName,
    l.statusLabel,
    l.plannedMinutes,
    l.actualMinutes,
    l.shortMinutes,
    text(l.deductionStateLabel),
    yuan(l.deductionAmount),
    text(l.originTypeLabel),
    text(l.deferredFromDate),
    text(l.billMonth),
    text(l.remark),
    l.hasNote ? '有' : '无',
  ])
};

export const exportLessons = async (query: { month?: string | null; studentId?: number | null; subjectId?: number | null; status?: string; includeDead?: boolean }): Promise<number> => {
  const params = cleanParams({
    month: query.month,
    studentId: query.studentId,
    subjectId: query.subjectId,
    status: query.status,
    includeDead: query.includeDead,
  })
  const rows = await fetchAllPages<LessonListItemVO>((page, size) =>
    listLessons({ ...params, page, size } as LessonListQuery))
  return downloadTableExcel(`课次_${query.month || '全部'}`, LESSON_HEADERS, lessonExportRows(rows), '课次')
};

/* ------------------------------ 操作记录 ------------------------------ */

export interface AdminOperationLogQuery {
  studentId?: number | null
  objectType?: string
  action?: string
  sourceClient?: string
  actorId?: number | null
  fromDate?: string
  toDate?: string
  keyword?: string
}

export const OPLOG_HEADERS = [
  '操作时间', '操作人', '来源端', '学生', '对象类型', '对象ID', '动作',
  '状态变化', '备注', '原因类型', '原因说明', 'traceId',
]

export const operationLogExportRows = (data: readonly OperationLogVO[]): ExportRow[] => {
  return data.map((l) => [
    text(l.createdAt),
    text(l.actorName),
    text(l.sourceClientLabel),
    text(l.studentName),
    text(l.objectTypeLabel),
    l.objectId,
    text(l.actionLabel),
    l.fromStatusLabel || l.toStatusLabel
      ? `${text(l.fromStatusLabel) || '—'} → ${text(l.toStatusLabel) || '—'}`
      : '',
    text(l.remark),
    text(l.reasonTypeLabel),
    text(l.reasonDetail),
    text(l.traceId),
  ])
};

export const exportOperationLogs = async (query: AdminOperationLogQuery): Promise<number> => {
  const params = cleanParams(query)
  const rows = await fetchAllPages<OperationLogVO>((page, size) =>
    listGlobalOperationLogs({ ...params, page, size } as GlobalOperationLogQuery))
  return downloadTableExcel('操作记录', OPLOG_HEADERS, operationLogExportRows(rows), '操作记录')
};
