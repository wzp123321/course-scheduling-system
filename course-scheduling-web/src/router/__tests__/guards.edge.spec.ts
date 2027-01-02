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
const metaApi = vi.hoisted(() => ({ getEnums: vi.fn() }))

vi.mock('@/api/auth', () => authApi)
vi.mock('@/api/meta', () => metaApi)

import { routes } from '@/router/routes'
import { DEFAULT_LANDING, safeRedirect, setupGuards } from '@/router/guards'
import { useAuthStore } from '@/stores/auth'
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

const login = (): void => {
  saveAuth({ token: 't-1', teacher })
  setActivePinia(createPinia())
};

beforeEach(() => {
  localStorage.clear()
  setActivePinia(createPinia())
  metaApi.getEnums.mockReset()
  metaApi.getEnums.mockResolvedValue({ lessonStatus: [{ code: 'PENDING', label: '待上课' }] })
  authApi.getMe.mockReset()
})

describe('router/guards safeRedirect 边界', () => {
  it('query 数组取第一个值', () => {
    expect(safeRedirect(['/admin/slots', '/admin/bills'])).toBe('/admin/slots')
    expect(safeRedirect(['https://evil.com', '/admin/slots'])).toBe(DEFAULT_LANDING)
    expect(safeRedirect([])).toBe(DEFAULT_LANDING)
  })

  it('拒绝外链、协议相对地址与带 query/hash 的 /login', () => {
    expect(safeRedirect('javascript:alert(1)')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/login/step2')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/login?redirect=%2Fadmin')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/login#top')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/admin/students#list')).toBe('/admin/students#list')
    expect(safeRedirect('/\\evil.com')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('\\evil.com')).toBe(DEFAULT_LANDING)
    expect(safeRedirect('/admin\r\nSet-Cookie: x=y')).toBe(DEFAULT_LANDING)
  })

  it('相近前缀 /loginXYZ 不属于登录页，允许作为站内路径', () => {
    expect(safeRedirect('/loginXYZ')).toBe('/loginXYZ')
  })
})

describe('router/guards 登录态边界', () => {
  it('已登录访问 /login 时 redirect 为重复参数（数组）也取首个合法值', async () => {
    login()
    const router = makeRouter()
    await router.push('/login?redirect=/admin/slots&redirect=/admin/bills')
    expect(router.currentRoute.value.fullPath).toBe('/admin/slots')
  }, 60000) // 本文件首次导航会懒加载布局与页面组件，冷启动慢于默认 5s

  it('已登录但没有本地教师信息时，守卫补拉 /teachers/me', async () => {
    saveAuth({ token: 't-1', teacher: null as unknown as TeacherVO })
    setActivePinia(createPinia())
    authApi.getMe.mockResolvedValue(teacher)
    const router = makeRouter()
    await router.push('/admin/slots')
    expect(router.currentRoute.value.name).toBe('admin-slots')
    expect(authApi.getMe).toHaveBeenCalledTimes(1)
    expect(useAuthStore().teacher?.name).toBe('李老师')
  })

  it('教师信息拉取失败不阻塞进入业务路由', async () => {
    saveAuth({ token: 't-1', teacher: null as unknown as TeacherVO })
    setActivePinia(createPinia())
    authApi.getMe.mockRejectedValue(new Error('network'))
    const router = makeRouter()
    await router.push('/admin/bills')
    expect(router.currentRoute.value.name).toBe('admin-bills')
    expect(useAuthStore().isLoggedIn).toBe(true)
  }, 60000) // 与首个用例一致：懒加载布局与页面组件，冷启动慢于默认 5s

  it('已登录时枚举拉取失败，仍可进入并保留未加载状态', async () => {
    login()
    metaApi.getEnums.mockRejectedValue(new Error('network'))
    const router = makeRouter()
    await router.push('/admin/analytics')
    expect(router.currentRoute.value.name).toBe('admin-dashboard')
    expect(metaApi.getEnums).toHaveBeenCalled()
  }, 60000) // 与首个用例一致：懒加载布局与页面组件，冷启动慢于默认 5s
})

describe('router/guards 未知路由与来源端', () => {
  it('未登录访问未知路由：经 / 解析到默认落地页后跳登录页并带 redirect', async () => {
    const router = makeRouter()
    await router.push('/this/does/not/exist')
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe(DEFAULT_LANDING)
  })

  it('已登录访问未知路由：落到默认落地页', async () => {
    login()
    const router = makeRouter()
    await router.push('/this/does/not/exist')
    expect(router.currentRoute.value.fullPath).toBe(DEFAULT_LANDING)
  })

  it('失败跳转后来源端归为 web-admin，工作台路由归为 web-workbench', async () => {
    const router = makeRouter()
    await router.push('/admin/students')
    expect(router.currentRoute.value.name).toBe('login')
    expect(getSourceClient()).toBe('web-admin')

    login()
    const router2 = makeRouter()
    await router2.push('/workbench')
    expect(getSourceClient()).toBe('web-workbench')
    expect(document.title).toBe('今日工作台 · 课时管理')
  })
})
