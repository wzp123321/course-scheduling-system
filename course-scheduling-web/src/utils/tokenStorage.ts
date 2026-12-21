import type { TeacherVO } from '@/types/teacher'

/** localStorage 持久化 key（设计拟稿） */
export const AUTH_STORAGE_KEY = 'css.auth'

export interface PersistedAuth {
  token: string
  teacher: TeacherVO | null
}

function storage(): Storage | null {
  try {
    return typeof window !== 'undefined' ? window.localStorage : null
  } catch {
    return null
  }
}

/** 读取本地会话；结构不完整时返回 null */
export function loadAuth(): PersistedAuth | null {
  const store = storage()
  if (!store) return null
  try {
    const raw = store.getItem(AUTH_STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<PersistedAuth> | null
    if (!parsed || typeof parsed !== 'object' || typeof parsed.token !== 'string' || !parsed.token) {
      return null
    }
    const teacher = parsed.teacher && typeof parsed.teacher === 'object' ? parsed.teacher : null
    return { token: parsed.token, teacher }
  } catch {
    return null
  }
}

export function saveAuth(value: PersistedAuth): void {
  const store = storage()
  if (!store) return
  try {
    store.setItem(AUTH_STORAGE_KEY, JSON.stringify({ token: value.token, teacher: value.teacher }))
  } catch {
    // 存储不可用（隐私模式 / 配额满）时忽略，内存态仍可用
  }
}

export function clearAuthStorage(): void {
  const store = storage()
  if (!store) return
  try {
    store.removeItem(AUTH_STORAGE_KEY)
  } catch {
    // 忽略
  }
}

export function getToken(): string | null {
  return loadAuth()?.token ?? null
}
