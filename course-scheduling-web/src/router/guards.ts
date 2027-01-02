import type { Router } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useEnumsStore } from '@/stores/enums'
import { useDictsStore } from '@/stores/dicts'
import { setClientArea } from '@/utils/sourceClient'

/** 登录后默认落地页（设计拟稿：无 redirect 时） */
export const DEFAULT_LANDING = '/admin/analytics'

/**
 * 仅接受站内路径：以单个 '/' 开头、不以 '//' 开头、且不是 /login 自身；否则回落到默认落地页。
 */
export const safeRedirect = (raw: unknown): string => {
  const value = Array.isArray(raw) ? raw[0] : raw
  if (typeof value !== 'string' || value === '') return DEFAULT_LANDING
  // 反斜杠在浏览器 URL 解析中等价于斜杠（/\evil.com → //evil.com），必须一并拒绝
  if (/[\u0000-\u001F\u007F\\]/.test(value)) return DEFAULT_LANDING
  if (!value.startsWith('/') || value.startsWith('//')) return DEFAULT_LANDING
  const path = value.split('?')[0].split('#')[0]
  if (path === '/login' || path.startsWith('/login/')) return DEFAULT_LANDING
  return value
};

const areaOf = (path: string): 'admin' | 'workbench' => {
  return path.startsWith('/workbench') ? 'workbench' : 'admin'
};

export const setupGuards = (router: Router): void => {
  router.beforeEach(async (to) => {
    // 任何请求发出前先标记路由区（决定 X-Source-Client）
    setClientArea(areaOf(to.path))
    const auth = useAuthStore()

    if (to.meta.public) {
      // 已登录访问 /login → 回 redirect 或默认落地页
      if (auth.isLoggedIn) return safeRedirect(to.query.redirect)
      return true
    }

    if (!auth.isLoggedIn) {
      const query = to.fullPath && to.fullPath !== '/' ? { redirect: to.fullPath } : {}
      return { name: 'login', query }
    }

    // 已登录进入业务路由：确保画像已加载 + 枚举字典已缓存（失败不阻塞进入，请求层统一报错）
    await Promise.allSettled([auth.ensureTeacher(), useEnumsStore().ensureLoaded(), useDictsStore().ensureLoaded()])
    return true
  })

  router.afterEach((to) => {
    setClientArea(areaOf(to.path))
    document.title = to.meta.title ? `${to.meta.title} · 课时管理` : '课时管理'
  })
};
