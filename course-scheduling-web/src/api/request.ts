import axios, { AxiosHeaders } from 'axios'
import type { AxiosError, AxiosRequestConfig, AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResponse } from '@/types/common'
import { ApiError } from './error'
import { clearAuthStorage, getToken } from '@/utils/tokenStorage'
import { getSourceClient } from '@/utils/sourceClient'

export interface RequestMeta {
  /** 不注入 Authorization（注册 / 登录 / 令牌刷新） */
  skipAuth?: boolean
  /** 失败时不弹 ElMessage，由调用方自行处理提示 */
  silentError?: boolean
  /** 401 / 40101 时不触发令牌刷新（用于刷新请求本身与重放请求） */
  skipRefresh?: boolean
  /** 401 / 40101 时不清理会话、不跳登录（由调用方决定是否降级） */
  skipUnauthorized?: boolean
  /** 刷新成功后重放请求使用的令牌，避免重复读取尚未同步的本地会话 */
  refreshedToken?: string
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
export const cleanParams = <T extends object>(params: T): Partial<T> => {
  const result: Record<string, unknown> = {}
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue
    result[key] = value
  }
  return result as Partial<T>
};

/* ------------------------------ 401 统一处理 ------------------------------ */

let unauthorizedHandler: (() => void) | null = null
let unauthorizedNotified = false
let notifyTimer: ReturnType<typeof setTimeout> | null = null

/** 由 main.ts 注入：清 Pinia auth 并跳转登录页（request.ts 不直接依赖 store / router） */
export const setUnauthorizedHandler = (handler: () => void): void => {
  unauthorizedHandler = handler
};

/** 重置「登录已失效」提示节流标记 */
export const resetUnauthorizedNotified = (): void => {
  unauthorizedNotified = false
  if (notifyTimer) {
    clearTimeout(notifyTimer)
    notifyTimer = null
  }
};

const handleUnauthorized = (): void => {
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
};

/**
 * 供手写 fetch 的事件流（SSE）在 HTTP 401 / 建立前 code=40101 时复用同一套
 * 清会话、节流提示与跳登录逻辑（design-detail §10.2.2）。
 */
export const handleUnauthorizedResponse = (): void => {
  handleUnauthorized()
};

/* ------------------------------ 令牌失效自动刷新 ------------------------------ */

/** 由 main.ts 注入：调用 POST /api/auth/refresh 并同步 Pinia auth store；返回新 token 或 null。 */
export type TokenRefresher = (expiredToken: string) => Promise<string | null>
let tokenRefresher: TokenRefresher | null = null
let refreshInFlight: Promise<string | null> | null = null

export const setTokenRefresher = (refresher: TokenRefresher | null): void => {
  tokenRefresher = refresher
};

/** 并发 401 共享同一次刷新；无令牌或未注入刷新器返回 null。 */
const refreshTokenOnce = async (): Promise<string | null> => {
  if (!tokenRefresher) return null
  const expired = getToken()
  if (!expired) return null
  if (!refreshInFlight) {
    refreshInFlight = Promise.resolve()
      .then(() => tokenRefresher!(expired))
      .catch(() => null)
      .finally(() => { refreshInFlight = null })
  }
  return refreshInFlight
};

/** 供手写 fetch（SSE 事件流）复用：尝试换发新令牌，失败返回 null。 */
export const refreshAccessToken = (): Promise<string | null> => {
  return refreshTokenOnce()
};

/** 并发 401 共享同一次刷新；成功后用新 token 重放原请求（仅重放一次）。 */
const tryRefreshAndReplay = async (config: InternalAxiosRequestConfig): Promise<AxiosResponse | null> => {
  if (config.meta?.skipRefresh || config.meta?.skipUnauthorized) return null
  const newToken = await refreshTokenOnce()
  if (!newToken) return null
  const headers = config.headers ?? new AxiosHeaders()
  headers.set('Authorization', `Bearer ${newToken}`)
  config.headers = headers
  config.meta = { ...config.meta, skipRefresh: true, refreshedToken: newToken }
  return instance(config)
};

/* ------------------------------ 拦截器 ------------------------------ */

