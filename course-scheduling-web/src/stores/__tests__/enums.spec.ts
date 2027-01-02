import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const metaApi = vi.hoisted(() => ({ getEnums: vi.fn() }))
vi.mock('@/api/meta', () => metaApi)

import { ENUM_NAMES, useEnumsStore } from '../enums'
import type { EnumDict } from '@/types/common'

const dict: EnumDict = {
  lessonStatus: [
    { code: 'PENDING', label: '待上课' },
    { code: 'COMPLETED', label: '已完成' },
    { code: 'PAUSED_PENDING', label: '暂停待排', derived: true },
  ],
  studentStatus: [{ code: 'ACTIVE', label: '在读' }],
  operationAction: [{ code: 'LESSON_COMPLETE', label: '完成课次', objectType: 'LESSON' }],
}

const deferred = <T>() => {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
};

beforeEach(() => {
  setActivePinia(createPinia())
  metaApi.getEnums.mockReset()
})

describe('stores/enums 字典缓存', () => {
  it('ENUM_NAMES 覆盖契约 §3.1 的 17 个枚举（无重复）', () => {
    expect(ENUM_NAMES).toHaveLength(17)
    expect(new Set(ENUM_NAMES).size).toBe(17)
    expect(ENUM_NAMES).toContain('lessonStatus')
    expect(ENUM_NAMES).toContain('deferredOutcome')
  })

  it('ensureLoaded 拉取并填充字典，loaded=true', async () => {
    metaApi.getEnums.mockResolvedValue(dict)
    const enums = useEnumsStore()
    expect(enums.loaded).toBe(false)
    await enums.ensureLoaded()
    expect(metaApi.getEnums).toHaveBeenCalledTimes(1)
    expect(enums.loaded).toBe(true)
    expect(enums.items('lessonStatus')).toHaveLength(3)
    expect(enums.dict.studentStatus).toEqual(dict.studentStatus)
  })

  it('已加载后 ensureLoaded 不重复请求，refresh 强制重拉', async () => {
    metaApi.getEnums.mockResolvedValue(dict)
    const enums = useEnumsStore()
    await enums.ensureLoaded()
    await enums.ensureLoaded()
    expect(metaApi.getEnums).toHaveBeenCalledTimes(1)

    metaApi.getEnums.mockResolvedValue({ ...dict, studentStatus: [{ code: 'PAUSED', label: '暂停' }] })
    await enums.refresh()
    expect(metaApi.getEnums).toHaveBeenCalledTimes(2)
    expect(enums.items('studentStatus')).toEqual([{ code: 'PAUSED', label: '暂停' }])
  })

  it('并发 ensureLoaded 复用同一次请求，只调用一次接口', async () => {
    const pending = deferred<EnumDict>()
    metaApi.getEnums.mockReturnValue(pending.promise)
    const enums = useEnumsStore()

    const p1 = enums.ensureLoaded()
    const p2 = enums.ensureLoaded()
    pending.resolve(dict)
    await Promise.all([p1, p2])
    expect(metaApi.getEnums).toHaveBeenCalledTimes(1)
    expect(enums.loaded).toBe(true)
    expect(enums.items('lessonStatus')).toHaveLength(3)
  })

  it('拉取失败不抛出、loaded 保持 false，下次可重试', async () => {
    metaApi.getEnums.mockRejectedValueOnce(new Error('network'))
    const enums = useEnumsStore()
    await expect(enums.ensureLoaded()).resolves.toBeUndefined()
    expect(enums.loaded).toBe(false)

    metaApi.getEnums.mockResolvedValue(dict)
    await enums.ensureLoaded()
    expect(enums.loaded).toBe(true)
    expect(metaApi.getEnums).toHaveBeenCalledTimes(2)
  })

  it('强制刷新失败时保留旧字典与 loaded=true', async () => {
    metaApi.getEnums.mockResolvedValue(dict)
    const enums = useEnumsStore()
    await enums.ensureLoaded()

    metaApi.getEnums.mockRejectedValueOnce(new Error('network'))
    await enums.refresh()
    expect(enums.loaded).toBe(true)
    expect(enums.items('lessonStatus')).toHaveLength(3)
  })
})

describe('stores/enums 取值辅助', () => {
  beforeEach(async () => {
    metaApi.getEnums.mockResolvedValue(dict)
    await useEnumsStore().ensureLoaded()
  })

  it('items：未加载 / 未知枚举名返回空数组', () => {
    const enums = useEnumsStore()
    expect(enums.items('gender')).toEqual([])
    expect(enums.items('unknown' as never)).toEqual([])
  })

  it('options：默认过滤 derived，includeDerived 可包含', () => {
    const enums = useEnumsStore()
    expect(enums.options('lessonStatus')).toEqual([
      { label: '待上课', value: 'PENDING' },
      { label: '已完成', value: 'COMPLETED' },
    ])
    expect(enums.options('lessonStatus', { includeDerived: true })).toHaveLength(3)
    expect(enums.options('gender')).toEqual([])
  })

  it('labelOf / actionLabel：空值返回空串，未命中以 code 兜底', () => {
    const enums = useEnumsStore()
    expect(enums.labelOf('lessonStatus', 'PENDING')).toBe('待上课')
    expect(enums.labelOf('lessonStatus', 'UNKNOWN')).toBe('UNKNOWN')
    expect(enums.labelOf('lessonStatus', null)).toBe('')
    expect(enums.labelOf('lessonStatus', '')).toBe('')
    expect(enums.labelOf('lessonStatus', undefined)).toBe('')
    expect(enums.actionLabel('LESSON_COMPLETE')).toBe('完成课次')
    expect(enums.actionLabel('NOT_FOUND')).toBe('NOT_FOUND')
  })
})
