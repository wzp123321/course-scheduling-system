import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const metaApi = vi.hoisted(() => ({ getDicts: vi.fn() }))
vi.mock('@/api/meta', () => metaApi)

import { useDictsStore } from '../dicts'
import type { DictMap } from '@/types/common'

const dicts: DictMap = {
  grade: [
    { code: 'PRIMARY_1', label: '一年级', sortOrder: 1, enabled: true },
    { code: 'LEGACY_OLD', label: '实验班', sortOrder: 99, enabled: false },
  ],
  attendance_reason: [
    { code: 'ILLNESS', label: '生病', sortOrder: 1, enabled: true },
    { code: 'OTHER', label: '其他', sortOrder: 2, enabled: false },
  ],
}

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((res) => {
    resolve = res
  })
  return { promise, resolve }
};

beforeEach(() => {
  setActivePinia(createPinia())
  metaApi.getDicts.mockReset()
})

describe('stores/dicts 公共字典缓存', () => {
  it('options 只含启用项，labelOf 仍可解析停用项与未知 code', async () => {
    metaApi.getDicts.mockResolvedValue(dicts)
    const store = useDictsStore()
    await store.ensureLoaded()
    expect(store.options('grade')).toEqual([{ label: '一年级', value: 'PRIMARY_1' }])
    expect(store.options('attendance_reason')).toEqual([{ label: '生病', value: 'ILLNESS' }])
    expect(store.labelOf('grade', 'LEGACY_OLD')).toBe('实验班')
    expect(store.labelOf('attendance_reason', 'OTHER')).toBe('其他')
    expect(store.labelOf('grade', 'UNKNOWN')).toBe('UNKNOWN')
    expect(store.labelOf('grade', '')).toBe('')
    expect(store.options('unknown')).toEqual([])
  })

  it('并发加载复用同一请求，加载成功后可刷新合并', async () => {
    const pending = deferred<DictMap>()
    metaApi.getDicts.mockReturnValue(pending.promise)
    const store = useDictsStore()
    const first = store.ensureLoaded()
    const second = store.ensureLoaded()
    pending.resolve(dicts)
    await Promise.all([first, second])
    expect(metaApi.getDicts).toHaveBeenCalledTimes(1)
    expect(store.loaded).toBe(true)
    await store.ensureLoaded()
    expect(metaApi.getDicts).toHaveBeenCalledTimes(1)

    metaApi.getDicts.mockResolvedValue({
      ...dicts,
      attendance_reason: [{ code: 'OTHER', label: '其他', sortOrder: 1, enabled: true }],
    })
    await store.refresh()
    expect(metaApi.getDicts).toHaveBeenCalledTimes(2)
    expect(store.options('attendance_reason')).toEqual([{ label: '其他', value: 'OTHER' }])
  })

  it('失败不抛出，旧缓存保留，下次允许重试', async () => {
    metaApi.getDicts.mockRejectedValueOnce(new Error('network'))
    const store = useDictsStore()
    await expect(store.ensureLoaded()).resolves.toBeUndefined()
    expect(store.loaded).toBe(false)

    metaApi.getDicts.mockResolvedValue(dicts)
    await store.ensureLoaded()
    expect(store.loaded).toBe(true)

    metaApi.getDicts.mockRejectedValueOnce(new Error('network'))
    await store.refresh()
    expect(store.loaded).toBe(true)
    expect(store.options('grade')).toEqual([{ label: '一年级', value: 'PRIMARY_1' }])
  })
})
