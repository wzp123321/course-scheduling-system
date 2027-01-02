import { request } from './request'
import type { RequestConfig } from './request'
import type {
  ScheduleGridQuery,
  ScheduleGridVO,
  ScheduleSaveReq,
  ScheduleSaveResultVO,
} from '@/types/schedule'

/**
 * 排课接口（契约 §8.1 / §8.2，frontend-design §3.5 端点 32–33）。
 * 返回值均为已解包 data；业务错误提示由请求层统一弹出。
 */

/** #32 POST /api/schedule 排课网格数据（subjectId 必填，month=YYYY-MM） */
export const getSchedule = (params: ScheduleGridQuery, config?: RequestConfig): Promise<ScheduleGridVO> => {
  return request.post<ScheduleGridVO>('/schedule', undefined, { params, ...config })
};

/** #33 POST /api/schedule/save 批量保存排课（changes 按数组顺序逐条处理） */
export const saveSchedule = (payload: ScheduleSaveReq, config?: RequestConfig): Promise<ScheduleSaveResultVO> => {
  return request.post<ScheduleSaveResultVO>('/schedule/save', payload, config)
};

/** 详设命名别名（与 getSchedule 等价） */
export const getScheduleGrid = getSchedule
