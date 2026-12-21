import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import './styles/index.css'
import App from './App.vue'
import router from './router'
import { setUnauthorizedHandler } from './api/request'
import { useAuthStore } from './stores/auth'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)
app.use(ElementPlus, { locale: zhCn })

// 401 / 40101 统一处理：清会话，非登录页则带 redirect 跳登录页（「登录已失效」提示在请求层去重）
setUnauthorizedHandler(() => {
  const auth = useAuthStore()
  auth.clearAuth()
  const current = router.currentRoute.value
  if (current.name === 'login') return
  const query = current.fullPath && current.fullPath !== '/' ? { redirect: current.fullPath } : {}
  void router.replace({ name: 'login', query })
})

app.mount('#app')
