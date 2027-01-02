import { ref } from 'vue'
import { defineStore } from 'pinia'
import { getRegions } from '@/api/meta'
import type { RegionVO } from '@/types/common'

/** 行政区划缓存：按 level + parentCode 逐级调用联动接口，避免重复请求。 */
export const useRegionsStore = defineStore('regions', () => {
  const cache = ref<Record<string, RegionVO[]>>({})
  const pending = new Map<string, Promise<RegionVO[]>>()

  const keyOf = (level: number, parentCode?: string): string => {
    return `${level}:${parentCode ?? ''}`
  };

  const items = (level: number, parentCode?: string): RegionVO[] => {
    return cache.value[keyOf(level, parentCode)] ?? []
  };

  const options = (level: number, parentCode?: string): { label: string; value: string }[] => {
    return items(level, parentCode).map((region) => ({ label: region.name, value: region.code }))
  };

  const nameOf = (code: string | undefined): string => {
    if (!code) return ''
    for (const list of Object.values(cache.value)) {
      const found = list.find((region) => region.code === code)
      if (found) return found.name
    }
    return ''
  };

  const load = (level: number, parentCode?: string): Promise<RegionVO[]> => {
    const key = keyOf(level, parentCode)
    if (cache.value[key]) return Promise.resolve(cache.value[key])
    const inflight = pending.get(key)
    if (inflight) return inflight
    const promise = getRegions({ level, ...(parentCode ? { parentCode } : {}) })
      .then((data) => {
        const list = data ?? []
        cache.value = { ...cache.value, [key]: list }
        return list
      })
      .catch(() => [])
      .finally(() => pending.delete(key))
    pending.set(key, promise)
    return promise
  };

  /** 从历史 address 字符串解析省市区与具体地址；匹配不到时全部留在具体地址。 */
  const parseAddress = async (address: string): Promise<{
    provinceCode: string
    cityCode: string
    districtCode: string
    detail: string
  }> => {
    const result = { provinceCode: '', cityCode: '', districtCode: '', detail: address }
    if (!address) return result
    const provinces = await load(1)
    const province = provinces
      .filter((p) => address.startsWith(p.name))
      .sort((a, b) => b.name.length - a.name.length)[0]
    if (!province) return result
    result.provinceCode = province.code
    let rest = address.slice(province.name.length)

    const cities = await load(2, province.code)
    const city = cities
      .filter((c) => c.name !== province.name && rest.startsWith(c.name))
      .sort((a, b) => b.name.length - a.name.length)[0]
    if (city) {
      result.cityCode = city.code
      rest = rest.slice(city.name.length)
    }

    const districts = await load(3, city?.code ?? province.code)
    const district = districts
      .filter((d) => rest.startsWith(d.name))
      .sort((a, b) => b.name.length - a.name.length)[0]
    if (district) {
      result.districtCode = district.code
      rest = rest.slice(district.name.length)
    }
    result.detail = rest
    return result
  };

  return { cache, items, options, nameOf, load, parseAddress }
})
