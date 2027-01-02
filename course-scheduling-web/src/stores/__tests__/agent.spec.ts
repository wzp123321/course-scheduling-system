import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getAgentStatus: vi.fn(),
  listAgentConversations: vi.fn(),
  getAgentConversation: vi.fn(),
  createAgentRun: vi.fn(),
  cancelAgentRun: vi.fn(),
  getAgentRun: vi.fn(),
  getAgentAction: vi.fn(),
  confirmAgentAction: vi.fn(),
  cancelAgentAction: vi.fn(),
  streamAgentRunEvents: vi.fn(),
}))
vi.mock('@/api/agent', () => api)

import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import { ApiError } from '@/api/error'
import type {
  AgentActionPreviewVO,
  AgentActionVO,
  AgentArea,
  AgentConversationDetailVO,
  AgentRunDetailVO,
  AgentRunVO,
  AgentSseEnvelope,
  AgentStatusVO,
} from '@/types/agent'

/* ------------------------------ fixtures ------------------------------ */

const makeStatus = (overrides: Partial<AgentStatusVO> = {}): AgentStatusVO => {
  return {
    enabled: true,
    modelConfigured: true,
    disabledReason: null,
    area: 'admin',
    areaLabel: '管理后台',
    tools: [{ name: 'list_lessons', title: '查询课次', description: '按月份/学生查询', type: 'read', group: 'lesson' }],
    limits: { actionTtlSeconds: 600, maxMessageChars: 4000, retentionDays: 30 },
    ...overrides,
  }
};

const makeRun = (overrides: Partial<AgentRunVO> = {}): AgentRunVO => {
  return {
    id: 77,
    conversationId: 55,
    area: 'admin',
    status: 'RUNNING',
    model: 'deepseek-chat',
    promptVersion: 'v1',
    toolSchemaVersion: 'v1',
    usage: { promptTokens: 0, completionTokens: 0, totalTokens: 0, modelCalls: 0 },
    stepCount: 0,
    cancelRequested: false,
    errorCode: null,
    errorMessage: null,
    finalMessageId: null,
    startedAt: '2027-02-06 08:00:00',
    finishedAt: null,
    createdAt: '2027-02-06 08:00:00',
    ...overrides,
  }
};

const makePreview = (overrides: Partial<AgentActionPreviewVO> = {}): AgentActionPreviewVO => {
  return {
    title: '完成课次：张伟 · 语文',
    summary: '将把课次标记为已完成',
    targetType: 'LESSON',
    targetId: 9,
    targetLabel: '张伟 · 2027-02-06 · 上午',
    changes: [{ field: 'status', label: '状态', before: '待上课', after: '已完成' }],
    impacts: [],
    warnings: [],
    schedule: null,
    lesson: null,
    bill: null,
    guide: null,
    ...overrides,
  }
};

const makeAction = (overrides: Partial<AgentActionVO> = {}): AgentActionVO => {
  return {
    id: 11,
    runId: 77,
    conversationId: 55,
    area: 'admin',
    mode: 'EXECUTABLE',
    kind: 'LESSON_COMPLETE',
    kindLabel: '完成课次',
    targetType: 'LESSON',
    targetId: 9,
    status: 'PROPOSED',
    revision: 'rev-1',
    impactDigest: 'digest-1',
    traceId: 'trace-1',
    preview: makePreview(),
    result: null,
    errorCode: null,
    errorMessage: null,
    expiresAt: '2099-01-01 00:00:00',
    confirmedAt: null,
    executedAt: null,
    createdAt: '2027-02-06 08:00:00',
    ...overrides,
  }
};

const makeConversationDetail = (overrides: Partial<AgentConversationDetailVO> = {}): AgentConversationDetailVO => {
  return {
    conversation: {
      id: 55,
      area: 'admin',
      title: '今天的课',
      createdAt: '2027-02-06 08:00:00',
      updatedAt: '2027-02-06 08:00:00',
    },
    messages: { list: [], total: 0, page: 1, size: 30 },
    runs: [],
    actions: { list: [], total: 0, page: 1, size: 20 },
    ...overrides,
  }
};

const makeRunDetail = (run: AgentRunVO): AgentRunDetailVO => {
  return { run, assistantMessage: null, actions: [] }
};

