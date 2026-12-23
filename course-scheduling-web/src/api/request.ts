import axios, { AxiosHeaders } from 'axios'
import type { AxiosError, AxiosRequestConfig, AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResponse } from '@/types/common'
import { ApiError } from './error'
import { clearAuthStorage, getToken } from '@/utils/tokenStorage'
import { getSourceClient } from '@/utils/sourceClient'

export interface RequestMeta {
  /** 不注入 Authorization（注册 / 登录） */
  skipAuth?: boolean
  /** 失败时不弹 ElMessage，由调用方自行处理提示 */
  silentError?: boolean
}

declare module 'axios' {
  export interface AxiosRequestConfig {
    meta?: RequestMeta
  }
}

export type RequestConfig = AxiosRequestConfig & { meta?: RequestMeta }

const BASE_URL = import.meta.env.VITE_API_BASE || '/api'
const DEFAULT_TIMEOUT = 15000
/** 上传单独的超时（设计拟稿） */
export const UPLOAD_TIMEOUT = 60000

const instance = axios.create({
  baseURL: BASE_URL,
  timeout: DEFAULT_TIMEOUT,
})

/** 去掉 undefined / null / '' 的查询条件，避免把空串发给后端 */
export function cleanParams<T extends object>(params: T): Partial<T> {
  const result: Record<string, unknown> = {}
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue
    result[key] = value
  }
  return result as Partial<T>
}

/* ------------------------------ 401 统一处理 ------------------------------ */

let unauthorizedHandler: (() => void) | null = null
let unauthorizedNotified = false
let notifyTimer: ReturnType<typeof setTimeout> | null = null

/** 由 main.ts 注入：清 Pinia auth 并跳转登录页（request.ts 不直接依赖 store / router） */
export function setUnauthorizedHandler(handler: () => void): void {
  unauthorizedHandler = handler
}

/** 重置「登录已失效」提示节流标记 */
export function resetUnauthorizedNotified(): void {
  unauthorizedNotified = false
  if (notifyTimer) {
    clearTimeout(notifyTimer)
    notifyTimer = null
  }
}

function handleUnauthorized(): void {
  clearAuthStorage()
  if (!unauthorizedNotified) {
    unauthorizedNotified = true
    ElMessage.error('登录已失效，请重新登录')
    notifyTimer = setTimeout(() => {
      unauthorizedNotified = false
      notifyTimer = null
    }, 800)
  }
  unauthorizedHandler?.()
}

/**
 * 供手写 fetch 的事件流（SSE）在 HTTP 401 / 建立前 code=40101 时复用同一套
 * 清会话、节流提示与跳登录逻辑（design-detail §10.2.2）。
 */
export function handleUnauthorizedResponse(): void {
  handleUnauthorized()
}

/* ------------------------------ 拦截器 ------------------------------ */

instance.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const meta = config.meta
  const headers = config.headers ?? new AxiosHeaders()
  // 所有请求都带来源端（契约 §1.5 要求写请求必带；GET 带上无害）
  headers.set('X-Source-Client', getSourceClient())
  if (meta?.skipAuth !== true) {
    const token = getToken()
    if (token) headers.set('Authorization', `Bearer ${token}`)
  }
  if (config.data instanceof FormData) {
    // 交给浏览器生成 multipart boundary
    headers.delete('Content-Type')
  }
  if (config.params && typeof config.params === 'object' && !(config.params instanceof URLSearchParams)) {
    config.params = cleanParams(config.params as Record<string, unknown>)
  }
  config.headers = headers
  return config
})

/** 统一响应体判定：code 为数字且 message 为字符串（data 允许缺失，按 null 处理） */
function isApiResponse(body: unknown): body is ApiResponse<unknown> {
  if (typeof body !== 'object' || body === null) return false
  const candidate = body as { code?: unknown; message?: unknown }
  return typeof candidate.code === 'number' && typeof candidate.message === 'string'
}

instance.interceptors.response.use(
  // 成功分支：统一解包 { code, message, data }，运行时返回 data
  (response: AxiosResponse): any => {
    const silent = response.config.meta?.silentError === true
    const body: unknown = response.data
    if (!isApiResponse(body)) {
      const message = '请求失败，请稍后重试'
      if (!silent) ElMessage.error(message)
      return Promise.reject(new ApiError(-1, message, null, response.status))
    }
    if (body.code === 0) return body.data

    const message = typeof body.message === 'string' && body.message ? body.message : '请求失败，请稍后重试'
    if (body.code === 40101) {
      handleUnauthorized()
      return Promise.reject(new ApiError(40101, message, body.data ?? null, response.status))
    }
    if (!silent) ElMessage.error(message)
    return Promise.reject(new ApiError(body.code, message, body.data ?? null, response.status))
  },
  // 失败分支：HTTP 非 2xx / 超时 / 网络异常
  (error: AxiosError): Promise<never> => {
    if (axios.isCancel(error) || error.code === 'ERR_CANCELED') {
      return Promise.reject(error)
    }
    const silent = error.config?.meta?.silentError === true
    if (error.response) {
      const status = error.response.status
      if (status === 401) {
        handleUnauthorized()
        return Promise.reject(new ApiError(40101, '登录已失效，请重新登录', null, 401))
      }
      const message = `请求失败（HTTP ${status}）`
      if (!silent) ElMessage.error(message)
      return Promise.reject(new ApiError(-1, message, null, status))
    }
    if (error.code === 'ECONNABORTED') {
      const message = '请求超时，请稍后重试'
      if (!silent) ElMessage.error(message)
      return Promise.reject(new ApiError(-1, message, null))
    }
    const message = '网络异常，请检查网络后重试'
    if (!silent) ElMessage.error(message)
    return Promise.reject(new ApiError(-1, message, null))
  },
)

/* ------------------------------ 导出方法 ------------------------------ */

/**
 * 统一请求入口：返回值均为已解包的 data（类型 T）。
 * 失败时 reject ApiError（业务提示已由请求层统一弹出，silentError 除外）。
 */
export const request = {
  get<T>(url: string, config?: RequestConfig): Promise<T> {
    return instance.get(url, config) as Promise<T>
  },
  post<T>(url: string, data?: unknown, config?: RequestConfig): Promise<T> {
    return instance.post(url, data, config) as Promise<T>
  },
  put<T>(url: string, data?: unknown, config?: RequestConfig): Promise<T> {
    return instance.put(url, data, config) as Promise<T>
  },
  delete<T>(url: string, config?: RequestConfig): Promise<T> {
    return instance.delete(url, config) as Promise<T>
  },
  /** multipart 上传封装：FormData 时自动去掉 Content-Type，超时放宽到 60s */
  upload<T>(url: string, form: FormData, config?: RequestConfig): Promise<T> {
    return instance.post(url, form, { timeout: UPLOAD_TIMEOUT, ...config }) as Promise<T>
  },
}

export default request
