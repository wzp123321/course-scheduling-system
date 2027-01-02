import { request } from './request'
import { ApiError } from './error'
import { handleUnauthorizedResponse, refreshAccessToken } from './request'
import { getToken } from '@/utils/tokenStorage'
import { getSourceClient } from '@/utils/sourceClient'
import type { PageResult } from '@/types/common'
import type {
  AgentActionVO,
  AgentConversationDetailVO,
  AgentConversationSummaryVO,
  AgentRunCreateRequest,
  AgentRunCreatedVO,
  AgentRunDetailVO,
  AgentRunVO,
  AgentSseEnvelope,
  AgentStatusVO,
} from '@/types/agent'

/**
 * 教师助手 API（design-detail §10.2）。
 * 普通接口走 axios（错误由请求层统一解包/抛 ApiError），事件流手写 fetch + ReadableStream。
 */

/* ------------------------------ 普通接口 ------------------------------ */

export const getAgentStatus = (area: 'admin' | 'workbench'): Promise<AgentStatusVO> => {
  return request.post<AgentStatusVO>('/agent/status', undefined, { params: { area }, meta: { silentError: true } })
};

export const listAgentConversations = (query: {
  area: 'admin' | 'workbench'
  page?: number
  size?: number
}): Promise<PageResult<AgentConversationSummaryVO>> => {
  return request.post<PageResult<AgentConversationSummaryVO>>('/agent/conversations', undefined, {
    params: query,
    meta: { silentError: true },
  })
};

export const getAgentConversation = (
  id: number,
  query?: { messagePage?: number; messageSize?: number; actionPage?: number; actionSize?: number },
): Promise<AgentConversationDetailVO> => {
  return request.post<AgentConversationDetailVO>(`/agent/conversations/${id}`, undefined, {
    params: {
      messagePage: query?.messagePage ?? 1,
      messageSize: query?.messageSize ?? 30,
      actionPage: query?.actionPage ?? 1,
      actionSize: query?.actionSize ?? 20,
    },
    meta: { silentError: true },
  })
};

export const createAgentRun = (req: AgentRunCreateRequest): Promise<AgentRunCreatedVO> => {
  // 只构造契约字段；不展开任何 Vue 对象/页面筛选对象
  const body: AgentRunCreateRequest = {
    conversationId: req.conversationId ?? null,
    area: req.area,
    message: req.message,
    context: req.context ?? null,
    clientRequestId: req.clientRequestId,
  }
  return request.post<AgentRunCreatedVO>('/agent/runs', body, { meta: { silentError: true } })
};

export const cancelAgentRun = (runId: number): Promise<AgentRunVO> => {
  return request.post<AgentRunVO>(`/agent/runs/${runId}/cancel`, undefined, { meta: { silentError: true } })
};

export const getAgentRun = (runId: number): Promise<AgentRunDetailVO> => {
  return request.post<AgentRunDetailVO>(`/agent/runs/${runId}`, undefined, { meta: { silentError: true } })
};

export const getAgentAction = (actionId: number): Promise<AgentActionVO> => {
  return request.post<AgentActionVO>(`/agent/actions/${actionId}`, undefined, { meta: { silentError: true } })
};

/** 确认请求体必须只含 expectedRevision（字面量，不展开 action/preview/金额/日期） */
export const confirmAgentAction = (actionId: number, expectedRevision: string): Promise<AgentActionVO> => {
  return request.post<AgentActionVO>(
    `/agent/actions/${actionId}/confirm`,
    { expectedRevision } satisfies { expectedRevision: string },
    { meta: { silentError: true } },
  )
};

export const cancelAgentAction = (actionId: number): Promise<AgentActionVO> => {
  return request.post<AgentActionVO>(`/agent/actions/${actionId}/cancel`, undefined, {
    meta: { silentError: true },
  })
};

/* ------------------------------ SSE 错误类型 ------------------------------ */

/** 代理/协议不可用（非 event-stream、404、空响应等）：store 应转 GET run 轮询 */
export class AgentSseUnavailableError extends Error {
  status?: number
  code?: number
  /** 网络中断（应按 Last-Event-ID 重连）而不是代理/协议不可用（应转 GET 轮询） */
  network?: boolean
  constructor(message = '事件流不可用', extra?: { status?: number; code?: number; network?: boolean }) {
    super(message)
    this.name = 'AgentSseUnavailableError'
    this.status = extra?.status
    this.code = extra?.code
    this.network = extra?.network
  }
}