const env = (runId: number, seq: number, type: string, payload: Record<string, unknown>): AgentSseEnvelope => {
  return { runId, seq, type, createdAt: '2027-02-06 08:00:00', payload }
};

/** SSE mock：返回一个永不 resolve 的 Promise，只有 abort 时以 AbortError 结束（与真实客户端一致） */
const hangingStream = (): void => {
  api.streamAgentRunEvents.mockImplementation((_runId: number, options: { signal?: AbortSignal }) => {
    return new Promise((_resolve, reject) => {
      options.signal?.addEventListener('abort', () => reject(new DOMException('Aborted', 'AbortError')))
    })
  })
};

const enterReady = async (area: AgentArea = 'admin'): Promise<ReturnType<typeof useAgentStore>> => {
  api.getAgentStatus.mockResolvedValue(makeStatus({ area }))
  api.listAgentConversations.mockResolvedValue({ list: [], total: 0, page: 1, size: 20 })
  const store = useAgentStore()
  store.enterArea(area)
  await flushPromises()
  return store
};

let store: ReturnType<typeof useAgentStore>

beforeEach(() => {
  vi.useRealTimers()
  setActivePinia(createPinia())
  vi.clearAllMocks()
  window.localStorage.clear()
  window.sessionStorage.clear()
})

afterEach(() => {
  try {
    store?.leaveArea('admin')
    store?.leaveArea('workbench')
  } catch {
    // ignore
  }
  vi.useRealTimers()
})

/* ------------------------------ tests ------------------------------ */

describe('agent store — 区域/状态/抽屉', () => {
  it('enterArea 加载状态，openDrawer 拉历史，closeDrawer 只隐藏；未启用时 statusUsable=false', async () => {
    store = await enterReady('admin')
    expect(api.getAgentStatus).toHaveBeenCalledWith('admin')
    expect(store.statusPhaseByArea.admin).toBe('ready')
    expect(store.statusUsable).toBe(true)

    store.openDrawer()
    await flushPromises()
    expect(store.opened).toBe(true)
    expect(api.listAgentConversations).toHaveBeenCalledWith({ area: 'admin', page: 1, size: 20 })
    expect(store.currentConversationId).toBeNull()

    store.closeDrawer()
    expect(store.opened).toBe(false)
    expect(api.cancelAgentRun).not.toHaveBeenCalled()
    expect(api.cancelAgentAction).not.toHaveBeenCalled()

    store.leaveArea('admin')
    // 未启用 / 模型未配置 都不可用
    api.getAgentStatus.mockResolvedValue(makeStatus({ enabled: true, modelConfigured: false }))
    store.enterArea('admin')
    await flushPromises()
    expect(store.statusUsable).toBe(false)
    await store.sendMessage('你好')
    expect(api.createAgentRun).not.toHaveBeenCalled()
  })

  it('每次 openDrawer 都进入新对话，不恢复上次会话，也不取消服务端动作', async () => {
    store = await enterReady('admin')
    api.getAgentConversation.mockResolvedValue(makeConversationDetail())
    await store.selectConversation(55)
    expect(store.currentConversationId).toBe(55)
    api.getAgentConversation.mockClear()

    store.closeDrawer()
    store.openDrawer()
    await flushPromises()
    expect(store.opened).toBe(true)
    expect(store.currentConversationId).toBeNull()
    expect(store.messages).toEqual([])
    expect(api.getAgentConversation).not.toHaveBeenCalled()
    expect(api.cancelAgentRun).not.toHaveBeenCalled()
    expect(api.cancelAgentAction).not.toHaveBeenCalled()
  })
})

