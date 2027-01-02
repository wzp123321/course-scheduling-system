import { ref } from 'vue'
import { defineStore } from 'pinia'
import type { AgentArea, AgentPageContext, AgentPageContextKey } from '@/types/agent'
import { AGENT_CONTEXT_KEYS, AGENT_ROUTE_NAMES, normalizePageContext } from '@/utils/agent'

/**
 * 页面上下文登记（design-detail §10.6.1）。
 * 只保存在内存中：不写 localStorage/sessionStorage，不存消息正文或筛选文本。
 * owner 用于防止旧页面卸载时清掉新页面刚登记的上下文。
 */
export const useAgentContextStore = defineStore('agentContext', () => {
  const context = ref<AgentPageContext>({})
  const owner = ref<string | null>(null)
  const removedKeys = ref<AgentPageContextKey[]>([])

  /** 页面传入完整白名单对象（不是 patch）；未知/敏感键在 normalize 中丢弃 */
  const setPageContext = (ownerKey: string, next: AgentPageContext): void => {
    const normalized = normalizePageContext(next)
    const ownerChanged = owner.value !== ownerKey
    owner.value = ownerKey
    context.value = normalized
    if (ownerChanged) {
      removedKeys.value = []
    } else {
      // 同一个页面：已经移除且值未变的键继续保持隐藏；若页面值已变化则重新显示
      removedKeys.value = removedKeys.value.filter((key) => key in normalized)
    }
  };

  const clearPageContext = (ownerKey: string): void => {
    if (owner.value !== ownerKey) return
    context.value = {}
    owner.value = null
    removedKeys.value = []
  };

  const dismissKey = (key: AgentPageContextKey): void => {
    if (!AGENT_CONTEXT_KEYS.includes(key)) return
    if (!removedKeys.value.includes(key)) removedKeys.value = [...removedKeys.value, key]
  };

  /** “清空上下文”：把当前已登记的全部键标记为移除（owner 不变，下一次页面值变化可重新出现） */
  const dismissAll = (): void => {
    removedKeys.value = AGENT_CONTEXT_KEYS.filter((key) => context.value[key] !== undefined)
  };

  /** 发送前的一次性快照：过滤用户已移除的键、区域不匹配的 routeName 与空值 */
  const snapshot = (area: AgentArea): AgentPageContext | null => {
    const source = context.value
    const out: AgentPageContext = {}
    const routeName = source.routeName
    // 上下文属于另一个区域时整份不发送（跨区导航后旧页面的数字 ID 不能串区）
    if (routeName && !AGENT_ROUTE_NAMES[area].includes(routeName)) return null
    if (routeName && !removedKeys.value.includes('routeName') && AGENT_ROUTE_NAMES[area].includes(routeName)) {
      out.routeName = routeName
    }
    const month = source.month
    if (month && !removedKeys.value.includes('month')) out.month = month
    const date = source.date
    if (date && !removedKeys.value.includes('date')) out.date = date
    for (const key of AGENT_CONTEXT_KEYS) {
      if (key === 'routeName' || key === 'month' || key === 'date') continue
      if (removedKeys.value.includes(key)) continue
      const value = source[key]
      if (typeof value === 'number') (out as Record<string, unknown>)[key] = value
    }
    return Object.keys(out).length > 0 ? out : null
  };

  const clearAll = (): void => {
    context.value = {}
    owner.value = null
    removedKeys.value = []
  };

  return {
    context,
    owner,
    removedKeys,
    setPageContext,
    clearPageContext,
    dismissKey,
    dismissAll,
    snapshot,
    clearAll,
  }
})
