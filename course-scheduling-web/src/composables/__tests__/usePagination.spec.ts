import { describe, expect, it, vi } from 'vitest'
import type { PageResult } from '@/types/common'
import { usePagination } from '../usePagination'

const page = <T>(list: T[], total: number, p = 1, size = 20): PageResult<T> => {
  return { list, total, page: p, size }
};

interface Deferred<T> {
  promise: Promise<T>
  resolve: (value: T) => void
  reject: (reason?: unknown) => void
}

const deferred = <T>(): Deferred<T> => {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
};

/** 等待微任务队列清空 */
const flush = async (): Promise<void> => {
  await new Promise((resolve) => setTimeout(resolve, 0))
};

describe('composables/usePagination', () => {
  it('默认 page=1 / size=20 / loaded=false，load 后填充 list / total / loaded', async () => {
    const fetcher = vi.fn(async ({ page: p, size: s }) => page([{ id: 1 }, { id: 2 }], 2, p, s))
    const pg = usePagination<{ id: number }>(fetcher)
    expect(pg.page.value).toBe(1)
    expect(pg.size.value).toBe(20)
    expect(pg.loaded.value).toBe(false)
    expect(fetcher).not.toHaveBeenCalled()

    await pg.load()
    expect(fetcher).toHaveBeenCalledWith({ page: 1, size: 20 })
    expect(pg.list.value).toEqual([{ id: 1 }, { id: 2 }])
    expect(pg.total.value).toBe(2)
    expect(pg.loaded.value).toBe(true)
    expect(pg.loading.value).toBe(false)
  })

  it('search() 回到第 1 页；onSizeChange 改 size 并回到第 1 页', async () => {
    const fetcher = vi.fn(async ({ page: p, size: s }) => page<number>([], 0, p, s))
    const pg = usePagination<number>(fetcher)
    pg.page.value = 3
    await pg.load()
    expect(fetcher).toHaveBeenLastCalledWith({ page: 3, size: 20 })

    await pg.search()
    expect(pg.page.value).toBe(1)
    expect(fetcher).toHaveBeenLastCalledWith({ page: 1, size: 20 })

    pg.page.value = 2
    pg.onSizeChange(50)
    await flush()
    expect(pg.size.value).toBe(50)
    expect(pg.page.value).toBe(1)
    expect(fetcher).toHaveBeenLastCalledWith({ page: 1, size: 50 })
  })

  it('请求序号：仅采纳最后一次请求的响应，旧响应不覆盖新数据也不复位 loading', async () => {
    const first = deferred<PageResult<number>>()
    const second = deferred<PageResult<number>>()
    const fetcher = vi.fn(() => {
      const call = fetcher.mock.calls.length
      return call === 1 ? first.promise : second.promise
    })
    const pg = usePagination<number>(fetcher)

    const p1 = pg.load() // page 1
    pg.onPageChange(2) // page 2
    expect(pg.page.value).toBe(2)
    const p2 = pg.load() // page 2 (第二次 load；onPageChange 内的 load 是另一次)
    expect(fetcher).toHaveBeenCalledTimes(3)

    // 最后一次请求（第 3 次）先返回
    second.resolve(page([3], 30, 2, 20))
    await p2
    expect(pg.list.value).toEqual([3])
    expect(pg.total.value).toBe(30)
    expect(pg.loading.value).toBe(false)

    // 旧请求后返回：应被丢弃，且不改变 loading
    first.resolve(page([1, 2], 99, 1, 20))
    await p1
    await flush()
    expect(pg.list.value).toEqual([3])
    expect(pg.total.value).toBe(30)
    expect(pg.loading.value).toBe(false)
  })

  it('reload()：当前页为空且 page>1 时自动回退一页重新加载', async () => {
    const fetcher = vi.fn(async ({ page: p, size: s }) => {
      if (p === 2) return page<number>([], 20, p, s)
      return page([1, 2], 20, p, s)
    })
    const pg = usePagination<number>(fetcher)
    pg.page.value = 2
    await pg.reload()
    expect(fetcher).toHaveBeenNthCalledWith(1, { page: 2, size: 20 })
    expect(fetcher).toHaveBeenNthCalledWith(2, { page: 1, size: 20 })
    expect(pg.page.value).toBe(1)
    expect(pg.list.value).toEqual([1, 2])
  })

  it('reload()：当前页非空时不回退；page=1 空页也不回退', async () => {
    const fetcher = vi.fn(async ({ page: p, size: s }) => page([1], 1, p, s))
    const pg = usePagination<number>(fetcher)
    pg.page.value = 2
    await pg.reload()
    expect(pg.page.value).toBe(2)
    expect(fetcher).toHaveBeenCalledTimes(1)

    const emptyFetcher = vi.fn(async ({ page: p, size: s }) => page<number>([], 0, p, s))
    const pg2 = usePagination<number>(emptyFetcher)
    await pg2.reload()
    expect(pg2.page.value).toBe(1)
    expect(emptyFetcher).toHaveBeenCalledTimes(1)
  })

  it('请求失败：loading 复位，保留上次数据且不抛出', async () => {
    const fetcher = vi
      .fn()
      .mockResolvedValueOnce(page([1, 2], 2))
      .mockRejectedValueOnce(new Error('network'))

    const pg = usePagination<number>(fetcher)
    await pg.load()
    expect(pg.list.value).toEqual([1, 2])

    await expect(pg.reload()).resolves.toBeUndefined()
    expect(pg.loading.value).toBe(false)
    expect(pg.list.value).toEqual([1, 2])
    expect(pg.total.value).toBe(2)
  })

  it('immediate=true 时创建即加载；defaultSize 可配置', async () => {
    const fetcher = vi.fn(async ({ page: p, size: s }) => page<number>([], 0, p, s))
    const pg = usePagination<number>(fetcher, { defaultSize: 10, immediate: true })
    await flush()
    expect(pg.size.value).toBe(10)
    expect(fetcher).toHaveBeenCalledWith({ page: 1, size: 10 })
  })
})
