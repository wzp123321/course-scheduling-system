import { beforeEach, describe, expect, it, vi } from 'vitest'

const billingApi = vi.hoisted(() => ({
  listBills: vi.fn(),
  listRefunds: vi.fn(),
  listRefundPendings: vi.fn(),
}))
const lessonApi = vi.hoisted(() => ({ listLessons: vi.fn() }))
const oplogApi = vi.hoisted(() => ({ listGlobalOperationLogs: vi.fn() }))
const download = vi.hoisted(() => ({ downloadBlob: vi.fn() }))
vi.mock('@/api/billing', () => billingApi)
vi.mock('@/api/lesson', () => lessonApi)
vi.mock('@/api/oplog', () => oplogApi)
vi.mock('@/utils/download', () => download)

import {
  EXPORT_PAGE_SIZE,
  billExportRows,
  exportBills,
  exportLessons,
  exportOperationLogs,
  fetchAllPages,
  lessonExportRows,
  type ExportRow,
} from '../adminExport'
import type { BillListItemVO } from '@/types/billing'
import type { LessonListItemVO } from '@/types/lesson'
import type { OperationLogVO } from '@/types/common'

const pageOf = <T>(list: T[], total: number) => {
  return { list, total, page: 1, size: EXPORT_PAGE_SIZE }
};

describe('views/admin/exports/adminExport', () => {
  beforeEach(() => {
    for (const fn of Object.values(billingApi)) fn.mockReset()
    lessonApi.listLessons.mockReset()
    oplogApi.listGlobalOperationLogs.mockReset()
    download.downloadBlob.mockReset()
  })

  it('fetchAllPages 按 size≤100 逐页拉取全部数据', async () => {
    const fetcher = vi.fn(async (page: number, size: number) => {
      expect(size).toBe(EXPORT_PAGE_SIZE)
      return pageOf(page === 1 ? [1, 2] : [3], 150)
    })
    const all = await fetchAllPages(fetcher)
    expect(fetcher).toHaveBeenCalledTimes(2)
    expect(fetcher).toHaveBeenNthCalledWith(1, 1, EXPORT_PAGE_SIZE)
    expect(fetcher).toHaveBeenNthCalledWith(2, 2, EXPORT_PAGE_SIZE)
    expect(all).toEqual([1, 2, 3])
  })

  it('exportBills 以当前筛选拉全量分页并导出 xlsx', async () => {
    billingApi.listBills.mockResolvedValueOnce(pageOf([makeBill()], 1))
    const count = await exportBills({ month: '2026-12', studentId: 7, status: 'UNPAID' })

    expect(count).toBe(1)
    expect(billingApi.listBills).toHaveBeenCalledWith({
      month: '2026-12',
      studentId: 7,
      status: 'UNPAID',
      page: 1,
      size: EXPORT_PAGE_SIZE,
    })
    expect(download.downloadBlob).toHaveBeenCalledTimes(1)
    expect(download.downloadBlob.mock.calls[0]?.[1]).toBe('收费单_2026-12.xlsx')
  })

  it('exportLessons 将筛选条件带入每页请求并支持含作废记录', async () => {
    lessonApi.listLessons.mockResolvedValueOnce(
      pageOf([makeLesson()], 1),
    )
    const count = await exportLessons({
      month: '2026-12',
      studentId: 3,
      subjectId: 1,
      status: 'COMPLETED',
      includeDead: true,
    })

    expect(count).toBe(1)
    expect(lessonApi.listLessons).toHaveBeenCalledWith({
      month: '2026-12',
      studentId: 3,
      subjectId: 1,
      status: 'COMPLETED',
      includeDead: true,
      page: 1,
      size: EXPORT_PAGE_SIZE,
    })
  })

  it('exportOperationLogs 使用全局筛选并导出', async () => {
    oplogApi.listGlobalOperationLogs.mockResolvedValueOnce(pageOf([makeLog()], 1))
    const count = await exportOperationLogs({
      studentId: 5,
      objectType: 'STUDENT',
      action: 'STUDENT_PRICE_UPDATE',
      fromDate: '2026-12-01',
      toDate: '2026-12-31',
    })

    expect(count).toBe(1)
    expect(oplogApi.listGlobalOperationLogs).toHaveBeenCalledWith({
      studentId: 5,
      objectType: 'STUDENT',
      action: 'STUDENT_PRICE_UPDATE',
      fromDate: '2026-12-01',
      toDate: '2026-12-31',
      page: 1,
      size: EXPORT_PAGE_SIZE,
    })
  })

  it('行转换：金额分转元、空值归一为空串', () => {
    const billRows: ExportRow[] = billExportRows([makeBill()])
    expect(billRows[0]).toEqual([
      '2026-12',
      '张三',
      '未收',
      300,
      '语文：10节 × 300元 = 300元',
      0,
      '',
      '',
      '',
      '2026-12-01 09:00:00',
    ])

    const lessonRows: ExportRow[] = lessonExportRows([makeLesson()])
    expect(lessonRows[0]).toEqual([
      '2026-12-10',
      '上午',
      '09:00-10:30',
      '张三',
      '语文',
      '已完成',
      90,
      90,
      0,
      '',
      0,
      '正常排课',
      '',
      '2026-12',
      '',
      '有',
    ])
  })
})

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function makeBill(): BillListItemVO {
  return {
    id: 1,
    month: '2026-12',
    studentId: 7,
    studentName: '张三',
    totalAmount: 30000,
    status: 'UNPAID',
    statusLabel: '未收',
    paidDate: null,
    remark: '',
    items: [
      {
        id: 1,
        subjectId: 1,
        subjectName: '语文',
        itemType: 'NORMAL',
        itemTypeLabel: '正常课时',
        sourceMonth: '2026-12',
        lessonCount: 10,
        unitPrice: 30000,
        subtotal: 30000,
      },
    ],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2026-12-01 09:00:00',
    updatedAt: '2026-12-01 09:00:00',
  }
}

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function makeLesson(): LessonListItemVO {
  return {
    id: 10,
    studentId: 7,
    studentName: '张三',
    subjectId: 1,
    subjectName: '语文',
    courseId: 1,
    lessonDate: '2026-12-10',
    slotId: 1,
    slotName: '上午',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: 90,
    shortMinutes: 0,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    status: 'COMPLETED',
    statusLabel: '已完成',
    pausedPending: false,
    originType: 'NORMAL',
    originTypeLabel: '正常排课',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    deferredFromDate: null,
    billId: null,
    billMonth: '2026-12',
    remark: '',
    hasNote: true,
    createdAt: '2026-12-01 09:00:00',
    updatedAt: '2026-12-10 10:30:00',
  }
}

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function makeLog(): OperationLogVO {
  return {
    id: 100,
    studentId: 5,
    studentName: '张三',
    objectType: 'STUDENT',
    objectTypeLabel: '学生',
    objectId: 5,
    action: 'STUDENT_PRICE_UPDATE',
    actionLabel: '修改单价',
    fromStatus: null,
    fromStatusLabel: null,
    toStatus: null,
    toStatusLabel: null,
    remark: '调价',
    extra: null,
    attachments: [],
    actorId: 1,
    actorName: '王老师',
    sourceClient: 'web-admin',
    sourceClientLabel: '管理后台',
    traceId: 'trace-1',
    createdAt: '2026-12-02 10:00:00',
  }
}
