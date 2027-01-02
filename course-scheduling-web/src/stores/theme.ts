import { ref } from 'vue'
import { defineStore } from 'pinia'

export type ThemeMode = 'light' | 'dark'

/** 主题在 localStorage 中的持久化键 */
export const STORAGE_KEY = 'css-ui-theme'

const readStoredTheme = (): ThemeMode => {
  try {
    // 默认深色驾驶舱；显式存过 'light' 才回浅色
    return localStorage.getItem(STORAGE_KEY) === 'light' ? 'light' : 'dark'
  } catch {
    return 'dark'
  }
};

const writeStoredTheme = (mode: ThemeMode): void => {
  try {
    localStorage.setItem(STORAGE_KEY, mode)
  } catch {
    // 无痕 / storage 不可用时仅本次会话生效
  }
};

/** 全局浅色 / 深色主题：由 html.dark 驱动 variables.css 与 Element Plus 暗色变量 */
export const useThemeStore = defineStore('theme', () => {
  const theme = ref<ThemeMode>(readStoredTheme())

  /** 把当前主题同步到 <html> 的 dark class（页面首次渲染前调用，避免闪屏） */
  const applyTheme = (): void => {
    document.documentElement.classList.toggle('dark', theme.value === 'dark')
  };

  /** 切换并持久化主题；同步更新 html.dark，不触碰页面业务状态 */
  const setTheme = (mode: ThemeMode): void => {
    theme.value = mode === 'dark' ? 'dark' : 'light'
    writeStoredTheme(theme.value)
    applyTheme()
  };

  const toggle = (): void => {
    setTheme(theme.value === 'dark' ? 'light' : 'dark')
  };

  return {
    theme,
    applyTheme,
    setTheme,
    toggle,
  }
})