describe('agent store — 发送与幂等重试', () => {
  it('发送时只带白名单上下文；成功后清空待发、载入会话并订阅 SSE', async () => {
    store = await enterReady('admin')
    useAgentContextStore().setPageContext('admin-bills', {
      routeName: 'admin-bills',
      month: '2027-02',
      billId: 5,
      studentId: 18,
      token: 'nope',
    } as never)

    api.createAgentRun.mockResolvedValue({ runId: 77, conversationId: 55, status: 'RUNNING', duplicate: false })
    api.getAgentConversation.mockResolvedValue(
      makeConversationDetail({
        runs: [makeRun()],
        messages: {
          list: [
            {
              id: 100,
              conversationId: 55,
              runId: 77,
              role: 'USER',
              content: '查一下这个账单',
              meta: null,
              actionId: null,
              createdAt: '2027-02-06 08:00:00',
            },
          ],
          total: 1,
          page: 1,
          size: 30,
        },
      }),
    )
    api.getAgentRun.mockResolvedValue(makeRunDetail(makeRun()))
    hangingStream()

    const ok = await store.sendMessage('  查一下这个账单  ')
    await flushPromises()
    expect(ok).toBe(true)
    expect(api.createAgentRun).toHaveBeenCalledTimes(1)
    const request = api.createAgentRun.mock.calls[0][0]
    expect(request).toMatchObject({
      conversationId: null,
      area: 'admin',
      message: '查一下这个账单',
      context: { routeName: 'admin-bills', month: '2027-02', billId: 5, studentId: 18 },
    })
    expect(JSON.stringify(request)).not.toContain('nope')
    expect(request.clientRequestId.length).toBeGreaterThan(0)
    expect(store.pendingSend).toBeNull()
    expect(store.sendPhase).toBe('idle')
    expect(store.currentConversationId).toBe(55)
    expect(store.messages.map((m) => m.content)).toEqual(['查一下这个账单'])
    expect(store.activeRun?.id).toBe(77)
    expect(store.runTransport).toBe('sse')
    expect(api.streamAgentRunEvents).toHaveBeenCalledTimes(1)
    expect(api.streamAgentRunEvents.mock.calls[0][0]).toBe(77)
    expect(api.streamAgentRunEvents.mock.calls[0][1].lastEventId).toBe(0)
  })

  it('响应未知(-1) 保留同一请求快照；retryPendingSend 原样复用 clientRequestId 与 context；成功后才清待发', async () => {
    store = await enterReady('admin')
    useAgentContextStore().setPageContext('admin-bills', { routeName: 'admin-bills', month: '2027-02', billId: 5 })
    api.createAgentRun
      .mockRejectedValueOnce(new ApiError(-1, '网络异常'))
      .mockResolvedValueOnce({ runId: 77, conversationId: 55, status: 'RUNNING', duplicate: false })
    api.getAgentConversation.mockResolvedValue(makeConversationDetail({ runs: [makeRun()] }))
    api.getAgentRun.mockResolvedValue(makeRunDetail(makeRun()))
    hangingStream()

    const ok1 = await store.sendMessage('查一下这个账单')
    expect(ok1).toBe(false)
    expect(store.sendPhase).toBe('uncertain')
    expect(store.pendingSend).not.toBeNull()
    const firstRequest = api.createAgentRun.mock.calls[0][0]
    expect(store.pendingSend!.request).toEqual(firstRequest)

    // 不确定阶段普通 sendMessage 被拦截，不能换新 clientRequestId
    const blocked = await store.sendMessage('换个问题')
    expect(blocked).toBe(false)
    expect(api.createAgentRun).toHaveBeenCalledTimes(1)

    const ok2 = await store.retryPendingSend()
    await flushPromises()
    expect(ok2).toBe(true)
    expect(api.createAgentRun).toHaveBeenCalledTimes(2)
    expect(api.createAgentRun.mock.calls[1][0]).toEqual(firstRequest)
    expect(store.pendingSend).toBeNull()
    expect(store.sendPhase).toBe('idle')
  })

  it('42412 请求标识冲突只提示并清待发，不自动重发；明确失败（42402）也清待发', async () => {
    store = await enterReady('admin')
    api.createAgentRun.mockRejectedValueOnce(new ApiError(42412, '请求标识冲突'))
    await store.sendMessage('查课')
    expect(store.pendingSend).toBeNull()
    expect(store.sendPhase).toBe('idle')
    expect(store.notice?.message).toContain('请求标识')
    expect(api.createAgentRun).toHaveBeenCalledTimes(1)

    api.createAgentRun.mockRejectedValueOnce(new ApiError(42402, '忙碌'))
    await store.sendMessage('查课')
    expect(store.pendingSend).toBeNull()
    expect(store.sendPhase).toBe('idle')
    expect(api.createAgentRun).toHaveBeenCalledTimes(2)
  })

  it('42413 区域与会话不一致：丢弃当前会话与待发，刷新历史；不重发', async () => {
    store = await enterReady('admin')
    store.currentConversationId = 55
    api.createAgentRun.mockRejectedValueOnce(new ApiError(42413, '区域不一致'))
    api.listAgentConversations.mockResolvedValue({ list: [], total: 0, page: 1, size: 20 })
    const ok = await store.sendMessage('查课')
    expect(ok).toBe(false)
    expect(store.currentConversationId).toBeNull()
    expect(store.pendingSend).toBeNull()
    expect(api.createAgentRun).toHaveBeenCalledTimes(1)
    expect(api.listAgentConversations).toHaveBeenCalled()
  })
})