/** 事件流协议错误（坏帧/缺字段/类型不匹配）：store 应转 GET 轮询，不重放半截数据 */
export class AgentStreamProtocolError extends Error {
  constructor(message = '事件流协议错误') {
    super(message)
    this.name = 'AgentStreamProtocolError'
  }
}

/* ------------------------------ SSE 载荷校验 ------------------------------ */

const isObj = (v: unknown): v is Record<string, unknown> => {
  return typeof v === 'object' && v !== null && !Array.isArray(v)
};
const isStr = (v: unknown): v is string => {
  return typeof v === 'string'
};
const isNum = (v: unknown): v is number => {
  return typeof v === 'number' && Number.isFinite(v)
};
const isNumOrNull = (v: unknown): boolean => {
  return v === null || isNum(v)
};
const isStrOrNull = (v: unknown): boolean => {
  return v === null || typeof v === 'string'
};

const KNOWN_EVENTS = new Set([
  'run.started',
  'tool.started',
  'tool.completed',
  'message.delta',
  'message.completed',
  'action.proposed',
  'guided.proposed',
  'run.completed',
  'run.failed',
  'run.cancelled',
  'run.waiting_confirmation',
])

const validUsage = (v: unknown): boolean => {
  return (
    isObj(v) &&
    isNum(v.promptTokens) &&
    isNum(v.completionTokens) &&
    isNum(v.totalTokens) &&
    isNum(v.modelCalls)
  )
};

/** 已知事件的 payload 必需字段校验（未知事件只校验信封） */
export const isValidEventPayload = (type: string, payload: unknown): boolean => {
  if (!isObj(payload)) return false
  switch (type) {
    case 'run.started':
      return (
        isNum(payload.conversationId) &&
        isStr(payload.area) &&
        payload.status === 'RUNNING' &&
        isStr(payload.startedAt)
      )
    case 'tool.started':
      return (
        isNum(payload.toolCallId) &&
        isStr(payload.toolName) &&
        isStr(payload.toolGroup) &&
        isStr(payload.toolType) &&
        isNum(payload.step)
      )
    case 'tool.completed':
      return (
        isNum(payload.toolCallId) &&
        isStr(payload.toolName) &&
        (payload.status === 'SUCCEEDED' || payload.status === 'FAILED') &&
        isNum(payload.durationMs) &&
        isStrOrNull(payload.errorCode) &&
        Array.isArray(payload.objectIds)
      )
    case 'message.delta':
      return isStr(payload.delta)
    case 'message.completed':
      return (
        isNum(payload.messageId) &&
        payload.role === 'ASSISTANT' &&
        isStr(payload.content) &&
        (payload.meta === null || isObj(payload.meta)) &&
        isStr(payload.createdAt)
      )
    case 'action.proposed':
      return (
        isNum(payload.actionId) &&
        isStr(payload.kind) &&
        isStr(payload.kindLabel) &&
        payload.mode === 'EXECUTABLE' &&
        payload.status === 'PROPOSED' &&
        isStr(payload.revision) &&
        isStr(payload.impactDigest) &&
        isStr(payload.targetType) &&
        isNumOrNull(payload.targetId) &&
        isStr(payload.expiresAt) &&
        isObj(payload.preview)
      )
    case 'guided.proposed':
      return (
        isNum(payload.actionId) &&
        isStr(payload.kind) &&
        isStr(payload.kindLabel) &&
        payload.mode === 'GUIDED' &&
        payload.status === 'GUIDE_ONLY' &&
        isStr(payload.targetType) &&
        isNumOrNull(payload.targetId) &&
        isObj(payload.preview)
      )
    case 'run.completed':
      return (
        payload.status === 'COMPLETED' &&
        isStr(payload.finishedAt) &&
        isNumOrNull(payload.finalMessageId) &&
        isNumOrNull(payload.actionId) &&
        validUsage(payload.usage)
      )
    case 'run.failed':
      return (
        payload.status === 'FAILED' &&
        isStr(payload.finishedAt) &&
        isStr(payload.errorCode) &&
        isStr(payload.message)
      )
    case 'run.cancelled':
      return payload.status === 'CANCELLED' && isStr(payload.finishedAt)
    case 'run.waiting_confirmation':
      return payload.status === 'WAITING_CONFIRMATION' && isStr(payload.finishedAt) && isNum(payload.actionId)
    default:
      return true
  }
};

