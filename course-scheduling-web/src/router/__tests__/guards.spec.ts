import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'

const authApi = vi.hoisted(() => ({
  login: vi.fn(),
  register: vi.fn(),
  getMe: vi.fn(),
  updateProfile: vi.fn(),
  changePassword: vi.fn(),
}))
const metaApi = vi.hoisted(() => ({
  getEnums: vi.fn(async () => ({
    lessonStatus: [
      { code: 'PENDING', label: '待上课' },
      { code: 'PAUSED_PENDING', label: '暂停待排', derived: true },
    ],
    operationAction: [{ code: 'LESSON_COMPLETE', label: '完成', objectType: 'LESSON' }],
  })),
}))

vi.mock('@/api/auth', () => authApi)
vi.mock('@/api/meta', () => metaApi)

import { routes } from '@/router/routes'
import { DEFAULT_LANDING, safeRedirect, setupGuards } from '@/router/guards'
import { useEnumsStore } from '@/stores/enums'
import { getSourceClient } from '@/utils/sourceClient'
import { saveAuth } from '@/utils/tokenStorage'
import type { TeacherVO } from '@/types/teacher'

const teacher: TeacherVO = {
  id: 1,
  phone: '13800138000',
  name: '李老师',
  city: '北京',
  profileCompleted: true,
  lastLoginAt: null,
  createdAt: '2027-01-01 10:00:00',
}

const makeRouter = () => {
  const router = createRouter({ history: createMemoryHistory(), routes })
  setupGuards(router)
  return router
};

describe('router/routes', () => {
  it('两个布局壳与子路由匹配正确', () => {
    const router = makeRouter()
    const wb = router.resolve('/workbench')
    expect(wb.name).toBe('workbench-home')
    expect(wb.matched.map((m) => m.name)).toEqual(['workbench', 'workbench-home'])

    const admin = router.resolve('/admin/analytics')
    expect(admin.name).toBe('admin-dashboard')
    expect(admin.matched.map((m) => m.name)).toEqual(['admin', 'admin-dashboard'])

    for (const path of [
      '/admin/students',
      '/admin/schedule',
      '/admin/lessons',
      '/admin/slots',
      '/admin/bills',
      '/admin/refunds',
      '/admin/subjects',
    ]) {
      expect(router.resolve(path).matched.map((m) => m.name)).toEqual(['admin', router.resolve(path).name])
    }
    expect(router.resolve('/login').meta.public).toBe(true)
    expect(router.resolve('/').matched[0].redirect).toBe('/admin/analytics')
  })
})

describe('router/guards', () => {
  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
    metaApi.getEnums.mockClear()
    authApi.getMe.mockReset()
  })

  it('safeRedirect 仅接受站内路径', () => {
    expect(safeRedirect(undefined)).toBe(DEFAULT_LANDING)
    expect(safeRedirect('')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('https://evil.com')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('//evil.com')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/login')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/login?mode=register')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/workbench')).toBe('/workbench')
    expect(safeRedirect('/admin/students?keyword=a')).toBe('/admin/students?keyword=a')
  })

  it('未登录访问 /admin、/workbench 跳登录并带 redirect', async () => {
    const router = makeRouter()
    await router.push('/admin/students?keyword=x')
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/admin/students?keyword=x')
    expect(document.title).toBe('登录 · 课时管理')

    const router2 = makeRouter()
    await router2.push('/workbench')
    expect(router2.currentRoute.value.name).toBe('login')
    expect(router2.currentRoute.value.query.redirect).toBe('/workbench')

    const router3 = makeRouter()
    await router3.push('/admin')
    expect(router3.currentRoute.value.name).toBe('login')
    expect(router3.currentRoute.value.query.redirect).toBe('/admin/analytics')
  }, 60000)

  it('已登录访问 /login 回 redirect 或默认落地页', async () => {
    saveAuth({ token: 't-1', teacher })
    setActivePinia(createPinia())
    const router = makeRouter()
    await router.push('/login?redirect=/admin/slots')
    expect(router.currentRoute.value.fullPath).toBe('/admin/slots')

    const router2 = makeRouter()
    await router2.push('/login?redirect=//evil.com')
    expect(router2.currentRoute.value.fullPath).toBe(DEFAULT_LANDING)

    const router3 = makeRouter()
    await router3.push('/login')
    expect(router3.currentRoute.value.fullPath).toBe(DEFAULT_LANDING)
  }, 60000)

  it('已登录进入业务路由：写入标题、标记路由区、缓存枚举', async () => {
    saveAuth({ token: 't-1', teacher })
    setActivePinia(createPinia())
    const router = makeRouter()
    await router.push('/workbench')
    expect(router.currentRoute.value.name).toBe('workbench-home')
    expect(getSourceClient()).toBe('web-workbench')
    expect(document.title).toBe('今日工作台 · 课时管理')

    const router2 = makeRouter()
    await router2.push('/admin/bills')
    expect(router2.currentRoute.value.name).toBe('admin-bills')
    expect(getSourceClient()).toBe('web-admin')
    expect(document.title).toBe('收费单 · 课时管理')
    expect(authApi.getMe).not.toHaveBeenCalled()

    const enums = useEnumsStore()
    expect(enums.loaded).toBe(true)
    expect(enums.options('lessonStatus')).toEqual([{ label: '待上课', value: 'PENDING' }])
    expect(enums.options('lessonStatus', { includeDerived: true })).toHaveLength(2)
    expect(enums.labelOf('lessonStatus', 'PENDING')).toBe('待上课')
    expect(enums.labelOf('lessonStatus', 'UNKNOWN')).toBe('UNKNOWN')
    expect(enums.labelOf('lessonStatus', null)).toBe('')
    expect(enums.actionLabel('LESSON_COMPLETE')).toBe('完成')
  }, 60000)

  it('枚举拉取失败不阻塞进入，且下次重试', async () => {
    saveAuth({ token: 't-1', teacher })
    setActivePinia(createPinia())
    metaApi.getEnums.mockRejectedValueOnce(new Error('network'))
    const router = makeRouter()
    await router.push('/admin/analytics')
    expect(router.currentRoute.value.name).toBe('admin-dashboard')
    const enums = useEnumsStore()
    expect(enums.loaded).toBe(false)
    await enums.ensureLoaded()
    expect(enums.loaded).toBe(true)
  }, 60000)
})
