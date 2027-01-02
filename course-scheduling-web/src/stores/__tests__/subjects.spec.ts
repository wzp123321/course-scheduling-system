import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const subjectApi = vi.hoisted(() => ({ listSubjects: vi.fn() }))
vi.mock('@/api/subject', () => subjectApi)

import { useSubjectsStore } from '../subjects'
import type { SubjectVO } from '@/types/subject'

const makeSubject = (id: number, name: string, enabled = true): SubjectVO => {
  return { id, name, enabled, sortOrder: id, studentCount: 0, priceMin: null, priceMax: null }
};

const subjects: SubjectVO[] = [makeSubject(1, '语文'), makeSubject(2, '数学')]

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
  subjectApi.listSubjects.mockReset()
})

describe('stores/subjects 缓存加载', () => {
  it('loadEnabled 带 enabledOnly=true 并写入 enabled', async () => {
    subjectApi.listSubjects.mockResolvedValue(subjects)
    const store = useSubjectsStore()
    await expect(store.loadEnabled()).resolves.toEqual(subjects)
    expect(subjectApi.listSubjects).toHaveBeenCalledWith({ enabledOnly: true })
    expect(store.enabled).toEqual(subjects)
    expect(store.enabledLoaded).toBe(true)
    expect(store.allLoaded).toBe(false)
  })

  it('loadEnabled 命中缓存不重复请求，force 时刷新', async () => {
    subjectApi.listSubjects.mockResolvedValue(subjects)
    const store = useSubjectsStore()
    await store.loadEnabled()
    await store.loadEnabled()
    expect(subjectApi.listSubjects).toHaveBeenCalledTimes(1)

    const next = [...subjects, makeSubject(3, '英语')]
    subjectApi.listSubjects.mockResolvedValue(next)
    await expect(store.loadEnabled(true)).resolves.toEqual(next)
    expect(subjectApi.listSubjects).toHaveBeenCalledTimes(2)
    expect(store.enabled).toHaveLength(3)
  })

  it('loadAll 不带 enabledOnly 且独立缓存', async () => {
    subjectApi.listSubjects.mockResolvedValue([...subjects, makeSubject(3, '历史', false)])
    const store = useSubjectsStore()
    await store.loadAll()
    expect(subjectApi.listSubjects).toHaveBeenCalledWith()
    expect(store.all).toHaveLength(3)
    expect(store.allLoaded).toBe(true)
    expect(store.enabledLoaded).toBe(false)

    await store.loadEnabled()
    expect(subjectApi.listSubjects).toHaveBeenLastCalledWith({ enabledOnly: true })
  })

  it('并发调用复用同一 Promise，只请求一次', async () => {
    const pending = deferred<SubjectVO[]>()
    subjectApi.listSubjects.mockReturnValue(pending.promise)
    const store = useSubjectsStore()

    const p1 = store.loadEnabled()
    const p2 = store.loadEnabled()
    expect(subjectApi.listSubjects).toHaveBeenCalledTimes(1)
    pending.resolve(subjects)
    await Promise.all([p1, p2])
    expect(store.enabled).toEqual(subjects)
    expect(store.enabledLoaded).toBe(true)
  })

  it('接口失败时 resolve 空数组、不标记已加载，之后可重试', async () => {
    subjectApi.listSubjects.mockRejectedValueOnce(new Error('network'))
    const store = useSubjectsStore()
    await expect(store.loadEnabled()).resolves.toEqual([])
    expect(store.enabledLoaded).toBe(false)

    subjectApi.listSubjects.mockResolvedValueOnce(subjects)
    await expect(store.loadEnabled()).resolves.toEqual(subjects)
    expect(store.enabledLoaded).toBe(true)
  })

  it('接口返回非数组时容错为空数组但标记已加载', async () => {
    subjectApi.listSubjects.mockResolvedValueOnce(null as unknown as SubjectVO[])
    const store = useSubjectsStore()
    await expect(store.loadEnabled()).resolves.toEqual([])
    expect(store.enabledLoaded).toBe(true)
    expect(store.enabled).toEqual([])
  })
})
