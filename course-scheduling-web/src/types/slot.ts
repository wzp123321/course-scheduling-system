/** 时段模板（契约 §6 SlotVO；plannedMinutes = endTime - startTime，由服务端推导） */
export interface SlotVO {
  id: number
  name: string
  /** 'HH:mm' */
  startTime: string
  /** 'HH:mm' */
  endTime: string
  /** 计划时长（分钟，服务端推导） */
  plannedMinutes: number
  sortOrder: number
}

/** 新增 / 编辑时段请求体（契约 §6.2 / §6.3；编辑为全量覆盖；名称缺省由服务端按起止时间生成） */
export interface SlotSaveReq {
  /** 可选；不传时服务端自动生成「HH:mm-HH:mm」 */
  name?: string
  /** 'HH:mm' */
  startTime: string
  /** 'HH:mm'，须晚于 startTime */
  endTime: string
}

/** 时段排序请求体（契约 §6.5：必须恰好是当前教师全部时段 ID 的一个排列） */
export interface SlotSortReq {
  slotIds: number[]
}

/** 别名：与 SlotSaveReq 等价 */
export type SlotSaveRequest = SlotSaveReq
/** 别名：与 SlotSortReq 等价 */
export type SlotSortRequest = SlotSortReq
