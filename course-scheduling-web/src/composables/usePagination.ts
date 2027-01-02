import { ref } from 'vue'
import type { Ref } from 'vue'
import type { PageResult } from '@/types/common'

export interface UsePaginationOptions {
  /** 每页条数，默认 20（契约 §1.3 默认值） */
  defaultSize?: number
  /** 创建后立即加载一次，默认 false */
  immediate?: boolean
}

export interface UsePaginationReturn<T> {
  page: Ref<number>
  size: Ref<number>
  total: Ref<number>
  list: Ref<T[]>
  loading: Ref<boolean>
  loaded: Ref<boolean>
  load: () => Promise<void>
  search: () => Promise<void>
  reload: () => Promise<void>
  onSizeChange: (size: number) => void
  onPageChange: (page: number) => void
}

/**
 * 分页表格封装（frontend-design §3.6.6）。
 * - 请求序号 `seq`：仅采纳最后一次请求的响应，避免筛选快速切换时旧响应覆盖新响应；
 * - `search()` 回到第 1 页；`reload()` 刷新当前页，若当前页已空且 page > 1 自动回退一页；
 * - 请求失败由请求层统一提示，这里仅复位 loading 并保留上次数据 / 空态。
 */
export const usePagination = <T>(
  fetcher: (params: { page: number; size: number }) => Promise<PageResult<T>>,
  options?: UsePaginationOptions,
): UsePaginationReturn<T> => {
  const page = ref(1)
  const size = ref(options?.defaultSize ?? 20)
  const total = ref(0)
  const list = ref([]) as Ref<T[]>
  const loading = ref(false)
  const loaded = ref(false)

  let seq = 0
  let lastOk = false

  const load = async (): Promise<void> => {
    const my = ++seq
    loading.value = true
    lastOk = false
    try {
      const r = await fetcher({ page: page.value, size: size.value })
      if (my !== seq) return
      list.value = Array.isArray(r?.list) ? r.list : []
      total.value = typeof r?.total === 'number' ? r.total : list.value.length
      loaded.value = true
      lastOk = true
    } catch {
      // 错误提示已由请求层统一弹出；保留上次数据 / 空态
    } finally {
      if (my === seq) loading.value = false
    }
  };

  /** 筛选条件变化：回到第 1 页重新查询 */
  const search = async (): Promise<void> => {
    page.value = 1
    await load()
  };

  /** 当前页刷新（操作成功后）；若当前页已空且 page > 1 则回退一页（设计拟稿） */
  const reload = async (): Promise<void> => {
    await load()
    if (lastOk && page.value > 1 && list.value.length === 0) {
      page.value -= 1
      await load()
    }
  };

  /** 每页条数变化：回到第 1 页 */
  const onSizeChange = (nextSize: number): void => {
    size.value = nextSize
    void search()
  };

  const onPageChange = (nextPage: number): void => {
    page.value = nextPage
    void load()
  };

  if (options?.immediate === true) void load()

  return { page, size, total, list, loading, loaded, load, search, reload, onSizeChange, onPageChange }
};
