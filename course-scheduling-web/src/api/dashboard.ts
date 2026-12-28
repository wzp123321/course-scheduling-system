import { request } from './request'
import type { DashboardStatsVO } from '@/types/dashboard'

/** 看板接口（契约 §13.1 / frontend-design §3.5 端点 44）。返回值均为已解包 data。 */

/** #44 POST /api/dashboard/stats 看板四项指标（month 必填，YYYY-MM） */
export function getDashboardStats(month: string): Promise<DashboardStatsVO> {
  return request.post<DashboardStatsVO>('/dashboard/stats', undefined, { params: { month } })
}