const isAbortError = (err: unknown): boolean => {
  return (
    (typeof DOMException !== 'undefined' && err instanceof DOMException && err.name === 'AbortError') ||
    (err instanceof Error && err.name === 'AbortError')
  )
};

/* ------------------------------ SSE 客户端 ------------------------------ */

export interface AgentStreamOptions {
  /** 连续已应用的最后一个 seq（缺省 0） */
  lastEventId?: number
  signal?: AbortSignal
  onEvent: (env: AgentSseEnvelope) => void | Promise<void>
  /** 每收到一段原始字节（含心跳注释）回调一次，用于重置看门狗 */
  onBytes?: (bytes: number) => void
  /** 响应头确认是 text/event-stream 后回调 */
  onOpen?: () => void
}

const sseUrl = (runId: number): string => {
  const base = String(import.meta.env.VITE_API_BASE || '/api').replace(/\/+$/, '')
  return `${base}/agent/runs/${runId}/events`
};

const openAgentStream = async (
  runId: number,
  accessToken: string,
  options: AgentStreamOptions,
): Promise<Response> => {
  const headers: Record<string, string> = {
    Authorization: `Bearer ${accessToken}`,
    Accept: 'text/event-stream',
    'Cache-Control': 'no-cache',
    'X-Source-Client': getSourceClient(),
  }
  if (typeof options.lastEventId === 'number' && options.lastEventId > 0) {
    headers['Last-Event-ID'] = String(Math.floor(options.lastEventId))
  }
  try {
    return await fetch(sseUrl(runId), {
      method: 'POST',
      headers,
      signal: options.signal,
      cache: 'no-store',
      credentials: 'same-origin',
    })
  } catch (err) {
    if (isAbortError(err)) throw err
    throw new AgentSseUnavailableError('事件流连接失败', { network: true })
  }
};

const assertAgentStreamResponse = async (response: Response): Promise<void> => {
  const contentType = (response.headers.get('content-type') || '').toLowerCase()
  if (response.ok && contentType.startsWith('text/event-stream')) return
  // 建立前返回的普通 JSON 错误（HTTP 200 或非 2xx）按统一响应解析；不能当事件流读取
  let code: number | undefined
  try {
    const parsed: unknown = JSON.parse(await response.text())
    if (isObj(parsed) && typeof parsed.code === 'number') code = parsed.code
  } catch {
    // 非 JSON（HTML/空响应等）
  }
  if (code === 40101) {
    handleUnauthorizedResponse()
    throw new ApiError(40101, '登录已失效，请重新登录', null, response.status)
  }
  throw new AgentSseUnavailableError(`事件流不可用（HTTP ${response.status}）`, {
    status: response.status,
    code,
  })
};

