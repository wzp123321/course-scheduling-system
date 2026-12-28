import { request } from './request'
import type { DictMap, EnumDict } from '@/types/common'

/** #6 POST /api/meta/enums 枚举字典（唯一来源，前端不复制枚举定义） */
export function getEnums(): Promise<EnumDict> {
  return request.post<EnumDict>('/meta/enums', undefined)
}

/** POST /api/meta/dicts 公共字典（含停用项，写/选只消费 enabled）。 */
export function getDicts(): Promise<DictMap> {
  return request.post<DictMap>('/meta/dicts', undefined)
}
