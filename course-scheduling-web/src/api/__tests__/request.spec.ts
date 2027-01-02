import { beforeEach, describe, expect, it, vi } from 'vitest'
import { AxiosError, AxiosHeaders } from 'axios'
import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'

const elMessage = vi.hoisted(() => ({
  error: vi.fn(),
  warning: vi.fn(),
  success: vi.fn(),
  info: vi.fn(),
}))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

/** 捕获 request.ts 内部创建的 axios 实例，以便替换 adapter 驱动真实拦截器 */
const captured = vi.hoisted(() => ({ instance: null as unknown }))

vi.mock('axios', async (importOriginal) => {
  const actual = await importOriginal<typeof import('axios')>()
  const realCreate = actual.default.create.bind(actual.default)
  const wrappedDefault = Object.assign(actual.default, {
    create: (...args: Parameters<typeof realCreate>) => {
      const instance = realCreate(...args)
      captured.instance = instance
      return instance
    },
  })
  return { ...actual, default: wrappedDefault }
})

import request, {
  UPLOAD_TIMEOUT,
  cleanParams,
  resetUnauthorizedNotified,
  setTokenRefresher,
  setUnauthorizedHandler,
} from '../request'
import { ApiError } from '../error'
import { clearAuthStorage, loadAuth, saveAuth } from '@/utils/tokenStorage'
import { setClientArea } from '@/utils/sourceClient'

// eslint-disable-next-line @typescript-eslint/no-explicit-any
const axiosInstance = () => captured.instance as any

type Adapter = (config: InternalAxiosRequestConfig) => Promise<AxiosResponse>

let lastConfig: InternalAxiosRequestConfig | null = null

const installAdapter = (handler: Adapter): void => {
  axiosInstance().defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return handler(config)
  }
};

const okAdapter = (data: unknown, status = 200): Adapter => {
  return async (config) => ({ data, status, statusText: 'OK', headers: {}, config })
};

const header = (config: InternalAxiosRequestConfig, name: string): string | undefined => {
  return (config.headers.get(name) as string | null | undefined) ?? undefined
};

const authTeacher = {
  id: 1,
  phone: '13800138000',
  name: '李老师',
  city: '北京',
  profileCompleted: true,
  lastLoginAt: null,
  createdAt: '2027-01-01 10:00:00',
}

describe('api/request cleanParams', () => {
  it('去掉 undefined / null / 空串，保留 0 / false / 非空串', () => {
    expect(cleanParams({ a: 1, b: '', c: null, d: undefined, e: 0, f: false, g: '  ' })).toEqual({
      a: 1,
      e: 0,
      f: false,
      g: '  ',
    })
  })

  it('空对象返回空对象', () => {
    expect(cleanParams({})).toEqual({})
  })
})

describe('api/request 实例配置', () => {
  it('baseURL 取 /api，默认超时 15s，上传超时 60s', () => {
    const defaults = axiosInstance().defaults
    expect(defaults.baseURL).toBe('/api')
    expect(defaults.timeout).toBe(15000)
    expect(UPLOAD_TIMEOUT).toBe(60000)
  })
})

describe('api/request 请求拦截器', () => {
  beforeEach(() => {
    localStorage.clear()
    setClientArea('admin')
    resetUnauthorizedNotified()
    setUnauthorizedHandler(() => {})
    elMessage.error.mockClear()
    installAdapter(okAdapter({ code: 0, message: 'ok', data: null }))
  })

  it('有会话时注入 Authorization 与 X-Source-Client', async () => {
    saveAuth({ token: 't-abc', teacher: authTeacher })
    setClientArea('workbench')
    await request.post('/anything', undefined)
    expect(lastConfig).not.toBeNull()
    expect(header(lastConfig!, 'Authorization')).toBe('Bearer t-abc')
    expect(header(lastConfig!, 'X-Source-Client')).toBe('web-workbench')
  })

  it('无会话时不注入 Authorization，但仍带 X-Source-Client', async () => {
    await request.post('/anything', undefined)
    expect(header(lastConfig!, 'Authorization')).toBeUndefined()
    expect(header(lastConfig!, 'X-Source-Client')).toBe('web-admin')
  })

  it('skipAuth 请求即使有会话也不带 Authorization', async () => {
    saveAuth({ token: 't-abc', teacher: authTeacher })
    await request.post('/auth/login', { phone: '1', password: 'x' }, { meta: { skipAuth: true } })
    expect(header(lastConfig!, 'Authorization')).toBeUndefined()
    expect(header(lastConfig!, 'X-Source-Client')).toBe('web-admin')
  })

  it('query 参数清理在请求真正发出前生效', async () => {
    await request.post('/bills', undefined, { params: { month: '2027-02', studentId: undefined, status: '', page: 1 } })
    expect(lastConfig!.params).toEqual({ month: '2027-02', page: 1 })
  })

  it('FormData 请求：拦截器移除 Content-Type 交由浏览器生成 boundary；JSON 请求保留', async () => {
    const handler = axiosInstance().interceptors.request.handlers[0].fulfilled as (
      config: InternalAxiosRequestConfig,
    ) => InternalAxiosRequestConfig
    const form = new FormData()
    form.append('file', new File(['x'], 'a.jpg', { type: 'image/jpeg' }))
    const out = handler({
      headers: new AxiosHeaders({ 'Content-Type': 'multipart/form-data' }),
      data: form,
      meta: {},
      method: 'post',
      url: '/files/upload',
    } as InternalAxiosRequestConfig)
    expect(out.headers.get('Content-Type')).toBeUndefined()

    await request.upload('/files/upload', form)
    expect(lastConfig!.data).toBeInstanceOf(FormData)
    expect(lastConfig!.timeout).toBe(UPLOAD_TIMEOUT)

    await request.post('/slots', { name: '上午' })
    expect(String(header(lastConfig!, 'Content-Type'))).toContain('application/json')
  })

  it('自定义 config.timeout 覆盖上传默认超时', async () => {
    const form = new FormData()
    await request.upload('/files/upload', form, { timeout: 1234 })
    expect(lastConfig!.timeout).toBe(1234)
  })
})

