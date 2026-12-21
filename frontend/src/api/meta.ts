import { request } from './request'
import type { EnumDict } from '@/types/common'

/** #6 GET /api/meta/enums 枚举字典（唯一来源，前端不复制枚举定义） */
export function getEnums(): Promise<EnumDict> {
  return request.get<EnumDict>('/meta/enums')
}
