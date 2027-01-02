import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const authApi = vi.hoisted(() => ({
  login: vi.fn(),
  register: vi.fn(),
  getMe: vi.fn(),
  updateProfile: vi.fn(),
  changePassword: vi.fn(),
  ackGuide: vi.fn(),
  logout: vi.fn(),
}))
vi.mock('@/api/auth', () => authApi)

import { useAuthStore } from '../auth'
import { AUTH_STORAGE_KEY, loadAuth, saveAuth } from '@/utils/tokenStorage'
import type { LoginResultVO, TeacherVO } from '@/types/teacher'

const makeTeacher = (overrides: Partial<TeacherVO> = {}): TeacherVO => {
  return {
    id: 1,
    phone: '13800138000',
    name: '李老师',
    city: '北京',
    profileCompleted: true,
    lastLoginAt: null,
    createdAt: '2027-01-01 10:00:00',
    adminChecklistDismissedAt: null,
    workbenchGuideSeenAt: null,
    miniappGuideSeenAt: null,
    ...overrides,
  }
};

const makeLoginResult = (overrides: Partial<LoginResultVO> = {}): LoginResultVO => {
  return { token: 'token-1', teacher: makeTeacher(), ...overrides }
};

beforeEach(() => {
  localStorage.clear()
  setActivePinia(createPinia())
  for (const fn of Object.values(authApi)) fn.mockReset()
})

describe('stores/auth 初始状态与会话恢复', () => {
  it('无本地会话：未登录、默认展示名「老师」、默认头像字「师」', () => {
    const auth = useAuthStore()
    expect(auth.token).toBe('')
    expect(auth.teacher).toBeNull()
    expect(auth.isLoggedIn).toBe(false)
    expect(auth.profileCompleted).toBe(false)
    expect(auth.displayName).toBe('老师')
    expect(auth.avatarChar).toBe('师')
  })

  it('从 localStorage 恢复 token 与 teacher', () => {
    saveAuth({ token: 'persisted-token', teacher: makeTeacher({ name: '王老师' }) })
    setActivePinia(createPinia())
    const auth = useAuthStore()
    expect(auth.isLoggedIn).toBe(true)
    expect(auth.token).toBe('persisted-token')
    expect(auth.teacher?.name).toBe('王老师')
    expect(auth.displayName).toBe('王老师')
    expect(auth.avatarChar).toBe('王')
  })

  it('displayName：姓名 trim 后为空时回退脱敏手机号，再回退「老师」', () => {
    saveAuth({ token: 't', teacher: makeTeacher({ name: '   ', phone: '13800138000' }) })
    setActivePinia(createPinia())
    expect(useAuthStore().displayName).toBe('138****8000')

    saveAuth({ token: 't', teacher: makeTeacher({ name: '', phone: '' }) })
    setActivePinia(createPinia())
    expect(useAuthStore().displayName).toBe('老师')
  })
})