describe('agent store — SSE 序号缺口与等待确认', () => {
  it('seq 缺口：abort 当前流并按 Last-Event-ID 立即重连；重连后按序应用缓冲事件', async () => {
    vi.useFakeTimers()
    store = await enterReady('admin')
    api.createAgentRun.mockResolvedValue({ runId: 77, conversationId: 55, status: 'RUNNING', duplicate: false })
    api.getAgentConversation.mockResolvedValue(makeConversationDetail({ runs: [makeRun()] }))
    api.getAgentRun.mockResolvedValue(makeRunDetail(makeRun()))
    hangingStream()

    const sendPromise = store.sendMessage('查一下今天的课')
    await flushPromises()
    await sendPromise
    expect(api.streamAgentRunEvents).toHaveBeenCalledTimes(1)

    const first = api.streamAgentRunEvents.mock.calls[0][1]
    await first.onEvent(env(77, 1, 'run.started', { conversationId: 55, area: 'admin', status: 'RUNNING', startedAt: '2027-02-06 08:00:00' }))
    // 模拟收到不连续的 seq=3（seq=2 丢失）
    await first.onEvent(env(77, 3, 'tool.started', { toolCallId: 2, toolName: 'b', toolGroup: 'lesson', toolType: 'read', step: 2 }))
    expect(store.runSeqByRunId[77]).toBe(1)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(0)
    expect(api.streamAgentRunEvents).toHaveBeenCalledTimes(2)
    const second = api.streamAgentRunEvents.mock.calls[1][1]
    expect(second.lastEventId).toBe(1)

    // 第二次重连收到 seq=2 后，应自动消费已缓冲的 seq=3
    await second.onEvent(env(77, 2, 'tool.started', { toolCallId: 1, toolName: 'a', toolGroup: 'lesson', toolType: 'read', step: 1 }))
    expect(store.runSeqByRunId[77]).toBe(3)
    expect(store.toolProgress[1]?.status).toBe('RUNNING')
    expect(store.toolProgress[2]?.status).toBe('RUNNING')
  })

  it('run.waiting_confirmation 停止 run 传输并加载动作；动作终态不会把 run 改成 COMPLETED', async () => {
    store = await enterReady('admin')
    api.getAgentConversation.mockResolvedValue(
      makeConversationDetail({ runs: [makeRun()], actions: { list: [makeAction()], total: 1, page: 1, size: 20 } }),
    )
    let runFetches = 0
    api.getAgentRun.mockImplementation(async () => {
      runFetches += 1
      return runFetches === 1
        ? makeRunDetail(makeRun())
        : makeRunDetail(makeRun({ status: 'WAITING_CONFIRMATION', finishedAt: '2027-02-06 08:00:05' }))
    })
    hangingStream()
    await store.selectConversation(55)
    await flushPromises()
    expect(store.activeRun?.status).toBe('RUNNING')
    const first = api.streamAgentRunEvents.mock.calls.at(-1)![1]

    const done = makeAction({
      status: 'SUCCEEDED',
      result: { summary: '已完成', fields: [], objects: [], schedule: null },
      confirmedAt: '2027-02-06 08:01:00',
      executedAt: '2027-02-06 08:01:01',
    })
    api.getAgentAction.mockResolvedValue(done)
    await first.onEvent(env(77, 1, 'run.waiting_confirmation', { status: 'WAITING_CONFIRMATION', finishedAt: '2027-02-06 08:00:05', actionId: 11 }))
    expect(store.activeRun?.status).toBe('WAITING_CONFIRMATION')
    expect(store.runTransport).toBe('off')

    await flushPromises()
    expect(store.actionMap[11]?.status).toBe('SUCCEEDED')
    expect(store.activeRun?.status).toBe('WAITING_CONFIRMATION')
    expect(api.cancelAgentRun).not.toHaveBeenCalled()
  })

  it('message.delta 累积临时气泡，message.completed 定稿后清除且不重复', async () => {
    store = await enterReady('admin')
    api.createAgentRun.mockResolvedValue({ runId: 77, conversationId: 55, status: 'RUNNING', duplicate: false })
    api.getAgentConversation.mockResolvedValue(makeConversationDetail({ runs: [makeRun()] }))
    api.getAgentRun.mockResolvedValue(makeRunDetail(makeRun()))
    hangingStream()
    await store.sendMessage('本月收入是多少')
    await flushPromises()
    const first = api.streamAgentRunEvents.mock.calls[0][1]

    await first.onEvent(env(77, 1, 'message.delta', { delta: '本月收入' }))
    await first.onEvent(env(77, 2, 'message.delta', { delta: '为 1200 元' }))
    expect(store.streamingText).toBe('本月收入为 1200 元')
    expect(store.streamingRunId).toBe(77)
    expect(store.messages).toHaveLength(0)

    await first.onEvent(env(77, 3, 'message.completed', {
      messageId: 1001,
      role: 'ASSISTANT',
      content: '本月收入为 1200 元',
      meta: null,
      createdAt: '2027-02-06 08:00:03',
    }))
    expect(store.streamingText).toBe('')
    expect(store.streamingRunId).toBe(null)
    expect(store.messages).toHaveLength(1)
    expect(store.messages[0].content).toBe('本月收入为 1200 元')
  })

  it('流式生成中 run.failed 清除临时文本并给出错误提示', async () => {
    store = await enterReady('admin')
    api.createAgentRun.mockResolvedValue({ runId: 77, conversationId: 55, status: 'RUNNING', duplicate: false })
    api.getAgentConversation.mockResolvedValue(makeConversationDetail({ runs: [makeRun()] }))
    api.getAgentRun.mockResolvedValue(makeRunDetail(makeRun()))
    hangingStream()
    await store.sendMessage('本月收入是多少')
    await flushPromises()
    const first = api.streamAgentRunEvents.mock.calls[0][1]

    await first.onEvent(env(77, 1, 'message.delta', { delta: '半截内容' }))
    expect(store.streamingText).toBe('半截内容')
    await first.onEvent(env(77, 2, 'run.failed', {
      status: 'FAILED',
      finishedAt: '2027-02-06 08:00:03',
      errorCode: 'AGENT_MODEL_UNAVAILABLE',
      message: '助手模型服务暂不可用，请稍后重试',
    }))
    expect(store.streamingText).toBe('')
    expect(store.streamingRunId).toBe(null)
    expect(store.messages).toHaveLength(0)
    expect(store.notice?.kind).toBe('error')
  })
})

