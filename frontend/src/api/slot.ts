import { request } from './request'
import type { SlotSaveReq, SlotSortReq, SlotVO } from '@/types/slot'

/** #19 GET /api/slots 时段模板列表（当前教师，sortOrder ASC, id ASC） */
export function listSlots(): Promise<SlotVO[]> {
  return request.get<SlotVO[]>('/slots')
}

/** #20 POST /api/slots 新增时段 */
export function createSlot(req: SlotSaveReq): Promise<SlotVO> {
  return request.post<SlotVO>('/slots', req)
}

/** #21 PUT /api/slots/{id} 编辑时段（全量覆盖 name / startTime / endTime） */
export function updateSlot(id: number, req: SlotSaveReq): Promise<SlotVO> {
  return request.put<SlotVO>(`/slots/${id}`, req)
}

/** #22 DELETE /api/slots/{id} 删除时段（已排课次保留时段快照） */
export function deleteSlot(id: number): Promise<null> {
  return request.delete<null>(`/slots/${id}`)
}

/** #23 PUT /api/slots/sort 时段排序（slotIds 必须是全部时段 ID 的一个排列） */
export function sortSlots(req: SlotSortReq): Promise<SlotVO[]> {
  return request.put<SlotVO[]>('/slots/sort', req)
}
