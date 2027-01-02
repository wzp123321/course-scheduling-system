import { ref } from 'vue'
import { defineStore } from 'pinia'
import { getEnums } from '@/api/meta'
import type { EnumDict, EnumItem, Option } from '@/types/common'

/** 契约 §3.1 的枚举名清单（仅键名，取值一律来自后端字典） */
export const ENUM_NAMES = [
  'lessonStatus',
  'studentStatus',
  'courseStatus',
  'billStatus',
  'billItemType',
  'refundStatus',
  'refundPendingStatus',
  'originType',
  'deductionState',
  'sourceClient',
  'objectType',
  'operationAction',
  'gender',
  'scheduleChangeType',
  'scheduleConflictReason',
  'billGenerateAction',
  'deferredOutcome',
] as const

export type EnumName = (typeof ENUM_NAMES)[number]

type EnumState = Partial<Record<EnumName, EnumItem[]>>

export const useEnumsStore = defineStore('enums', () => {
  const dict = ref<EnumState>({})
  const loaded = ref(false)
  let loadingPromise: Promise<void> | null = null

  /** 某枚举的原始项（未加载 / 未知枚举名返回空数组） */
  const items = (name: EnumName): EnumItem[] => {
    return dict.value[name] ?? []
  };

  /** 下拉选项；默认过滤 derived=true 的派生项（如 lessonStatus.PAUSED_PENDING） */
  const options = (name: EnumName, opts?: { includeDerived?: boolean }): Option[] => {
    const includeDerived = opts?.includeDerived === true
    return items(name)
      .filter((item) => includeDerived || item.derived !== true)
      .map((item) => ({ label: item.label, value: item.code }))
  };

  /** code → 中文标签；空值返回 ''，未命中返回 code 兜底 */
  const labelOf = (name: EnumName, code: string | null | undefined): string => {
    if (!code) return ''
    const hit = items(name).find((item) => item.code === code)
    return hit ? hit.label : code
  };

  /** operationAction 的标签 */
  const actionLabel = (code: string): string => {
    return labelOf('operationAction', code)
  };

  /**
   * 拉取枚举字典：已加载直接返回；并发调用复用同一个 Promise；
   * 失败时重置 loadingPromise 以便下次重试（错误提示由请求层统一弹出）。
   */
  const ensureLoaded = (force = false): Promise<void> => {
    if (loaded.value && !force) return Promise.resolve()
    if (loadingPromise) return loadingPromise
    loadingPromise = getEnums()
      .then((data: EnumDict) => {
        dict.value = data as EnumState
        loaded.value = true
      })
      .catch(() => {
        // 失败不阻塞页面进入；loaded 保持 false，下次 ensureLoaded 重新拉取
      })
      .finally(() => {
        loadingPromise = null
      })
    return loadingPromise
  };

  /** 强制重新拉取 */
  const refresh = (): Promise<void> => {
    return ensureLoaded(true)
  };

  return { dict, loaded, items, options, labelOf, actionLabel, ensureLoaded, refresh }
})
