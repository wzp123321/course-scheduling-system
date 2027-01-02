import { request } from './request'
import type { DictMap, EnumDict, RegionVO } from '@/types/common'

/** #6 POST /api/meta/enums 枚举字典（唯一来源，前端不复制枚举定义） */
export const getEnums = (): Promise<EnumDict> => {
  return request.post<EnumDict>('/meta/enums', undefined)
};

/** POST /api/meta/dicts 公共字典（含停用项，写/选只消费 enabled）。 */
export const getDicts = (): Promise<DictMap> => {
  return request.post<DictMap>('/meta/dicts', undefined)
};

/** 省市区联动查询：level 1 省 / 2 市 / 3 区县，parentCode 为上级 6 位代码。 */
export interface RegionQuery {
  level?: number
  parentCode?: string
}

/** POST /api/meta/regions 行政区划联动。 */
export const getRegions = (query: RegionQuery = {}): Promise<RegionVO[]> => {
  return request.post<RegionVO[]>('/meta/regions', query)
};
