import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const metaApi = vi.hoisted(() => ({ getRegions: vi.fn() }))
vi.mock('@/api/meta', () => metaApi)

import { useRegionsStore } from '../regions'
import type { RegionVO } from '@/types/common'

const regions: Record<string, RegionVO[]> = {
  '1:': [
    { code: '310000', name: '上海市', parentCode: '000000', level: 1 },
    { code: '330000', name: '浙江省', parentCode: '000000', level: 1 },
  ],
  '2:330000': [{ code: '330100', name: '杭州市', parentCode: '330000', level: 2 }],
  '2:310000': [{ code: '310000', name: '上海市', parentCode: '310000', level: 2 }],
  '3:330100': [
    { code: '330102', name: '上城区', parentCode: '330100', level: 3 },
    { code: '330106', name: '西湖区', parentCode: '330100', level: 3 },
  ],
  '3:310000': [{ code: '310115', name: '浦东新区', parentCode: '310000', level: 3 }],
}

beforeEach(() => {
  setActivePinia(createPinia())
  metaApi.getRegions.mockReset()
  metaApi.getRegions.mockImplementation(async (query: { level: number; parentCode?: string }) => {
    return regions[`${query.level}:${query.parentCode ?? ''}`] ?? []
  })
})

describe('stores/regions 行政区划联动', () => {
  it('按层级与上级代码联动加载并复用缓存', async () => {
    const store = useRegionsStore()
    await store.load(1)
    expect(store.options(1)).toEqual([
      { label: '上海市', value: '310000' },
      { label: '浙江省', value: '330000' },
    ])
    await store.load(2, '330000')
    expect(store.options(2, '330000')).toEqual([{ label: '杭州市', value: '330100' }])
    await store.load(3, '330100')
    expect(store.options(3, '330100').map((o) => o.label)).toEqual(['上城区', '西湖区'])
    expect(store.nameOf('330106')).toBe('西湖区')
    await store.load(1)
    expect(metaApi.getRegions).toHaveBeenCalledTimes(3)
  })

  it('parseAddress 解析省市区与具体地址，兼容直辖市无同名市级', async () => {
    const store = useRegionsStore()
    expect(await store.parseAddress('浙江省杭州市西湖区文三路 100 号')).toEqual({
      provinceCode: '330000',
      cityCode: '330100',
      districtCode: '330106',
      detail: '文三路 100 号',
    })
    expect(await store.parseAddress('上海市浦东新区世纪大道 100 号')).toEqual({
      provinceCode: '310000',
      cityCode: '',
      districtCode: '310115',
      detail: '世纪大道 100 号',
    })
    expect(await store.parseAddress('无匹配地址')).toEqual({
      provinceCode: '',
      cityCode: '',
      districtCode: '',
      detail: '无匹配地址',
    })
  })
})