describe('agent store — 确认/核对', () => {
  const selectProposed = async (): Promise<void> => {
    store = await enterReady('admin')
    api.getAgentConversation.mockResolvedValue(
      makeConversationDetail({ actions: { list: [makeAction()], total: 1, page: 1, size: 20 } }),
    )
    await store.selectConversation(55)
    await flushPromises()
    expect(store.actionMap[11]?.status).toBe('PROPOSED')
  };

  it('确认只提交 expectedRevision；网络 -1 后 GET 核对且不重放 POST；仍 PROPOSED → retryable；只有显式重试才再次 POST', async () => {
    await selectProposed()
    api.confirmAgentAction.mockRejectedValueOnce(new ApiError(-1, '网络异常'))
    api.getAgentAction.mockResolvedValueOnce(makeAction())
    await store.confirmAction(11)
    expect(api.confirmAgentAction).toHaveBeenCalledTimes(1)
    expect(api.confirmAgentAction).toHaveBeenLastCalledWith(11, 'rev-1')
    expect(api.getAgentAction).toHaveBeenCalledWith(11)
    expect(store.confirmPhaseByAction[11]).toBe('retryable')
    expect(store.actionMap[11].status).toBe('PROPOSED')

    // 等待一段时间后并没有自动第二次确认
    await flushPromises()
    expect(api.confirmAgentAction).toHaveBeenCalledTimes(1)

    api.confirmAgentAction.mockResolvedValueOnce(
      makeAction({ status: 'SUCCEEDED', result: { summary: '已完成', fields: [], objects: [], schedule: null } }),
    )
    api.getAgentConversation.mockResolvedValue(
      makeConversationDetail({
        actions: {
          list: [makeAction({ status: 'SUCCEEDED', result: { summary: '已完成', fields: [], objects: [], schedule: null } })],
          total: 1,
          page: 1,
          size: 20,
        },
      }),
    )
    await store.confirmAction(11)
    expect(api.confirmAgentAction).toHaveBeenCalledTimes(2)
    expect(api.confirmAgentAction).toHaveBeenLastCalledWith(11, 'rev-1')
    expect(store.actionMap[11].status).toBe('SUCCEEDED')
    expect(store.confirmPhaseByAction[11]).toBe('idle')
  })

  it('进行中守卫：submitting 阶段重复确认/取消都被拦截', async () => {
    await selectProposed()
    let resolveConfirm!: (v: AgentActionVO) => void
    api.confirmAgentAction.mockImplementation(() => new Promise((resolve) => (resolveConfirm = resolve)))
    const first = store.confirmAction(11)
    const second = store.confirmAction(11)
    expect(store.confirmPhaseByAction[11]).toBe('submitting')
    await store.cancelAction(11)
    expect(api.confirmAgentAction).toHaveBeenCalledTimes(1)
    expect(api.cancelAgentAction).not.toHaveBeenCalled()
    resolveConfirm(makeAction({ status: 'SUCCEEDED', result: { summary: '已完成', fields: [], objects: [], schedule: null } }))
    await Promise.all([first, second])
  })

  it('仅 42408 显示 retryable；42405 且错误 data 为终态时直接收敛不 GET，并用服务端终态覆盖', async () => {
    await selectProposed()
    api.confirmAgentAction.mockRejectedValueOnce(new ApiError(42408, '可重试'))
    await store.confirmAction(11)
    expect(store.confirmPhaseByAction[11]).toBe('retryable')
    expect(api.getAgentAction).not.toHaveBeenCalled()

    // 重置为新的 PROPOSED，模拟 42405 返回 STALE 动作
    store.actionMap = { 11: makeAction() }
    store.confirmPhaseByAction = {}
    api.confirmAgentAction.mockRejectedValueOnce(
      new ApiError(42405, '预览已失效', makeAction({ status: 'STALE' })),
    )
    await store.confirmAction(11)
    expect(store.actionMap[11].status).toBe('STALE')
    expect(store.confirmPhaseByAction[11]).toBe('idle')
    expect(api.getAgentAction).not.toHaveBeenCalled()
    expect(store.notice?.message).toBe('预览已失效')
  })

  it('42405 但 data 仍 PROPOSED → GET 最新动作；不自动 POST 第二次', async () => {
    await selectProposed()
    api.confirmAgentAction.mockRejectedValueOnce(new ApiError(42405, '预览已失效', makeAction()))
    api.getAgentAction.mockResolvedValueOnce(makeAction({ status: 'EXPIRED' }))
    await store.confirmAction(11)
    expect(api.confirmAgentAction).toHaveBeenCalledTimes(1)
    expect(api.getAgentAction).toHaveBeenCalledWith(11)
    expect(store.actionMap[11].status).toBe('EXPIRED')
    expect(store.confirmPhaseByAction[11]).toBe('idle')
  })

  it('PROPOSED 动作不会覆盖已终态动作；GET 核对返回终态时收敛', async () => {
    await selectProposed()
    api.confirmAgentAction.mockRejectedValueOnce(new ApiError(42407, '状态不允许', makeAction()))
    api.getAgentAction.mockResolvedValueOnce(
      makeAction({ status: 'SUCCEEDED', result: { summary: '已完成', fields: [], objects: [], schedule: null } }),
    )
    await store.confirmAction(11)
    expect(store.actionMap[11].status).toBe('SUCCEEDED')
    expect(store.confirmPhaseByAction[11]).toBe('idle')
  })
})
