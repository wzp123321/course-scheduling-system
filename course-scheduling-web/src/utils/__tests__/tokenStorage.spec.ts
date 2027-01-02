import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  AUTH_STORAGE_KEY,
  clearAuthStorage,
  getToken,
  initAuthStorage,
  loadAuth,
  saveAuth,
} from '../tokenStorage'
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

beforeEach(() => localStorage.clear())
afterEach(() => vi.restoreAllMocks())

/** 等待异步加密写盘完成 */
const waitEncrypted = async (): Promise<string> => {
  await vi.waitFor(() => {
    expect(localStorage.getItem(AUTH_STORAGE_KEY)).toMatch(/^enc:v[01]:/)
  })
  return localStorage.getItem(AUTH_STORAGE_KEY) as string
};

describe('utils/tokenStorage', () => {
  it('saveAuth / loadAuth 往返，本地存储不落明文', async () => {
    saveAuth({ token: 't-secret-1', teacher })
    // 写入完成前内存态立即可读
    expect(getToken()).toBe('t-secret-1')

    const raw = await waitEncrypted()
    expect(raw).not.toContain('t-secret-1')
    expect(raw).not.toContain('13800138000')
    expect(raw).not.toContain('李老师')

    await initAuthStorage()
    expect(loadAuth()).toEqual({ token: 't-secret-1', teacher })
    expect(getToken()).toBe('t-secret-1')
  })

  it('teacher 允许为 null，结构仍有效', async () => {
    saveAuth({ token: 't-1', teacher: null })
    await waitEncrypted()
    await initAuthStorage()
    expect(loadAuth()).toEqual({ token: 't-1', teacher: null })
    expect(getToken()).toBe('t-1')
  })

  it('旧明文格式启动后自动迁移为加密存储', async () => {
    localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({ token: 'legacy-t', teacher }))
    expect(loadAuth()).toEqual({ token: 'legacy-t', teacher })

    await initAuthStorage()
    const raw = localStorage.getItem(AUTH_STORAGE_KEY) as string
    expect(raw).toMatch(/^enc:v[01]:/)
    expect(raw).not.toContain('legacy-t')
    expect(loadAuth()).toEqual({ token: 'legacy-t', teacher })
  })

  it('损坏密文 / 缺 token / token 非字符串 / 空 token 均返回 null 并清理', async () => {
    for (const raw of [
      'not-json',
      'null',
      '[]',
      '{}',
      JSON.stringify({ token: '' }),
      JSON.stringify({ token: 123 }),
      JSON.stringify({ teacher }),
      'enc:v1:{"iv":"bad","ct":"bad"}',
      'enc:v0:bad',
    ]) {
      localStorage.setItem(AUTH_STORAGE_KEY, raw)
      await initAuthStorage()
      expect(loadAuth()).toBeNull()
    }
    expect(getToken()).toBeNull()
  })

  it('teacher 非对象时归一化为 null', async () => {
    localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({ token: 't-1', teacher: 'oops' }))
    expect(loadAuth()).toEqual({ token: 't-1', teacher: null })
  })

  it('clearAuthStorage 只移除自己的 key 并清空内存', async () => {
    localStorage.setItem('other', 'keep')
    saveAuth({ token: 't-1', teacher })
    await waitEncrypted()
    clearAuthStorage()
    expect(localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
    expect(getToken()).toBeNull()
    expect(localStorage.getItem('other')).toBe('keep')
  })

  it('外部清除 localStorage 后不再返回旧内存会话', async () => {
    saveAuth({ token: 't-1', teacher })
    await waitEncrypted()
    await initAuthStorage()
    localStorage.clear()
    expect(loadAuth()).toBeNull()
    expect(getToken()).toBeNull()
  })

  it('localStorage 写入抛错（配额满 / 隐私模式）时静默失败', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('QuotaExceededError')
    })
    expect(() => saveAuth({ token: 't-1', teacher })).not.toThrow()
    expect(() => clearAuthStorage()).not.toThrow()
  })
})
