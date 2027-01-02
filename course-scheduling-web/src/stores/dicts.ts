import { ref } from 'vue'
import { defineStore } from 'pinia'
import { getDicts } from '@/api/meta'
import type { DictItem, DictMap, Option } from '@/types/common'

/** 公共数据字典缓存：所有项（含停用）用于历史标签；可选项只含 enabled。 */
export const useDictsStore = defineStore('dicts', () => {
  const dicts = ref<DictMap>({})
  const loaded = ref(false)
  let loadingPromise: Promise<void> | null = null

  const items = (type: string): DictItem[] => {
    return dicts.value[type] ?? []
  };

  const options = (type: string): Option[] => {
    return items(type)
      .filter((item) => item.enabled)
      .map((item) => ({ label: item.label, value: item.code }))
  };

  /** 解析停用项和历史项；未知 code 回退原值。 */
  const labelOf = (type: string, code: string | null | undefined): string => {
    if (!code) return ''
    return items(type).find((item) => item.code === code)?.label ?? code
  };

  const ensureLoaded = (force = false): Promise<void> => {
    if (loaded.value && !force) return Promise.resolve()
    if (loadingPromise) return loadingPromise
    loadingPromise = Promise.resolve()
      .then(() => getDicts())
      .then((data) => {
        dicts.value = data ?? {}
        loaded.value = true
      })
      .catch(() => {
        // 请求层负责错误提示；下次显式加载时重试
      })
      .finally(() => {
        loadingPromise = null
      })
    return loadingPromise
  };

  const refresh = (): Promise<void> => {
    return ensureLoaded(true)
  };

  return { dicts, loaded, items, options, labelOf, ensureLoaded, refresh }
})