/** 解析并校验一个完整 SSE 帧；纯注释帧返回 null（可能抛 AgentStreamProtocolError） */
const parseSseFrame = (frame: string): AgentSseEnvelope | null => {
  const lines = frame.split('\n')
  let eventName: string | null = null
  let frameId: string | null = null
  const dataLines: string[] = []
  for (const rawLine of lines) {
    if (rawLine === '') continue
    if (rawLine.startsWith(':')) continue // 注释/心跳
    const colon = rawLine.indexOf(':')
    const field = colon < 0 ? rawLine : rawLine.slice(0, colon)
    let value = colon < 0 ? '' : rawLine.slice(colon + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    if (field === 'data') dataLines.push(value)
    else if (field === 'event') eventName = value
    else if (field === 'id') frameId = value
    // retry / 未知字段忽略
  }
  if (dataLines.length === 0) return null // 纯注释帧
  let parsed: unknown
  try {
    parsed = JSON.parse(dataLines.join('\n'))
  } catch {
    throw new AgentStreamProtocolError('事件 data 不是合法 JSON')
  }
  if (!isObj(parsed)) throw new AgentStreamProtocolError('事件信封不是对象')
  const { runId, seq, type, createdAt, payload } = parsed
  if (!isNum(runId) || !isNum(seq) || !Number.isInteger(seq) || seq < 1 || !isStr(type) || !isStr(createdAt)) {
    throw new AgentStreamProtocolError('事件信封缺少必需字段')
  }
  if (payload === undefined || payload === null) throw new AgentStreamProtocolError('事件缺少 payload')
  if (frameId !== null) {
    if (!/^\d+$/.test(frameId) || Number(frameId) !== seq) {
      throw new AgentStreamProtocolError('事件 id 与 seq 不一致')
    }
  }
  if (eventName !== null && eventName !== type) {
    throw new AgentStreamProtocolError('事件 event 与 type 不一致')
  }
  if (KNOWN_EVENTS.has(type) && !isValidEventPayload(type, payload)) {
    throw new AgentStreamProtocolError(`事件 ${type} 的 payload 不完整`)
  }
  if (!isObj(payload)) throw new AgentStreamProtocolError('事件 payload 不是对象')
  return { runId, seq, type, createdAt, payload } as AgentSseEnvelope
};

const consumeAgentStream = async (
  reader: ReadableStreamDefaultReader<Uint8Array>,
  options: AgentStreamOptions,
): Promise<void> => {
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  try {
    for (;;) {
      const { value, done } = await reader.read()
      if (done) break
      if (!value || value.byteLength === 0) continue
      options.onBytes?.(value.byteLength)
      buffer += decoder.decode(value, { stream: true })

      // 规范化换行：把末尾单独 \r 留到下一块，避免 CRLF 被拆开时误判
      let pendingCR = buffer.endsWith('\r')
      let normalized = pendingCR ? buffer.slice(0, -1) : buffer
      normalized = normalized.replace(/\r\n/g, '\n').replace(/\r/g, '\n')
      let idx = normalized.indexOf('\n\n')
      while (idx >= 0) {
        const frame = normalized.slice(0, idx)
        normalized = normalized.slice(idx + 2)
        const env = parseSseFrame(frame)
        if (env !== null) await options.onEvent(env)
        if (options.signal?.aborted) return
        idx = normalized.indexOf('\n\n')
      }
      buffer = normalized + (pendingCR ? '\r' : '')

      // 让出微任务，确保 onEvent 内触发的 abort 在下一块前生效
      await Promise.resolve()
      if (options.signal?.aborted) return
    }
  } catch (err) {
    if (isAbortError(err)) throw err
    if (err instanceof AgentStreamProtocolError) throw err
    // 读取中断（网络）：按 Last-Event-ID 重连；协议错误由上层转 GET 轮询
    throw new AgentSseUnavailableError('事件流读取中断', { network: true })
  } finally {
    try {
      reader.releaseLock()
    } catch {
      // ignore
    }
  }
};

/**
 * 使用 fetch + ReadableStream 读取 run 事件流（不使用 EventSource，令牌不进 URL）。
 * 正常 EOF 时 resolve；AbortError 原样抛出；不可用/协议错误分别抛对应错误类型。
 */
export const streamAgentRunEvents = async (runId: number, options: AgentStreamOptions): Promise<void> => {
  const token = getToken()
  if (!token) {
    handleUnauthorizedResponse()
    throw new ApiError(40101, '登录已失效，请重新登录', null, 401)
  }
  let response = await openAgentStream(runId, token, options)
  if (response.status === 401) {
    // 令牌过期先静默换发一次再重连事件流；刷新失败才清会话跳登录
    const refreshed = await refreshAccessToken()
    if (refreshed) response = await openAgentStream(runId, refreshed, options)
    if (response.status === 401) {
      handleUnauthorizedResponse()
      throw new ApiError(40101, '登录已失效，请重新登录', null, 401)
    }
  }
  await assertAgentStreamResponse(response)

  const body = response.body
  if (!body || typeof body.getReader !== 'function') {
    throw new AgentSseUnavailableError('事件流响应体为空')
  }
  options.onOpen?.()
  await consumeAgentStream(body.getReader(), options)
};
