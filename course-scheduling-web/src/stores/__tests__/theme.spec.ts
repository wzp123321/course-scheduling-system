import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { STORAGE_KEY, useThemeStore } from '../theme'

beforeEach(() => {
  localStorage.clear()
  document.documentElement.classList.remove('dark')
  setActivePinia(createPinia())
})

describe('stores/theme 深浅色主题', () => {
  it('默认深色：无持久化记录时加 dark class，键名为 css-ui-theme', () => {
    expect(STORAGE_KEY).toBe('css-ui-theme')
    const store = useThemeStore()
    expect(store.theme).toBe('dark')
    store.applyTheme()
    expect(document.documentElement.classList.contains('dark')).toBe(true)
  })

  it('从 localStorage 恢复浅色并可通过 applyTheme 同步到 html', () => {
    localStorage.setItem('css-ui-theme', 'light')
    const store = useThemeStore()
    expect(store.theme).toBe('light')
    store.applyTheme()
    expect(document.documentElement.classList.contains('dark')).toBe(false)
  })

  it('非法持久化值回退为深色', () => {
    localStorage.setItem('css-ui-theme', 'sepia')
    const store = useThemeStore()
    expect(store.theme).toBe('dark')
    store.applyTheme()
    expect(document.documentElement.classList.contains('dark')).toBe(true)
  })

  it('setTheme 切换 html.dark 并写入 localStorage，可再切回浅色', () => {
    const store = useThemeStore()
    store.setTheme('light')
    expect(store.theme).toBe('light')
    expect(localStorage.getItem('css-ui-theme')).toBe('light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)

    store.setTheme('dark')
    expect(store.theme).toBe('dark')
    expect(localStorage.getItem('css-ui-theme')).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)
  })

  it('toggle 在深色与浅色之间往返并持久化', () => {
    const store = useThemeStore()
    store.toggle()
    expect(store.theme).toBe('light')
    expect(localStorage.getItem('css-ui-theme')).toBe('light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)

    store.toggle()
    expect(store.theme).toBe('dark')
    expect(localStorage.getItem('css-ui-theme')).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)
  })

  it('localStorage 不可用时仍可切换内存主题，不抛错', () => {
    const broken = () => {
      throw new Error('storage disabled')
    }
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(broken)
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(broken)
    try {
      const store = useThemeStore()
      expect(store.theme).toBe('dark')
      store.toggle()
      expect(store.theme).toBe('light')
      expect(document.documentElement.classList.contains('dark')).toBe(false)
    } finally {
      vi.restoreAllMocks()
    }
  })
})
