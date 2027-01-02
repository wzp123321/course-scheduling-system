import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ReadableStream } from 'node:stream/web'
import { TextEncoder } from 'node:util'
import {
  AgentSseUnavailableError,
  AgentStreamProtocolError,
  isValidEventPayload,
  streamAgentRunEvents,
} from '@/api/agent'
import { AUTH_STORAGE_KEY } from '@/utils/tokenStorage'
import { setClientArea } from '@/utils/sourceClient'
import type { AgentSseEnvelope } from '@/types/agent'

const encoder = new TextEncoder()

const sseResponse = (chunks: Array<string | Uint8Array>, contentType = 'text/event-stream; charset=utf-8') => {
  const body = new ReadableStream({
    start(controller) {
      for (const chunk of chunks) controller.enqueue(typeof chunk === 'string' ? encoder.encode(chunk) : chunk)
      controller.close()
    },
  })
  return {
    ok: true,
    status: 200,
    headers: { get: (name: string) => (name.toLowerCase() === 'content-type' ? contentType : null) },
    body,
    text: async () => '',
  } as unknown as Response
};

const frame = (env: Record<string, unknown>, extra = ''): string => {
  return `event: ${String(env.type)}\nid: ${String(env.seq)}\ndata: ${JSON.stringify(env)}\n${extra}\n`
};

const started = {
  runId: 7,
  seq: 1,
  type: 'run.started',
  createdAt: '2027-02-06 09:00:00',
  payload: { conversationId: 55, area: 'admin', status: 'RUNNING', startedAt: '2027-02-06 09:00:00' },
}

const message = {
  runId: 7,
  seq: 2,
  type: 'message.completed',
  createdAt: '2027-02-06 09:00:01',
  payload: {
    messageId: 1001,
    role: 'ASSISTANT',
    content: '已查询到今天 3 节课',
    meta: null,
    createdAt: '2027-02-06 09:00:01',
  },
}

