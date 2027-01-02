/**
 * 收费单只读查询接口（契约 §9.1 / §9.2）。
 * 小程序不实现任何账务写操作（标记已收 / 撤销等走 Web 后台）。
 */
import { request, buildQueryString } from '../utils/request';
import { Bill, BillDetail, BillStatus } from '../types/index';

/** §9.1 收费单列表：month=YYYY-MM，status 为 billStatus code */
export const fetchBills = (
  month: string,
  status?: BillStatus,
  page = 1,
  size = 20
): Promise<{ list: Bill[]; total: number; page: number; size: number }> => {
  const query = buildQueryString({ month, page, size, status });
  return request<{ list: Bill[]; total: number; page: number; size: number }>(
    `/api/bills${query}`,
    'POST',
    {}
  );
};

/** §9.2 收费单详情（含 items、deductions、operationLogs） */
export const fetchBillDetail = (id: number): Promise<BillDetail> => {
  return request<BillDetail>(`/api/bills/${id}`, 'POST', {});
};
