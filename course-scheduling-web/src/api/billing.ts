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

/** #34 POST /api/bills 收费单列表（列表项已含 items / deductions，可直接展开） */
export const listBills = (query: BillListQuery = {}): Promise<PageResult<BillListItemVO>> => {
  return request.post<PageResult<BillListItemVO>>('/bills', undefined, { params: query })
};

/** #35 POST /api/bills/{id} 收费单详情（含 operationLogs） */
export const getBill = (id: number): Promise<BillDetailVO> => {
  return request.post<BillDetailVO>(`/bills/${id}`, undefined)
};

/** POST /api/bills/paid-month 按实际收款日期所在月筛选的已收收费单（工作台月度明细复用） */
export const getPaidMonthBills = (query: { month?: string; page?: number; size?: number } = {}): Promise<BillPaidMonthVO> => {
  return request.post<BillPaidMonthVO>('/bills/paid-month', undefined, { params: query })
};

/** #36 POST /api/bills/{id}/mark-paid 标记已收（UNPAID → PAID） */
export const markBillPaid = (id: number, req: BillMarkPaidReq): Promise<BillDetailVO> => {
  return request.post<BillDetailVO>(`/bills/${id}/mark-paid`, req)
};

/** #37 POST /api/bills/{id}/revoke-paid 撤销收款（PAID → UNPAID） */
export const revokeBillPaid = (id: number, req: BillRevokePaidReq): Promise<BillDetailVO> => {
  return request.post<BillDetailVO>(`/bills/${id}/revoke-paid`, req)
};

/** #38 POST /api/refunds 退费单列表 */
export const listRefunds = (query: RefundListQuery = {}): Promise<PageResult<RefundListItemVO>> => {
  return request.post<PageResult<RefundListItemVO>>('/refunds', undefined, { params: query })
};

/** #39 POST /api/refunds/{id} 退费单详情（含 operationLogs） */
export const getRefund = (id: number): Promise<RefundDetailVO> => {
  return request.post<RefundDetailVO>(`/refunds/${id}`, undefined)
};

/** #40 POST /api/refunds/{id}/mark-refunded 标记已退（PENDING_REFUND → REFUNDED） */
export const markRefundRefunded = (id: number, req: RefundMarkRefundedReq): Promise<RefundDetailVO> => {
  return request.post<RefundDetailVO>(`/refunds/${id}/mark-refunded`, req)
};

/** #41 POST /api/refund-pendings 未挂账退款列表（跨月，无月份过滤） */
export const listRefundPendings = (query: RefundPendingListQuery = {}): Promise<PageResult<RefundPendingVO>> => {
  return request.post<PageResult<RefundPendingVO>>('/refund-pendings', undefined, { params: query })
};

/** #42 POST /api/refund-pendings/{id}/transfer 标记已转账（PENDING → PROCESSED） */
export const transferRefundPending = (id: number, req: RefundPendingTransferReq): Promise<RefundPendingVO> => {
  return request.post<RefundPendingVO>(`/refund-pendings/${id}/transfer`, req)
};