instance.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const meta = config.meta
  const headers = config.headers ?? new AxiosHeaders()
  // 所有请求都带来源端（契约 §1.5 要求写请求必带；GET 带上无害）
  headers.set('X-Source-Client', getSourceClient())
  if (meta?.skipAuth !== true) {
    const token = meta?.refreshedToken ?? getToken()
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

const GENERIC_ERROR = '服务暂不可用，请稍后重试'
const TECHNICAL_MESSAGE = /(HTTP\s*\d{3}|\b\d{5}\b|X-Source-Client|Exception|SQLException|NullPointerException|at\s+com\.|traceId|INSERT|UPDATE|SELECT\s+)/i

/** 直接展示后端具体业务 message；仅空值或明显技术串兜底为友好提示 */
const userFacingMessage = (raw?: string | null): string => {
  const text = typeof raw === 'string' ? raw.trim() : ''
  if (!text || TECHNICAL_MESSAGE.test(text)) return GENERIC_ERROR
  return text
};

/** 统一响应体判定：code 为数字且 message 为字符串（data 允许缺失，按 null 处理） */
const isApiResponse = (body: unknown): body is ApiResponse<unknown> => {
  if (typeof body !== 'object' || body === null) return false
  const candidate = body as { code?: unknown; message?: unknown }
  return typeof candidate.code === 'number' && typeof candidate.message === 'string'
};

instance.interceptors.response.use(
  // 成功分支：统一解包 { code, message, data }，运行时返回 data（与 Axios 默认响应类型不同）
  (async (response: AxiosResponse): Promise<unknown> => {
    const silent = response.config.meta?.silentError === true
    const body: unknown = response.data
    if (!isApiResponse(body)) {
      if (!silent) ElMessage.error(GENERIC_ERROR)
      return Promise.reject(new ApiError(-1, GENERIC_ERROR, null, response.status))
    }
    if (body.code === 0) return body.data

    const message = userFacingMessage(body.message)
    if (body.code === 40101) {
      const replayed = await tryRefreshAndReplay(response.config)
      if (replayed !== null) return replayed
      if (!response.config.meta?.skipUnauthorized) handleUnauthorized()
      return Promise.reject(new ApiError(40101, message, body.data ?? null, response.status))
    }
    if (!silent) ElMessage.error(message)
    return Promise.reject(new ApiError(body.code, message, body.data ?? null, response.status))
  }) as unknown as Parameters<typeof instance.interceptors.response.use>[0],
  // 失败分支：HTTP 非 2xx / 超时 / 网络异常
  async (error: AxiosError): Promise<unknown> => {
    if (axios.isCancel(error) || error.code === 'ERR_CANCELED') {
      return Promise.reject(error)
    }
    const silent = error.config?.meta?.silentError === true
    if (error.response) {
      const status = error.response.status
      if (status === 401) {
        const config = error.config as InternalAxiosRequestConfig | undefined
        const replayed = config ? await tryRefreshAndReplay(config) : null
        if (replayed !== null) return replayed
        if (!config?.meta?.skipUnauthorized) handleUnauthorized()
        return Promise.reject(new ApiError(40101, '登录已失效，请重新登录', null, 401))
      }
      if (!silent) ElMessage.error(GENERIC_ERROR)
      return Promise.reject(new ApiError(-1, GENERIC_ERROR, null, status))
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
  /** 全站 API 统一 POST：读请求参数放 config.params，写请求参数放 body */
  post<T>(url: string, data?: unknown, config?: RequestConfig): Promise<T> {
    return instance.post(url, data, config) as Promise<T>
  },
  /** 仅用于契约明确为 GET 的接口（如 /teachers/me/onboarding），其余读请求仍按统一 POST 约定 */
  get<T>(url: string, config?: RequestConfig): Promise<T> {
    return instance.get(url, config) as Promise<T>
  },
  /** multipart 上传封装：FormData 时自动去掉 Content-Type，超时放宽到 60s */
  upload<T>(url: string, form: FormData, config?: RequestConfig): Promise<T> {
    return instance.post(url, form, { timeout: UPLOAD_TIMEOUT, ...config }) as Promise<T>
  },
}

export default request
