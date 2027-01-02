import { ref } from 'vue'
import { defineStore } from 'pinia'
import { listSubjects } from '@/api/subject'
import type { SubjectVO } from '@/types/subject'

/**
 * 学科只读字典缓存（GET /api/subjects 仅在首次 / force 时请求）。
 * - enabled：仅启用学科（enabledOnly=true），供排课页学科选择器、工作台学科切换、学生建档收费行使用；
 * - all：全部学科，供学科管理页、课次筛选（历史学科）使用。
 * 接口失败 / 未就绪时容错：保留已缓存数据（可能为空数组）并 resolve，不向调用方抛出（错误提示由请求层统一弹出）。
 */
export const useSubjectsStore = defineStore('subjects', () => {
  const enabled = ref<SubjectVO[]>([])
  const all = ref<SubjectVO[]>([])
  const enabledLoaded = ref(false)
  const allLoaded = ref(false)
  let enabledPromise: Promise<SubjectVO[]> | null = null
  let allPromise: Promise<SubjectVO[]> | null = null

  /** 加载启用学科（缓存；force=true 强制刷新） */
  const loadEnabled = (force = false): Promise<SubjectVO[]> => {
    if (enabledLoaded.value && !force) return Promise.resolve(enabled.value)
    if (enabledPromise) return enabledPromise
    enabledPromise = listSubjects({ enabledOnly: true })
      .then((list) => {
        enabled.value = Array.isArray(list) ? list : []
        enabledLoaded.value = true
        return enabled.value
      })
      .catch(() => enabled.value)
      .finally(() => {
        enabledPromise = null
      })
    return enabledPromise
  };

  /** 加载全部学科（缓存；force=true 强制刷新） */
  const loadAll = (force = false): Promise<SubjectVO[]> => {
    if (allLoaded.value && !force) return Promise.resolve(all.value)
    if (allPromise) return allPromise
    allPromise = listSubjects()
      .then((list) => {
        all.value = Array.isArray(list) ? list : []
        allLoaded.value = true
        return all.value
      })
      .catch(() => all.value)
      .finally(() => {
        allPromise = null
      })
    return allPromise
  };

  return { enabled, all, enabledLoaded, allLoaded, loadEnabled, loadAll }
})