describe('stores/auth 登录 / 注册 / 登出', () => {
  it('login 成功后写入状态与持久化', async () => {
    authApi.login.mockResolvedValue(makeLoginResult({ token: 'token-abc' }))
    const auth = useAuthStore()

    const result = await auth.login({ phone: '13800138000', password: 'password1' })
    expect(authApi.login).toHaveBeenCalledWith({ phone: '13800138000', password: 'password1' })
    expect(result.token).toBe('token-abc')
    expect(auth.token).toBe('token-abc')
    expect(auth.isLoggedIn).toBe(true)
    expect(auth.profileCompleted).toBe(true)
    expect(loadAuth()).toEqual({ token: 'token-abc', teacher: makeTeacher() })
  })

  it('login 失败时不写入会话', async () => {
    authApi.login.mockRejectedValue(new Error('bad credentials'))
    const auth = useAuthStore()
    await expect(auth.login({ phone: '13800138000', password: 'wrong-pass' })).rejects.toThrow('bad credentials')
    expect(auth.isLoggedIn).toBe(false)
    expect(localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('register 成功后同样写入会话', async () => {
    authApi.register.mockResolvedValue(makeLoginResult({ token: 'new-token' }))
    const auth = useAuthStore()
    await auth.register({ phone: '13900139000', password: 'password1', name: '新老师' })
    expect(authApi.register).toHaveBeenCalledWith({ phone: '13900139000', password: 'password1', name: '新老师' })
    expect(auth.token).toBe('new-token')
    expect(loadAuth()?.token).toBe('new-token')
  })

  it('logout 调用服务端吊销并清空内存与本地存储', async () => {
    authApi.login.mockResolvedValue(makeLoginResult())
    authApi.logout.mockResolvedValue(null)
    const auth = useAuthStore()
    await auth.login({ phone: '13800138000', password: 'password1' })
    await auth.logout()
    expect(authApi.logout).toHaveBeenCalledTimes(1)
    expect(auth.token).toBe('')
    expect(auth.teacher).toBeNull()
    expect(auth.isLoggedIn).toBe(false)
    expect(loadAuth()).toBeNull()
  })
})

describe('stores/auth 教师信息', () => {
  it('ensureTeacher：已有缓存直接返回，force 时才请求 /teachers/me', async () => {
    saveAuth({ token: 't', teacher: makeTeacher({ name: '缓存老师' }) })
    setActivePinia(createPinia())
    const auth = useAuthStore()

    await expect(auth.ensureTeacher()).resolves.toMatchObject({ name: '缓存老师' })
    expect(authApi.getMe).not.toHaveBeenCalled()

    authApi.getMe.mockResolvedValue(makeTeacher({ name: '最新老师', profileCompleted: false }))
    await expect(auth.ensureTeacher(true)).resolves.toMatchObject({ name: '最新老师' })
    expect(authApi.getMe).toHaveBeenCalledTimes(1)
    expect(auth.teacher?.name).toBe('最新老师')
    expect(auth.profileCompleted).toBe(false)
    expect(loadAuth()?.teacher?.name).toBe('最新老师')
  })

  it('无 token 时 ensureTeacher 不发请求直接返回 null', async () => {
    const auth = useAuthStore()
    await expect(auth.ensureTeacher(true)).resolves.toBeNull()
    expect(authApi.getMe).not.toHaveBeenCalled()
  })

  it('setTeacher 在无 token 时不写本地存储；有 token 时同步持久化', () => {
    const auth = useAuthStore()
    auth.setTeacher(makeTeacher({ name: '无 token 老师' }))
    expect(auth.teacher?.name).toBe('无 token 老师')
    expect(loadAuth()).toBeNull()

    auth.token = 't-1'
    auth.setTeacher(makeTeacher({ name: '有 token 老师' }))
    expect(loadAuth()).toEqual({ token: 't-1', teacher: makeTeacher({ name: '有 token 老师' }) })
  })

  it('updateProfile 返回新画像并持久化', async () => {
    authApi.login.mockResolvedValue(makeLoginResult({ teacher: makeTeacher({ profileCompleted: false }) }))
    const auth = useAuthStore()
    await auth.login({ phone: '13800138000', password: 'password1' })
    expect(auth.profileCompleted).toBe(false)

    authApi.updateProfile.mockResolvedValue(makeTeacher({ name: '已完善', city: '上海', profileCompleted: true }))
    const me = await auth.updateProfile({ name: '已完善', city: '上海' })
    expect(authApi.updateProfile).toHaveBeenCalledWith({ name: '已完善', city: '上海' })
    expect(me.profileCompleted).toBe(true)
    expect(auth.profileCompleted).toBe(true)
    expect(loadAuth()?.teacher?.city).toBe('上海')
  })

  it('ackGuide 调 guide-ack 并用返回的 TeacherVO 写回、持久化教师字段', async () => {
    saveAuth({ token: 't-ack', teacher: makeTeacher() })
    setActivePinia(createPinia())
    const auth = useAuthStore()
    const updated = makeTeacher({
      adminChecklistDismissedAt: '2027-01-02 09:00:00',
      workbenchGuideSeenAt: '2027-01-02 09:00:00',
    })
    authApi.ackGuide.mockResolvedValue(updated)

    const res = await auth.ackGuide('ADMIN_CHECKLIST')
    expect(authApi.ackGuide).toHaveBeenCalledWith('ADMIN_CHECKLIST')
    expect(res).toEqual(updated)
    expect(auth.teacher?.adminChecklistDismissedAt).toBe('2027-01-02 09:00:00')
    expect(loadAuth()?.teacher?.adminChecklistDismissedAt).toBe('2027-01-02 09:00:00')
  })

  it('ackGuide 失败时抛出错误且不修改本地教师信息', async () => {
    saveAuth({ token: 't-ack', teacher: makeTeacher() })
    setActivePinia(createPinia())
    const auth = useAuthStore()
    authApi.ackGuide.mockRejectedValue(new Error('network'))

    await expect(auth.ackGuide('WORKBENCH')).rejects.toThrow('network')
    expect(auth.teacher?.workbenchGuideSeenAt).toBeNull()
    expect(loadAuth()?.teacher?.workbenchGuideSeenAt).toBeNull()
  })

  it('fetchMe 强制刷新教师信息', async () => {
    saveAuth({ token: 't', teacher: makeTeacher({ name: '旧名字' }) })
    setActivePinia(createPinia())
    authApi.getMe.mockResolvedValue(makeTeacher({ name: '新名字' }))
    const auth = useAuthStore()
    await expect(auth.fetchMe()).resolves.toMatchObject({ name: '新名字' })
    expect(authApi.getMe).toHaveBeenCalledTimes(1)
    expect(auth.teacher?.name).toBe('新名字')
  })
})
