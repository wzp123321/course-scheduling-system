import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { ElMessage } from 'element-plus'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import './styles/index.css'
import App from './App.vue'
import router from './router'
import { refreshToken } from './api/auth'
import { setTokenRefresher, setUnauthorizedHandler } from './api/request'
import { useAuthStore } from './stores/auth'
import { useThemeStore } from './stores/theme'
import { initAuthStorage } from './utils/tokenStorage'

const bootstrap = async (): Promise<void> => {
  // 先解密本地会话再挂载，鉴权守卫与请求层读取到的是已解密的令牌
  await initAuthStorage()

  const app = createApp(App)
  const pinia = createPinia()

  // 组件渲染/生命周期未捕获异常：记录现场并给出提示，避免静默白屏
  app.config.errorHandler = (err, _instance, info) => {
    console.error('[Vue error]', info, err)
    ElMessage.error('页面出现异常，请刷新重试')
  }

  // 未处理的 Promise 拒绝仅记录，不重复弹窗（请求层已统一提示业务错误）
  window.addEventListener('unhandledrejection', (event) => {
    console.error('[Unhandled rejection]', event.reason)
  })

  app.use(pinia)
  app.use(router)
  app.use(ElementPlus, { locale: zhCn })

  // 令牌失效时先静默换发新令牌；账号已注销 / 改密 / 伪造令牌则刷新失败，由 401 处理器清会话跳登录
  setTokenRefresher(async (expired) => {
    try {
      const result = await refreshToken(expired)
      useAuthStore().setToken(result.token)
      return result.token
    } catch {
      return null
    }
  })

  // 401 / 40101 统一处理：清会话，非登录页则带 redirect 跳登录页（「登录已失效」提示在请求层去重）
  setUnauthorizedHandler(() => {
    const auth = useAuthStore()
    auth.clearAuth()
    const current = router.currentRoute.value
    if (current.name === 'login') return
    const query = current.fullPath && current.fullPath !== '/' ? { redirect: current.fullPath } : {}
    void router.replace({ name: 'login', query })
  })

  // 挂载前先应用已持久化的主题，避免首屏先浅色后深色闪屏
  useThemeStore(pinia).applyTheme()

  app.mount('#app')
};

void bootstrap()
