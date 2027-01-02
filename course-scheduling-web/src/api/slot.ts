import { request } from './request'
import type { SlotSaveReq, SlotSortReq, SlotVO } from '@/types/slot'

/** #19 POST /api/slots 时段模板列表（当前教师，sortOrder ASC, id ASC） */
export const listSlots = (): Promise<SlotVO[]> => {
  return request.post<SlotVO[]>('/slots', undefined)
};

/** #20 POST /api/slots 新增时段 */
export const createSlot = (req: SlotSaveReq): Promise<SlotVO> => {
  return request.post<SlotVO>('/slots/create', req)
};

/** #21 POST /api/slots/{id} 编辑时段（全量覆盖 name / startTime / endTime） */
export const updateSlot = (id: number, req: SlotSaveReq): Promise<SlotVO> => {
  return request.post<SlotVO>(`/slots/${id}`, req)
};

/** #22 POST /api/slots/{id}/delete 删除时段（已排课次保留时段快照） */
export const deleteSlot = (id: number): Promise<null> => {
  return request.post<null>(`/slots/${id}/delete`, undefined)
};

/** #23 POST /api/slots/sort 时段排序（slotIds 必须是全部时段 ID 的一个排列） */
export const sortSlots = (req: SlotSortReq): Promise<SlotVO[]> => {
  return request.post<SlotVO[]>('/slots/sort', req)
};