describe('api/request 响应拦截器', () => {
  beforeEach(() => {
    localStorage.clear()
    setClientArea('admin')
    resetUnauthorizedNotified()
    setUnauthorizedHandler(() => {})
    setTokenRefresher(null)
    elMessage.error.mockClear()
  })

  it('code=0 时解包返回 data', async () => {
    installAdapter(okAdapter({ code: 0, message: 'ok', data: { id: 7, name: '数学' } }))
    await expect(request.post('/subjects', undefined)).resolves.toEqual({ id: 7, name: '数学' })
  })

  it('code!=0 时 reject ApiError 并统一弹出错误文案', async () => {
    installAdapter(okAdapter({ code: 40005, message: '图片超出大小限制', data: { maxMb: 5 } }))
    await expect(request.post('/files/upload', undefined)).rejects.toMatchObject({
      name: 'ApiError',
      code: 40005,
      message: '图片超出大小限制',
      data: { maxMb: 5 },
      httpStatus: 200,
    })
    expect(elMessage.error).toHaveBeenCalledWith('图片超出大小限制')
  })

  it('silentError 抑制业务错误提示，但仍 reject', async () => {
    installAdapter(okAdapter({ code: 40401, message: '学生不存在', data: null }))
    await expect(request.post('/students/1', undefined, { meta: { silentError: true } })).rejects.toBeInstanceOf(ApiError)
    expect(elMessage.error).not.toHaveBeenCalled()
  })

  it('响应体不是 { code, message } 结构时按 -1 处理并提示', async () => {
    installAdapter(okAdapter('<html>bad gateway</html>'))
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: -1, message: '服务暂不可用，请稍后重试', httpStatus: 200 })
    expect(elMessage.error).toHaveBeenCalledWith('服务暂不可用，请稍后重试')
  })

  it('后端技术性 message 降级为友好文案，不展示给教师', async () => {
    installAdapter(okAdapter({ code: 40003, message: '写请求缺少或非法的 X-Source-Client', data: null }))
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: 40003, message: '服务暂不可用，请稍后重试' })
    expect(elMessage.error).toHaveBeenCalledWith('服务暂不可用，请稍后重试')
  })

  it('后端具体业务 message（含 50000）直接展示给教师', async () => {
    installAdapter(okAdapter({ code: 50000, message: '文件保存失败，请重试', data: null }))
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: 50000, message: '文件保存失败，请重试' })
    expect(elMessage.error).toHaveBeenCalledWith('文件保存失败，请重试')
  })

  it('code=40101 清空会话、通知 handler 并节流提示', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    saveAuth({ token: 't-abc', teacher: authTeacher })
    installAdapter(okAdapter({ code: 40101, message: '登录已失效', data: null }))

    await expect(request.post('/a', undefined)).rejects.toMatchObject({ code: 40101 })
    await expect(request.post('/b', undefined)).rejects.toMatchObject({ code: 40101 })

    expect(handler).toHaveBeenCalledTimes(2)
    expect(elMessage.error).toHaveBeenCalledTimes(1)
    expect(elMessage.error).toHaveBeenCalledWith('登录已失效，请重新登录')
    expect(loadAuth()).toBeNull()
  })

  it('HTTP 401 走统一未授权处理', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    installAdapter(async (config) => {
      throw new AxiosError('Unauthorized', 'ERR_BAD_REQUEST', config, null, {
        status: 401,
        statusText: 'Unauthorized',
        data: { message: 'unauthorized' },
        headers: {},
        config,
      })
    })
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: 40101, httpStatus: 401 })
    expect(handler).toHaveBeenCalledTimes(1)
    expect(elMessage.error).toHaveBeenCalledWith('登录已失效，请重新登录')
  })

  it('HTTP 500 映射为 ApiError(-1) 且不展示 HTTP 状态码，silentError 时不弹提示', async () => {
    installAdapter(async (config) => {
      throw new AxiosError('boom', 'ERR_BAD_RESPONSE', config, null, {
        status: 500,
        statusText: 'Internal Server Error',
        data: null,
        headers: {},
        config,
      })
    })
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: -1, httpStatus: 500, message: '服务暂不可用，请稍后重试' })
    expect(elMessage.error).toHaveBeenCalledWith('服务暂不可用，请稍后重试')
    elMessage.error.mockClear()

    await expect(request.post('/x', undefined, { meta: { silentError: true } })).rejects.toMatchObject({ httpStatus: 500 })
    expect(elMessage.error).not.toHaveBeenCalled()
  })

  it('超时 / 网络异常映射为 -1 并给出对应文案', async () => {
    installAdapter(async (config) => {
      throw new AxiosError('timeout', 'ECONNABORTED', config)
    })
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: -1, message: '请求超时，请稍后重试' })
    expect(elMessage.error).toHaveBeenCalledWith('请求超时，请稍后重试')
    elMessage.error.mockClear()

    installAdapter(async (config) => {
      throw new AxiosError('Network Error', 'ERR_NETWORK', config)
    })
    await expect(request.post('/x', undefined)).rejects.toMatchObject({ code: -1, message: '网络异常，请检查网络后重试' })
    expect(elMessage.error).toHaveBeenCalledWith('网络异常，请检查网络后重试')
  })

  it('取消请求原样抛出，不转为 ApiError', async () => {
    const canceled = new AxiosError('canceled', 'ERR_CANCELED')
    installAdapter(async () => {
      throw Object.assign(canceled, { __CANCEL__: true })
    })
    await expect(request.post('/x', undefined)).rejects.toBe(canceled)
    expect(elMessage.error).not.toHaveBeenCalled()
  })

  it('silentError 的 HTTP 401 仍触发 handler', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    installAdapter(async (config) => {
      throw new AxiosError('Unauthorized', 'ERR_BAD_REQUEST', config, null, {
        status: 401,
        statusText: 'Unauthorized',
        data: null,
        headers: {},
        config,
      })
    })
    await expect(request.post('/x', undefined, { meta: { silentError: true } })).rejects.toMatchObject({ code: 40101 })
    expect(handler).toHaveBeenCalledTimes(1)
  })

  it('clearAuthStorage 后再次 401 可重新提示（reset 节流标记）', async () => {
    saveAuth({ token: 't-abc', teacher: authTeacher })
    installAdapter(okAdapter({ code: 40101, message: '登录已失效', data: null }))
    await expect(request.post('/a', undefined)).rejects.toBeInstanceOf(ApiError)
    expect(elMessage.error).toHaveBeenCalledTimes(1)
    resetUnauthorizedNotified()
    clearAuthStorage()
    await expect(request.post('/a', undefined)).rejects.toBeInstanceOf(ApiError)
    expect(elMessage.error).toHaveBeenCalledTimes(2)
  })

  it('40101 时换取新令牌并重放原请求成功，不清理会话', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    saveAuth({ token: 't-expired', teacher: authTeacher })
    setTokenRefresher(async () => 't-fresh')
    let calls = 0
    installAdapter(async (config) => {
      calls++
      if (calls === 1) return okAdapter({ code: 40101, message: '登录已失效', data: null })(config)
      return okAdapter({ code: 0, message: 'ok', data: { ok: true } })(config)
    })

    await expect(request.post('/a', undefined)).resolves.toEqual({ ok: true })
    expect(calls).toBe(2)
    expect(header(lastConfig!, 'Authorization')).toBe('Bearer t-fresh')
    expect(handler).not.toHaveBeenCalled()
    expect(loadAuth()?.token).toBe('t-expired')
  })

  it('并发 401 共享一次令牌刷新，刷新失败才清会话跳登录', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    saveAuth({ token: 't-expired', teacher: authTeacher })
    const refresher = vi.fn().mockResolvedValue(null)
    setTokenRefresher(refresher)
    installAdapter(okAdapter({ code: 40101, message: '登录已失效', data: null }))

    const results = await Promise.allSettled([request.post('/a', undefined), request.post('/b', undefined)])
    expect(results.every((r) => r.status === 'rejected')).toBe(true)
    expect(refresher).toHaveBeenCalledTimes(1)
    expect(handler).toHaveBeenCalledTimes(2)
    expect(loadAuth()).toBeNull()
  })
})
