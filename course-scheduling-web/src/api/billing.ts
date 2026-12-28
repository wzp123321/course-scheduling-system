import { request } from './request'
import type { PageResult } from '@/types/common'
import type {
  BillDetailVO,
  BillListQuery,
  BillListItemVO,
  BillMarkPaidReq,
  BillPaidMonthVO,
  BillRevokePaidReq,
  RefundDetailVO,
  RefundListQuery,
  RefundListItemVO,
  RefundMarkRefundedReq,
  RefundPendingListQuery,
  RefundPendingTransferReq,
  RefundPendingVO,
} from '@/types/billing'

/**
 * 账务接口（契约 §9–§11，frontend-design §3.5 端点 34–42）。
 * 返回值均为已解包 data；业务错误提示由请求层统一弹出；可选 query 由请求层 cleanParams 清洗。
 */

/** #34 GET /api/bills 收费单列表（列表项已含 items / deductions，可直接展开） */
export function listBills(query: BillListQuery = {}): Promise<PageResult<BillListItemVO>> {
  return request.get<PageResult<BillListItemVO>>('/bills', { params: query })
}

/** #35 GET /api/bills/{id} 收费单详情（含 operationLogs） */
export function getBill(id: number): Promise<BillDetailVO> {
  return request.get<BillDetailVO>(`/bills/${id}`)
}

/** GET /api/bills/paid-month 按实际收款日期所在月筛选的已收收费单（工作台月度明细复用） */
export function getPaidMonthBills(query: { month?: string; page?: number; size?: number } = {}): Promise<BillPaidMonthVO> {
  return request.get<BillPaidMonthVO>('/bills/paid-month', { params: query })
}

/** #36 POST /api/bills/{id}/mark-paid 标记已收（UNPAID → PAID） */
export function markBillPaid(id: number, req: BillMarkPaidReq): Promise<BillDetailVO> {
  return request.post<BillDetailVO>(`/bills/${id}/mark-paid`, req)
}

/** #37 POST /api/bills/{id}/revoke-paid 撤销收款（PAID → UNPAID） */
export function revokeBillPaid(id: number, req: BillRevokePaidReq): Promise<BillDetailVO> {
  return request.post<BillDetailVO>(`/bills/${id}/revoke-paid`, req)
}

/** #38 GET /api/refunds 退费单列表 */
export function listRefunds(query: RefundListQuery = {}): Promise<PageResult<RefundListItemVO>> {
  return request.get<PageResult<RefundListItemVO>>('/refunds', { params: query })
}

/** #39 GET /api/refunds/{id} 退费单详情（含 operationLogs） */
export function getRefund(id: number): Promise<RefundDetailVO> {
  return request.get<RefundDetailVO>(`/refunds/${id}`)
}

/** #40 POST /api/refunds/{id}/mark-refunded 标记已退（PENDING_REFUND → REFUNDED） */
export function markRefundRefunded(id: number, req: RefundMarkRefundedReq): Promise<RefundDetailVO> {
  return request.post<RefundDetailVO>(`/refunds/${id}/mark-refunded`, req)
}

/** #41 GET /api/refund-pendings 未挂账退款列表（跨月，无月份过滤） */
export function listRefundPendings(query: RefundPendingListQuery = {}): Promise<PageResult<RefundPendingVO>> {
  return request.get<PageResult<RefundPendingVO>>('/refund-pendings', { params: query })
}

/** #42 POST /api/refund-pendings/{id}/transfer 标记已转账（PENDING → PROCESSED） */
export function transferRefundPending(id: number, req: RefundPendingTransferReq): Promise<RefundPendingVO> {
  return request.post<RefundPendingVO>(`/refund-pendings/${id}/transfer`, req)
}
