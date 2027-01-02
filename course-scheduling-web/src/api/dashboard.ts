import { request } from './request'
import type { DashboardStatsVO, DashboardTrendVO } from '@/types/dashboard'

/** 看板接口（契约 §13.1 / frontend-design §3.5 端点 44）。返回值均为已解包 data。 */

/** #44 POST /api/dashboard/stats 看板四项指标（month 必填，YYYY-MM） */
export const getDashboardStats = (month: string): Promise<DashboardStatsVO> => {
  return request.post<DashboardStatsVO>('/dashboard/stats', undefined, { params: { month } })
};

/** POST /api/dashboard/trend 近 6 个月趋势（endMonth 为末月 YYYY-MM，返回固定 6 条升序，金额单位分） */
export const getDashboardTrend = (endMonth: string): Promise<DashboardTrendVO> => {
  return request.post<DashboardTrendVO>('/dashboard/trend', { endMonth })
};