describe('streamAgentRunEvents（SSE 客户端）', () => {
  const fetchMock = vi.fn()

  beforeEach(() => {
    vi.stubGlobal('fetch', fetchMock)
    fetchMock.mockReset()
    window.localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({ token: 'tok-abc', teacher: null }))
    setClientArea('admin')
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    window.localStorage.clear()
  })

  it('用 fetch + Bearer + X-Source-Client 读取事件流，不把 token 放进 URL；无 lastEventId>0 时不带 Last-Event-ID', async () => {
    fetchMock.mockResolvedValue(sseResponse([frame(started), frame(message)]))
    const events: AgentSseEnvelope[] = []
    const onOpen = vi.fn()
    const onBytes = vi.fn()
    await streamAgentRunEvents(7, { onEvent: (e) => void events.push(e), onOpen, onBytes })

    expect(onOpen).toHaveBeenCalledTimes(1)
    expect(onBytes).toHaveBeenCalled()
    expect(events.map((e) => e.seq)).toEqual([1, 2])
    const [url, init] = fetchMock.mock.calls[0]
    expect(String(url)).toBe('/api/agent/runs/7/events')
    expect(String(url)).not.toContain('tok-abc')
    expect(init.method).toBe('POST')
    expect(init.headers.Authorization).toBe('Bearer tok-abc')
    expect(init.headers.Accept).toBe('text/event-stream')
    expect(init.headers['Cache-Control']).toBe('no-cache')
    expect(init.headers['X-Source-Client']).toBe('web-admin')
    expect(init.headers['Last-Event-ID']).toBeUndefined()
  })

  it('重连带 Last-Event-ID；工作台来源用 web-workbench', async () => {
    setClientArea('workbench')
    fetchMock.mockResolvedValue(sseResponse([]))
    await streamAgentRunEvents(7, { lastEventId: 4, onEvent: () => {} })
    const init = fetchMock.mock.calls[0][1]
    expect(init.headers['Last-Event-ID']).toBe('4')
    expect(init.headers['X-Source-Client']).toBe('web-workbench')
  })

  it('容忍心跳注释、CRLF、分块拆帧（包括多字节 UTF-8 被拆开）与多行 data', async () => {
    const bytes = encoder.encode(`${frame(started)}${frame(message)}: heartbeat\n\n`)
    const chunks: Array<string | Uint8Array> = [': keep-alive\r\n\r\n']
    // 每 3 字节切一块，故意把中文与 JSON 拆开
    for (let i = 0; i < bytes.length; i += 3) chunks.push(bytes.slice(i, i + 3))
    fetchMock.mockResolvedValue(sseResponse(chunks))
    const events: AgentSseEnvelope[] = []
    await streamAgentRunEvents(7, { onEvent: (e) => void events.push(e) })
    expect(events.map((e) => e.type)).toEqual(['run.started', 'message.completed'])
    expect(events[1].payload.content).toBe('已查询到今天 3 节课')
  })

  it('容忍 data 分成多行（SSE 规范用换行拼接）与结尾无空行的最后一帧丢弃', async () => {
    const env = { ...message, seq: 1 }
    // 美化后的 JSON 每行单独作为一条 data: 行（SSE 规范用换行拼接多行 data）
    const dataLines = JSON.stringify(env, null, 2)
      .split('\n')
      .map((line) => `data: ${line}`)
      .join('\n')
    const raw = `id: 1\nevent: message.completed\n${dataLines}\n\n: tail`
    fetchMock.mockResolvedValue(sseResponse([raw]))
    const events: AgentSseEnvelope[] = []
    await streamAgentRunEvents(7, { onEvent: (e) => void events.push(e) })
    expect(events).toHaveLength(1)
    expect(events[0].seq).toBe(1)
  })

  it('坏 JSON / 信封缺字段 / event 与 type 不一致 / id 与 seq 不一致 → AgentStreamProtocolError', async () => {
    const cases = [
      'event: x\nid: 1\ndata: {not-json}\n\n',
      'data: {"runId":7,"seq":1,"type":"unknown.event"}\n\n',
      `event: wrong\nid: 1\ndata: ${JSON.stringify(started)}\n\n`,
      `event: run.started\nid: 9\ndata: ${JSON.stringify(started)}\n\n`,
    ]
    for (const raw of cases) {
      fetchMock.mockResolvedValueOnce(sseResponse([raw]))
      await expect(streamAgentRunEvents(7, { onEvent: () => {} })).rejects.toBeInstanceOf(AgentStreamProtocolError)
    }
  })

  it('已知事件的 payload 缺少必需字段 → 协议错误；未知事件只校验信封', async () => {
    const bad = { ...message, payload: { messageId: 1 } }
    fetchMock.mockResolvedValue(sseResponse([frame(bad)]))
    await expect(streamAgentRunEvents(7, { onEvent: () => {} })).rejects.toBeInstanceOf(AgentStreamProtocolError)

    const unknown = { runId: 7, seq: 1, type: 'future.event', createdAt: 'x', payload: { anything: true } }
    fetchMock.mockResolvedValue(sseResponse([frame(unknown)]))
    const got: AgentSseEnvelope[] = []
    await streamAgentRunEvents(7, { onEvent: (e) => void got.push(e) })
    expect(got[0].type).toBe('future.event')
    expect(isValidEventPayload('run.completed', { status: 'COMPLETED' })).toBe(false)
    expect(isValidEventPayload('run.completed', { status: 'COMPLETED', finishedAt: 'x', finalMessageId: null, actionId: null, usage: { promptTokens: 1, completionTokens: 2, totalTokens: 3, modelCalls: 1 } })).toBe(true)
    expect(isValidEventPayload('run.waiting_confirmation', { status: 'WAITING_CONFIRMATION', finishedAt: 'x', actionId: 5 })).toBe(true)
  })

  it('message.delta 只接受字符串 delta，且可按 seq 连续消费', async () => {
    expect(isValidEventPayload('message.delta', { delta: '本月收入' })).toBe(true)
    expect(isValidEventPayload('message.delta', { delta: 123 })).toBe(false)
    expect(isValidEventPayload('message.delta', {})).toBe(false)

    const delta = {
      runId: 7,
      seq: 1,
      type: 'message.delta',
      createdAt: '2027-02-06 09:00:01',
      payload: { delta: '本月收入' },
    }
    fetchMock.mockResolvedValueOnce(sseResponse([frame(delta)]))
    const got: AgentSseEnvelope[] = []
    await streamAgentRunEvents(7, { onEvent: (e) => void got.push(e) })
    expect(got).toHaveLength(1)
    expect(got[0].type).toBe('message.delta')
    expect(got[0].payload.delta).toBe('本月收入')
  })

  it('非 SSE 响应（HTML/JSON 错误）→ AgentSseUnavailableError（带 status/code），不能当事件流读', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 404,
      headers: { get: () => 'application/json' },
      text: async () => JSON.stringify({ code: 40401, message: '不存在' }),
    } as unknown as Response)
    const err = await streamAgentRunEvents(7, { onEvent: () => {} }).catch((e) => e)
    expect(err).toBeInstanceOf(AgentSseUnavailableError)
    expect(err.network).not.toBe(true)
    expect(err.status).toBe(404)
    expect(err.code).toBe(40401)

    fetchMock.mockResolvedValueOnce(sseResponse(['<html>gateway</html>'], 'text/html'))
    const err2 = await streamAgentRunEvents(7, { onEvent: () => {} }).catch((e) => e)
    expect(err2).toBeInstanceOf(AgentSseUnavailableError)
    expect(err2.network).not.toBe(true)
  })

  it('网络失败 → AgentSseUnavailableError.network=true（上层据此重连）', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    const err = await streamAgentRunEvents(7, { onEvent: () => {} }).catch((e) => e)
    expect(err).toBeInstanceOf(AgentSseUnavailableError)
    expect(err.network).toBe(true)
  })

  it('AbortError 原样抛出（上层按 gap/watchdog 处理重连）', async () => {
    const abortErr = new DOMException('Aborted', 'AbortError')
    fetchMock.mockRejectedValue(abortErr)
    const err = await streamAgentRunEvents(7, { onEvent: () => {} }).catch((e) => e)
    expect(err).toBe(abortErr)
  })
})
