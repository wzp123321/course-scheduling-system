import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  AUTH_STORAGE_KEY,
  clearAuthStorage,
  getToken,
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

describe('utils/tokenStorage', () => {
  it('saveAuth / loadAuth 往返，只持久化 token 与 teacher', () => {
    saveAuth({ token: 't-1', teacher })
    expect(localStorage.getItem(AUTH_STORAGE_KEY)).toBe(JSON.stringify({ token: 't-1', teacher }))
    expect(loadAuth()).toEqual({ token: 't-1', teacher })
    expect(getToken()).toBe('t-1')
  })

  it('teacher 允许为 null，结构仍有效', () => {
    saveAuth({ token: 't-1', teacher: null })
    expect(loadAuth()).toEqual({ token: 't-1', teacher: null })
    expect(getToken()).toBe('t-1')
  })

  it('损坏 JSON / 缺 token / token 非字符串 / 空 token 均返回 null', () => {
    for (const raw of [
      'not-json',
      'null',
      '[]',
      '{}',
      JSON.stringify({ token: '' }),
      JSON.stringify({ token: 123 }),
      JSON.stringify({ teacher }),
    ]) {
      localStorage.setItem(AUTH_STORAGE_KEY, raw)
      expect(loadAuth()).toBeNull()
    }
    expect(getToken()).toBeNull()
  })

  it('teacher 非对象时归一化为 null', () => {
    localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({ token: 't-1', teacher: 'oops' }))
    expect(loadAuth()).toEqual({ token: 't-1', teacher: null })
  })

  it('clearAuthStorage 只移除自己的 key', () => {
    localStorage.setItem('other', 'keep')
    saveAuth({ token: 't-1', teacher })
    clearAuthStorage()
    expect(localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem('other')).toBe('keep')
  })

  it('localStorage 写入抛错（配额满 / 隐私模式）时静默失败', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('QuotaExceededError')
    })
    expect(() => saveAuth({ token: 't-1', teacher })).not.toThrow()
    expect(() => clearAuthStorage()).not.toThrow()
  })
})
