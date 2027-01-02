import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  getAgentStatus,
  listAgentConversations,
  getAgentConversation,
  createAgentRun,
  cancelAgentRun,
  getAgentRun,
  getAgentAction,
  confirmAgentAction,
  cancelAgentAction,
  streamAgentRunEvents,
} from '@/api/agent'
import { ApiError } from '@/api/error'
import { useAuthStore } from './auth'
import { useAgentContextStore } from './agentContext'
import type {
  ActionRequestPhase,
  ActionStatus,
  AgentActionVO,
  AgentArea,
  AgentConversationDetailVO,
  AgentConversationSummaryVO,
  AgentConversationVO,
  AgentMessageVO,
  AgentRunCreateRequest,
  AgentRunDetailVO,
  AgentRunStatus,
  AgentRunVO,
  AgentSseEnvelope,
  AgentStatusVO,
  AgentToolProgress,
} from '@/types/agent'
import { agentErrorCopy, agentTimeMs, newClientRequestId } from '@/utils/agent'

/**
 * 教师助手 store（design-detail §10.3 / §10.4）。
 * 运行态资源（fetch/SSE/timer/AbortController）只由本 store 持有，组件只向上传递意图。
 * 所有异步回调都检查区域 / 会话 / 运行代次，旧响应不会写回新会话。
 */

const BACKOFF_MS = [1000, 2000, 4000, 8000, 15000]
/** SSE 看门狗固定 45 秒（后端默认 15 秒心跳 × 3，§10.9 第 4 条） */
export const AGENT_SSE_WATCHDOG_MS = 45000
const ACTION_POLL_INITIAL_MS = 2000
const ACTION_POLL_MAX_MS = 4000
const RUN_POLL_INITIAL_MS = 2000
const RUN_POLL_MAX_MS = 5000
const MESSAGE_PAGE_SIZE = 30
const ACTION_PAGE_SIZE = 20

export const isTerminalActionStatus = (status: ActionStatus | string): boolean => {
  return status !== 'PROPOSED'
};

/** 校验服务端返回/错误 data 是否是完整的 AgentActionVO（只做形状校验，不改写字段） */
export const isAgentActionVO = (value: unknown): value is AgentActionVO => {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false
  const a = value as Record<string, unknown>
  return (
    typeof a.id === 'number' &&
    typeof a.runId === 'number' &&
    typeof a.conversationId === 'number' &&
    (a.mode === 'EXECUTABLE' || a.mode === 'GUIDED') &&
    typeof a.status === 'string' &&
    typeof a.revision === 'string' &&
    typeof a.kind === 'string' &&
    (a.preview === null || typeof a.preview === 'object') &&
    (a.result === null || typeof a.result === 'object')
  )
};

const isApiError = (err: unknown): err is ApiError => {
  return (
    err instanceof ApiError ||
    (!!err && typeof err === 'object' && (err as { name?: string }).name === 'ApiError' && typeof (err as { code?: unknown }).code === 'number')
  )
};

const errorName = (err: unknown): string => {
  return err && typeof err === 'object' && typeof (err as { name?: unknown }).name === 'string'
    ? (err as { name: string }).name
    : ''
};

export const useAgentStore = defineStore('agent', () => {
  /* ------------------------------ state ------------------------------ */

  const area = ref<AgentArea | null>(null)
  const opened = ref(false)
  const statusByArea = ref<Partial<Record<AgentArea, AgentStatusVO>>>({})
  const statusPhaseByArea = ref<Record<AgentArea, 'idle' | 'loading' | 'ready' | 'error'>>({
    admin: 'idle',
    workbench: 'idle',
  })

  const conversationList = ref<AgentConversationSummaryVO[]>([])
  const conversationTotal = ref(0)
  const conversationListPage = ref(1)
  const currentConversationId = ref<number | null>(null)
  const conversation = ref<AgentConversationVO | null>(null)
  const messages = ref<AgentMessageVO[]>([])
  const messageTotal = ref(0)
  const messagePage = ref(1)
  const messageOlderLoading = ref(false)

  const actionMap = ref<Record<number, AgentActionVO>>({})
  const actionTotal = ref(0)
  const actionPage = ref(1)
  const runMap = ref<Record<number, AgentRunVO>>({})
  const activeRunId = ref<number | null>(null)
  const activeRun = ref<AgentRunVO | null>(null)
  const runTransport = ref<'off' | 'sse' | 'polling'>('off')
  const runSeqByRunId = ref<Record<number, number>>({})
  const runPendingByRunId = ref<Record<number, Record<number, AgentSseEnvelope>>>({})
  const toolProgress = ref<Record<number, AgentToolProgress>>({})
  /** 流式回答的临时文本（不进入 messages，message.completed 定稿后清除） */
  const streamingText = ref('')
  const streamingRunId = ref<number | null>(null)

  const confirmPhaseByAction = ref<Record<number, ActionRequestPhase>>({})
  const cancelPhaseByAction = ref<Record<number, ActionRequestPhase>>({})
  const sendPhase = ref<'idle' | 'submitting' | 'uncertain'>('idle')
  const pendingSend = ref<{ request: AgentRunCreateRequest; text: string } | null>(null)
  const inputError = ref<string | null>(null)
  const notice = ref<{ kind: 'info' | 'warning' | 'error'; message: string } | null>(null)
  const cancelRunPending = ref(false)
  /** 动作详情 GET 失败的 actionId → 错误文案（卡片尚未拿到完整 VO，不提供确认） */
  const actionLoadFailures = ref<Record<number, string>>({})

  const statusUsable = computed(() => {
    const a = area.value
    if (!a) return false
    const s = statusByArea.value[a]
    return !!(s && s.enabled && s.modelConfigured)
  })
  const currentStatus = computed(() => (area.value ? statusByArea.value[area.value] ?? null : null))
  const maxMessageChars = computed(() => currentStatus.value?.limits.maxMessageChars ?? 4000)

  /* ------------------------------ 运行态资源（非响应式） ------------------------------ */

  let boundTeacherId = 0
  let conversationSeq = 0
  let statusReqSeq = 0
  let runGeneration = 0
  let reconnectAttempts = 0
  let sseController: AbortController | null = null
  let sseWatchdog: ReturnType<typeof setTimeout> | null = null
  let sseReconnectTimer: ReturnType<typeof setTimeout> | null = null
  let sseAbortReason: 'gap' | 'watchdog' | null = null
  let runPollTimer: ReturnType<typeof setTimeout> | null = null
  let runPollDelay = RUN_POLL_INITIAL_MS
  const actionPollTimers = new Map<number, ReturnType<typeof setTimeout>>()
  const actionPollDelays = new Map<number, number>()

  /* ------------------------------ 小工具 ------------------------------ */

  const setNotice = (kind: 'info' | 'warning' | 'error', message: string): void => {
    notice.value = { kind, message }
  };

  const clearNotice = (): void => {
    notice.value = null
  };

  const clearWatchdog = (): void => {
    if (sseWatchdog !== null) {
      clearTimeout(sseWatchdog)
      sseWatchdog = null
    }
  };

  const clearSseReconnect = (): void => {
    if (sseReconnectTimer !== null) {
      clearTimeout(sseReconnectTimer)
      sseReconnectTimer = null
    }
  };

  const clearRunPollTimer = (): void => {
    if (runPollTimer !== null) {
      clearTimeout(runPollTimer)
      runPollTimer = null
    }
  };

  const abortSseController = (): void => {
    if (sseController) {
      try {
        sseController.abort()
      } catch {
        // ignore
      }
      sseController = null
    }
  };

  /** 仅停止本地运行订阅/轮询（绝不调用服务端 cancel） */
  const stopRunTransport = (): void => {
    runGeneration++
    clearWatchdog()
    clearSseReconnect()
    clearRunPollTimer()
    sseAbortReason = null
    abortSseController()
    runTransport.value = 'off'
  };

  const stopActionPolling = (actionId: number): void => {
    const timer = actionPollTimers.get(actionId)
    if (timer !== undefined) {
      clearTimeout(timer)
      actionPollTimers.delete(actionId)
    }
    actionPollDelays.delete(actionId)
  };

  const stopAllActionPolling = (): void => {
    for (const timer of actionPollTimers.values()) clearTimeout(timer)
    actionPollTimers.clear()
    actionPollDelays.clear()
  };

  /** 只 abort 客户端 fetch/timer，不调用任何服务端取消接口 */
  const stopAllRuntime = (): void => {
    stopRunTransport()
    stopAllActionPolling()
    cancelRunPending.value = false
  };

  const clearStreaming = (): void => {
    streamingText.value = ''
    streamingRunId.value = null
  };

  const resetConversationDisplay = (): void => {
    clearStreaming()
    conversation.value = null
    currentConversationId.value = null
    messages.value = []
    messageTotal.value = 0
    messagePage.value = 1
    messageOlderLoading.value = false
    actionMap.value = {}
    actionTotal.value = 0
    actionPage.value = 1
    runMap.value = {}
    activeRunId.value = null
    activeRun.value = null
    runTransport.value = 'off'
    toolProgress.value = {}
    confirmPhaseByAction.value = {}
    cancelPhaseByAction.value = {}
    actionLoadFailures.value = {}
  };

  const resetForArea = (): void => {
    conversationList.value = []
    conversationTotal.value = 0
    conversationListPage.value = 1
    resetConversationDisplay()
    pendingSend.value = null
    sendPhase.value = 'idle'
    inputError.value = null
    notice.value = null
  };

  const markAreaDisabled = (a: AgentArea): void => {
    const existing = statusByArea.value[a]
    statusByArea.value = {
      ...statusByArea.value,
      [a]: existing
        ? { ...existing, enabled: false, modelConfigured: false, disabledReason: 'DISABLED_BY_CONFIG' }
        : {
            enabled: false,
            modelConfigured: false,
            disabledReason: 'DISABLED_BY_CONFIG',
            area: a,
            areaLabel: a === 'admin' ? '管理后台' : '工作台',
            tools: [],
            limits: { actionTtlSeconds: 600, maxMessageChars: 4000, retentionDays: 30 },
          },
    }
  };

  /* ------------------------------ 数据 upsert ------------------------------ */

  const upsertMessage = (message: AgentMessageVO): void => {
    const index = messages.value.findIndex((m) => m.id === message.id)
    const next = [...messages.value]
    if (index >= 0) next[index] = message
    else next.push(message)
    next.sort((x, y) => x.id - y.id)
    messages.value = next
  };

  /** 终态动作不可被迟到的 PROPOSED 旧响应回退 */
  const upsertAction = (action: AgentActionVO): void => {
    const existing = actionMap.value[action.id]
    if (existing && isTerminalActionStatus(existing.status) && action.status === 'PROPOSED') return
    actionMap.value = { ...actionMap.value, [action.id]: action }
    if (actionLoadFailures.value[action.id] !== undefined) {
      const next = { ...actionLoadFailures.value }
      delete next[action.id]
      actionLoadFailures.value = next
    }
  };

  const applyRunDetail = (detail: AgentRunDetailVO): void => {
    runMap.value = { ...runMap.value, [detail.run.id]: detail.run }
    if (activeRunId.value === detail.run.id) activeRun.value = detail.run
    if (detail.assistantMessage) upsertMessage(detail.assistantMessage)
    for (const action of detail.actions ?? []) upsertAction(action)
  };

  /* ------------------------------ 状态 / 区域 ------------------------------ */

  const loadStatus = async (targetArea?: AgentArea): Promise<void> => {
    const a = targetArea ?? area.value
    if (!a) return
    const my = ++statusReqSeq
    statusPhaseByArea.value = { ...statusPhaseByArea.value, [a]: 'loading' }
    try {
      const status = await getAgentStatus(a)
      if (my !== statusReqSeq || area.value !== a) return
      statusByArea.value = { ...statusByArea.value, [a]: status }
      statusPhaseByArea.value = { ...statusPhaseByArea.value, [a]: 'ready' }
    } catch (err) {
      if (my !== statusReqSeq || area.value !== a) return
      statusPhaseByArea.value = { ...statusPhaseByArea.value, [a]: 'error' }
      if (isApiError(err)) {
        if (err.code === 42401) markAreaDisabled(a)
        else if (err.code === 40101) stopAllRuntime()
      }
    }
  };

  const enterArea = (next: AgentArea): void => {
    const auth = useAuthStore()
    const teacherId = auth.teacher?.id ?? 0
    if (area.value !== next || boundTeacherId !== teacherId) {
      stopAllRuntime()
      resetForArea()
      area.value = next
      boundTeacherId = teacherId
      opened.value = false
      useAgentContextStore().clearAll()
    }
    void loadStatus(next)
  };

  const leaveArea = (left: AgentArea): void => {
    if (area.value !== left) return
    stopAllRuntime()
    const ctx = useAgentContextStore()
    ctx.clearAll()
    resetForArea()
    area.value = null
    opened.value = false
  };

  const openDrawer = (): void => {
    // 每次打开都进入新对话；只解除本地显示/订阅，不取消任何服务端 run/action
    startNewConversation()
    opened.value = true
    const a = area.value
    if (!a) return
    void ensureOpened(a)
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function ensureOpened(a: AgentArea): Promise<void> {
    if (statusPhaseByArea.value[a] !== 'ready' || !statusByArea.value[a]) {
      await loadStatus(a)
    }
    if (area.value !== a) return
    if (!statusUsable.value) return
    if (conversationList.value.length === 0 && conversationTotal.value === 0) {
      await loadConversationList(1)
    }
  }

  const closeDrawer = (): void => {
    // 关闭抽屉只隐藏：绝不取消 run/action
    opened.value = false
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function loadConversationList(page = 1): Promise<void> {
    const a = area.value
    if (!a) return
    try {
      const res = await listAgentConversations({ area: a, page, size: 20 })
      if (area.value !== a) return
      conversationList.value = Array.isArray(res?.list) ? res.list : []
      conversationTotal.value = typeof res?.total === 'number' ? res.total : conversationList.value.length
      conversationListPage.value = page
    } catch (err) {
      if (area.value !== a) return
      if (isApiError(err) && err.code === 40101) stopAllRuntime()
    }
  }

  /* ------------------------------ 会话恢复 ------------------------------ */

  const selectConversation = async (id: number): Promise<void> => {
    const a = area.value
    if (!a) return
    const my = ++conversationSeq
    stopRunTransport()
    stopAllActionPolling()
    resetConversationDisplay()
    currentConversationId.value = id
    try {
      const detail = await getAgentConversation(id)
      if (my !== conversationSeq || area.value !== a || currentConversationId.value !== id) return
      applyConversationDetail(detail, true)
      const runs = detail.runs ?? []
      const running = runs.find((r) => r.status === 'RUNNING')
      if (running) {
        void attachRun(running.id, 'RUNNING')
      } else {
        const latest = runs[0]
        if (latest) {
          activeRunId.value = latest.id
          activeRun.value = latest
          if (latest.status === 'WAITING_CONFIRMATION') void hydrateWaitingRun(latest.id)
        }
      }
      startActionPollingForProposed()
    } catch (err) {
      if (my !== conversationSeq || area.value !== a) return
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      if (isApiError(err) && err.code === 40401) {
        resetConversationDisplay()
        setNotice('warning', agentErrorCopy(40401))
        return
      }
      if (isApiError(err) && err.code === 42413) {
        resetConversationDisplay()
        setNotice('warning', agentErrorCopy(42413))
        void loadConversationList(1)
        return
      }
      setNotice('warning', agentErrorCopy(isApiError(err) ? err.code : null, isApiError(err) ? err.message : null))
    }
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function applyConversationDetail(detail: AgentConversationDetailVO, firstPage: boolean): void {
    conversation.value = detail.conversation
    const list = [...(detail.messages?.list ?? [])].sort((x, y) => x.id - y.id)
    if (firstPage) {
      messages.value = list
      messagePage.value = 1
    } else {
      for (const m of list) upsertMessage(m)
    }
    messageTotal.value = detail.messages?.total ?? messages.value.length
    for (const action of detail.actions?.list ?? []) upsertAction(action)
    actionTotal.value = detail.actions?.total ?? Object.keys(actionMap.value).length
    if (firstPage) actionPage.value = 1
    for (const run of detail.runs ?? []) runMap.value = { ...runMap.value, [run.id]: run }
  }

  const loadOlderMessages = async (): Promise<void> => {
    const a = area.value
    const id = currentConversationId.value
    if (!a || id === null || messageOlderLoading.value) return
    if (messagePage.value * MESSAGE_PAGE_SIZE >= messageTotal.value) return
    const my = conversationSeq
    messageOlderLoading.value = true
    try {
      const detail = await getAgentConversation(id, {
        messagePage: messagePage.value + 1,
        messageSize: MESSAGE_PAGE_SIZE,
        actionPage: 1,
        actionSize: ACTION_PAGE_SIZE,
      })
      if (my !== conversationSeq || currentConversationId.value !== id || area.value !== a) return
      for (const m of detail.messages?.list ?? []) upsertMessage(m)
      messageTotal.value = detail.messages?.total ?? messageTotal.value
      messagePage.value += 1
    } catch (err) {
      if (my !== conversationSeq || currentConversationId.value !== id) return
      if (isApiError(err) && err.code === 40101) stopAllRuntime()
      else if (isApiError(err) && err.code === 40401) dropCurrentConversation()
    } finally {
      if (my === conversationSeq) messageOlderLoading.value = false
    }
  };

  const loadMoreActions = async (): Promise<void> => {
    const a = area.value
    const id = currentConversationId.value
    if (!a || id === null) return
    if (actionPage.value * ACTION_PAGE_SIZE >= actionTotal.value) return
    const my = conversationSeq
    try {
      const detail = await getAgentConversation(id, {
        messagePage: 1,
        messageSize: MESSAGE_PAGE_SIZE,
        actionPage: actionPage.value + 1,
        actionSize: ACTION_PAGE_SIZE,
      })
      if (my !== conversationSeq || currentConversationId.value !== id || area.value !== a) return
      for (const action of detail.actions?.list ?? []) upsertAction(action)
      actionTotal.value = detail.actions?.total ?? actionTotal.value
      actionPage.value += 1
      startActionPollingForProposed()
    } catch (err) {
      if (isApiError(err) && err.code === 40101) stopAllRuntime()
    }
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function dropCurrentConversation(): void {
    stopRunTransport()
    stopAllActionPolling()
    conversationSeq++
    resetConversationDisplay()
  }

  /** 对当前会话重新 GET 详情（首页消息/动作），按 id upsert；不清 confirmPhase */
  const refreshCurrentConversation = async (): Promise<void> => {
    const a = area.value
    const id = currentConversationId.value
    if (!a || id === null) return
    const my = conversationSeq
    try {
      const detail = await getAgentConversation(id)
      if (my !== conversationSeq || currentConversationId.value !== id || area.value !== a) return
      applyConversationDetail(detail, false)
      startActionPollingForProposed()
    } catch (err) {
      if (my !== conversationSeq || currentConversationId.value !== id) return
      if (isApiError(err) && err.code === 40101) stopAllRuntime()
      else if (isApiError(err) && err.code === 40401) {
        dropCurrentConversation()
        setNotice('warning', agentErrorCopy(40401))
      }
    }
  };

  /* ------------------------------ 发送 ------------------------------ */

  const sendMessage = async (text: string): Promise<boolean> => {
    clearStreaming()
    const a = area.value
    if (!a || !statusUsable.value) return false
    const message = text.trim()
    if (!message) {
      inputError.value = '请输入要查询或办理的内容'
      return false
    }
    if (message.length > maxMessageChars.value) {
      inputError.value = `消息不能超过 ${maxMessageChars.value} 个字符`
      return false
    }
    if (sendPhase.value !== 'idle') return false
    if (activeRun.value?.status === 'RUNNING') return false
    inputError.value = null
    clearNotice()
    const context = useAgentContextStore().snapshot(a)
    const request: AgentRunCreateRequest = {
      conversationId: currentConversationId.value,
      area: a,
      message,
      context: context && Object.keys(context).length > 0 ? context : null,
      clientRequestId: newClientRequestId(),
    }
    pendingSend.value = { request, text: message }
    sendPhase.value = 'submitting'
    return await postPendingSend()
  };

  /** 同快照重试：原样复用 pendingSend.request（含原 clientRequestId 与原 context 快照） */
  const retryPendingSend = async (): Promise<boolean> => {
    if (!pendingSend.value || sendPhase.value !== 'uncertain') return false
    sendPhase.value = 'submitting'
    inputError.value = null
    return await postPendingSend()
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function postPendingSend(): Promise<boolean> {
    const pending = pendingSend.value
    const a = area.value
    if (!pending || !a) return false
    try {
      const created = await createAgentRun(pending.request)
      if (area.value !== a) return false
      pendingSend.value = null
      sendPhase.value = 'idle'
      inputError.value = null
      clearNotice()
      await selectConversation(created.conversationId)
      if (area.value !== a) return true
      // selectConversation 已对同一 RUNNING run 启动 attachRun（activeRunId 同步赋值），避免重复订阅
      if (created.runId && activeRunId.value !== created.runId) {
        await attachRun(created.runId, created.status)
      }
      return true
    } catch (err) {
      if (area.value !== a) return false
      if (isApiError(err) && err.code === -1) {
        // 结果未知：保留同一请求快照待核对重试，不禁用为明确失败
        sendPhase.value = 'uncertain'
        setNotice('warning', '发送结果未知，请用同一请求重试发送')
        return false
      }
      pendingSend.value = null
      sendPhase.value = 'idle'
      const code = isApiError(err) ? err.code : null
      const message = isApiError(err) ? err.message : ''
      if (code === 40101) {
        stopAllRuntime()
        return false
      }
      if (code === 42401) {
        markAreaDisabled(a)
        inputError.value = agentErrorCopy(code, message)
        return false
      }
      if (code === 42413) {
        dropCurrentConversation()
        void loadConversationList(1)
        setNotice('warning', agentErrorCopy(code, message))
        return false
      }
      if (code === 40001 || code === 40002) {
        inputError.value = agentErrorCopy(code, message)
        return false
      }
      if (code === 42412) {
        setNotice('warning', agentErrorCopy(code, message))
        return false
      }
      setNotice(code === 42402 || code === 42403 || code === 42404 ? 'warning' : 'error', agentErrorCopy(code, message))
      return false
    }
  }

  /** 新会话：只解除当前会话显示/订阅，不取消任何服务端 run 或动作 */
  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function startNewConversation(): void {
    conversationSeq++
    stopRunTransport()
    stopAllActionPolling()
    resetConversationDisplay()
    pendingSend.value = null
    sendPhase.value = 'idle'
    inputError.value = null
    notice.value = null
  }

  /* ------------------------------ run：详情 / SSE / 轮询 ------------------------------ */

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function attachRun(runId: number, knownStatus?: AgentRunStatus): Promise<void> {
    stopRunTransport()
    if (activeRunId.value !== runId) clearStreaming()
    const gen = ++runGeneration
    activeRunId.value = runId
    const known = runMap.value[runId]
    if (known && activeRun.value?.id !== runId) activeRun.value = known
    let detail: AgentRunDetailVO | null = null
    try {
      detail = await getAgentRun(runId)
    } catch (err) {
      if (gen !== runGeneration || activeRunId.value !== runId) return
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      if (isApiError(err) && err.code === 40401) {
        dropCurrentConversation()
        setNotice('warning', agentErrorCopy(40401))
        return
      }
      // 网络失败：若已知状态为 RUNNING 仍尝试 SSE 恢复
    }
    if (gen !== runGeneration || activeRunId.value !== runId) return
    if (detail) {
      applyRunDetail(detail)
      activeRunId.value = runId
      activeRun.value = detail.run
    }
    const status = detail?.run.status ?? activeRun.value?.status ?? knownStatus
    if (status === 'RUNNING') {
      runTransport.value = 'sse'
      reconnectAttempts = 0
      sseAbortReason = null
      void openSse(runId, gen)
    } else if (status === 'WAITING_CONFIRMATION') {
      if (!detail) void hydrateWaitingRun(runId)
      startActionPollingForProposed()
    } else if (status) {
      void refreshCurrentConversation()
    }
    startActionPollingForProposed()
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function hydrateWaitingRun(runId: number): Promise<void> {
    try {
      const detail = await getAgentRun(runId)
      if (activeRunId.value !== runId) return
      applyRunDetail(detail)
      startActionPollingForProposed()
    } catch (err) {
      if (isApiError(err) && err.code === 40401) {
        dropCurrentConversation()
        setNotice('warning', agentErrorCopy(40401))
      } else if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
      }
    }
  }

  const armWatchdog = (runId: number, gen: number, ctrl: AbortController): void => {
    clearWatchdog()
    sseWatchdog = setTimeout(() => {
      sseWatchdog = null
      if (gen !== runGeneration || activeRunId.value !== runId || sseController !== ctrl) return
      if (runTransport.value !== 'sse') return
      sseAbortReason = 'watchdog'
      ctrl.abort()
    }, AGENT_SSE_WATCHDOG_MS)
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function openSse(runId: number, gen: number): Promise<void> {
    if (gen !== runGeneration || activeRunId.value !== runId || runTransport.value !== 'sse') return
    clearSseReconnect()
    clearWatchdog()
    const ctrl = new AbortController()
    sseController = ctrl
    sseAbortReason = null
    armWatchdog(runId, gen, ctrl)
    try {
      await streamAgentRunEvents(runId, {
        lastEventId: runSeqByRunId.value[runId] ?? 0,
        signal: ctrl.signal,
        onBytes: () => {
          if (gen !== runGeneration || sseController !== ctrl) return
          reconnectAttempts = 0
          armWatchdog(runId, gen, ctrl)
        },
        onEvent: async (env) => {
          if (gen !== runGeneration || sseController !== ctrl || ctrl.signal.aborted) return
          const applied = applyAgentEvent(env)
          if (applied === 'gap') {
            sseAbortReason = 'gap'
            ctrl.abort()
          }
        },
      })
      if (gen !== runGeneration || sseController !== ctrl) return
      if (runTransport.value === 'sse') scheduleReconnect(runId, gen, false)
    } catch (err) {
      if (gen !== runGeneration || sseController !== ctrl) return
      const aborted = ctrl.signal.aborted
      if (aborted) {
        if (runTransport.value === 'sse' && (sseAbortReason === 'gap' || sseAbortReason === 'watchdog')) {
          scheduleReconnect(runId, gen, sseAbortReason === 'gap')
        }
        return
      }
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      const name = errorName(err)
      if (name === 'AgentStreamProtocolError') {
        startRunPolling(runId, gen)
        return
      }
      if (name === 'AgentSseUnavailableError') {
        const network = (err as { network?: boolean }).network === true
        const status = (err as { status?: number }).status ?? 0
        if (network || status >= 500) {
          scheduleReconnect(runId, gen, false)
        } else {
          startRunPolling(runId, gen)
        }
        return
      }
      scheduleReconnect(runId, gen, false)
    }
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function scheduleReconnect(runId: number, gen: number, immediate: boolean): void {
    if (gen !== runGeneration || activeRunId.value !== runId || runTransport.value !== 'sse') return
    clearSseReconnect()
    const attempt = reconnectAttempts
    reconnectAttempts++
    if (attempt >= BACKOFF_MS.length) {
      startRunPolling(runId, gen)
      return
    }
    const delay = immediate ? 0 : BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)]
    sseReconnectTimer = setTimeout(() => {
      sseReconnectTimer = null
      if (gen !== runGeneration || activeRunId.value !== runId || runTransport.value !== 'sse') return
      void openSse(runId, gen)
    }, delay)
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function startRunPolling(runId: number, gen: number): void {
    if (gen !== runGeneration || activeRunId.value !== runId) return
    clearWatchdog()
    clearSseReconnect()
    abortSseController()
    clearRunPollTimer()
    runTransport.value = 'polling'
    runPollDelay = RUN_POLL_INITIAL_MS
    void pollRunOnce(runId, gen)
  }

  const scheduleRunPoll = (runId: number, gen: number, delay: number): void => {
    clearRunPollTimer()
    runPollTimer = setTimeout(() => {
      runPollTimer = null
      void pollRunOnce(runId, gen)
    }, delay)
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function pollRunOnce(runId: number, gen: number): Promise<void> {
    if (gen !== runGeneration || activeRunId.value !== runId || runTransport.value !== 'polling') return
    const a = area.value
    const conv = currentConversationId.value
    try {
      const detail = await getAgentRun(runId)
      if (gen !== runGeneration || activeRunId.value !== runId || area.value !== a || currentConversationId.value !== conv) return
      applyRunDetail(detail)
      const status = detail.run.status
      if (status === 'RUNNING') {
        runPollDelay = Math.min(runPollDelay * 2, RUN_POLL_MAX_MS)
        scheduleRunPoll(runId, gen, runPollDelay)
        return
      }
      stopRunTransport()
      if (status === 'FAILED') {
        setNotice('error', agentErrorCopy(detail.run.errorCode, detail.run.errorMessage))
      }
      if (status === 'WAITING_CONFIRMATION') {
        startActionPollingForProposed()
        return
      }
      void refreshCurrentConversation()
      startActionPollingForProposed()
    } catch (err) {
      if (gen !== runGeneration || activeRunId.value !== runId) return
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      if (isApiError(err) && err.code === 40401) {
        dropCurrentConversation()
        setNotice('warning', agentErrorCopy(40401))
        return
      }
      runPollDelay = Math.min(runPollDelay * 2, RUN_POLL_MAX_MS)
      scheduleRunPoll(runId, gen, runPollDelay)
    }
  }

  /* ------------------------------ 事件应用 ------------------------------ */

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function applyAgentEvent(env: AgentSseEnvelope): 'applied' | 'duplicate' | 'gap' | 'ignored' | 'invalid' {
    if (!area.value || env.runId !== activeRunId.value) return 'ignored'
    if (!env || typeof env.seq !== 'number' || typeof env.type !== 'string' || typeof env.runId !== 'number') return 'invalid'
    const last = runSeqByRunId.value[env.runId] ?? 0
    if (env.seq <= last) return 'duplicate'
    if (env.seq > last + 1) {
      runPendingByRunId.value = {
        ...runPendingByRunId.value,
        [env.runId]: { ...(runPendingByRunId.value[env.runId] ?? {}), [env.seq]: env },
      }
      return 'gap'
    }
    applyEventPayload(env)
    setRunSeq(env.runId, env.seq)
    // 继续消费此前缓冲的连续后续事件
    let cursor = env.seq
    for (;;) {
      const pending = runPendingByRunId.value[env.runId] ?? {}
      const next = pending[cursor + 1]
      if (!next) break
      const rest = { ...pending }
      delete rest[cursor + 1]
      runPendingByRunId.value = { ...runPendingByRunId.value, [env.runId]: rest }
      applyEventPayload(next)
      cursor = next.seq
      setRunSeq(env.runId, cursor)
    }
    return 'applied'
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function setRunSeq(runId: number, seq: number): void {
    runSeqByRunId.value = { ...runSeqByRunId.value, [runId]: seq }
  }

  const patchActiveRun = (patch: Partial<AgentRunVO>): void => {
    if (activeRunId.value === null) return
    const current = activeRun.value
    if (!current) return
    activeRun.value = { ...current, ...patch }
    runMap.value = { ...runMap.value, [current.id]: activeRun.value }
  };

  const applyToolStarted = (p: Record<string, unknown>): void => {
    const id = Number(p.toolCallId)
    toolProgress.value = {
      ...toolProgress.value,
      [id]: {
        toolCallId: id,
        toolName: String(p.toolName),
        status: 'RUNNING',
        toolGroup: String(p.toolGroup),
        toolType: String(p.toolType),
        step: Number(p.step),
      },
    }
  };

  const applyToolCompleted = (p: Record<string, unknown>): void => {
    const id = Number(p.toolCallId)
    const prev = toolProgress.value[id]
    toolProgress.value = {
      ...toolProgress.value,
      [id]: {
        toolCallId: id,
        toolName: String(p.toolName),
        status: p.status === 'FAILED' ? 'FAILED' : 'SUCCEEDED',
        durationMs: Number(p.durationMs),
        errorCode: (p.errorCode as string | null) ?? null,
        toolGroup: prev?.toolGroup,
        toolType: prev?.toolType,
        step: prev?.step,
      },
    }
  };

  const applyMessageCompleted = (env: AgentSseEnvelope): void => {
    clearStreaming()
    const p = env.payload
    const id = Number(p.messageId)
    const existed = messages.value.some((m) => m.id === id)
    upsertMessage({
      id,
      conversationId: currentConversationId.value ?? 0,
      runId: env.runId,
      role: 'ASSISTANT',
      content: String(p.content ?? ''),
      meta: (p.meta as Record<string, unknown> | null) ?? null,
      actionId: null,
      createdAt: String(p.createdAt ?? env.createdAt),
    })
    if (!existed) messageTotal.value += 1
  };

  const applyRunWaiting = (env: AgentSseEnvelope): void => {
    clearStreaming()
    patchActiveRun({ status: 'WAITING_CONFIRMATION', finishedAt: String(env.payload.finishedAt) })
    stopRunTransport()
    void hydrateWaitingRun(env.runId)
    void loadAction(Number(env.payload.actionId))
    startActionPollingForProposed()
  };

  const applyRunCompleted = (env: AgentSseEnvelope): void => {
    clearStreaming()
    const p = env.payload
    patchActiveRun({
      status: 'COMPLETED',
      finishedAt: String(p.finishedAt),
      finalMessageId: (p.finalMessageId as number | null) ?? null,
      usage: (p.usage as AgentRunVO['usage']) ?? activeRun.value?.usage,
    })
    const actionId = p.actionId as number | null
    stopRunTransport()
    if (typeof actionId === 'number') void loadAction(actionId)
    void refreshCurrentConversation()
    startActionPollingForProposed()
  };

  const applyRunFailed = (env: AgentSseEnvelope): void => {
    clearStreaming()
    const p = env.payload
    patchActiveRun({
      status: 'FAILED',
      finishedAt: String(p.finishedAt),
      errorCode: String(p.errorCode),
      errorMessage: String(p.message ?? ''),
    })
    setNotice('error', agentErrorCopy(String(p.errorCode), typeof p.message === 'string' ? p.message : null))
    stopRunTransport()
    void refreshCurrentConversation()
  };

  const applyRunCancelled = (env: AgentSseEnvelope): void => {
    clearStreaming()
    patchActiveRun({ status: 'CANCELLED', finishedAt: String(env.payload.finishedAt) })
    stopRunTransport()
    void refreshCurrentConversation()
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function applyEventPayload(env: AgentSseEnvelope): void {
    const p = env.payload
    switch (env.type) {
      case 'run.started': {
        if (activeRunId.value !== env.runId) break
        toolProgress.value = {}
        patchActiveRun({ status: 'RUNNING', startedAt: String(p.startedAt) })
        break
      }
      case 'tool.started':
        applyToolStarted(p)
        break
      case 'tool.completed':
        applyToolCompleted(p)
        break
      case 'message.delta': {
        if (activeRunId.value !== env.runId) break
        const chunk = typeof p.delta === 'string' ? p.delta : ''
        if (!chunk) break
        if (streamingRunId.value !== env.runId) {
          streamingRunId.value = env.runId
          streamingText.value = ''
        }
        streamingText.value += chunk
        break
      }
      case 'message.completed':
        applyMessageCompleted(env)
        break
      case 'action.proposed':
      case 'guided.proposed':
        void loadAction(Number(p.actionId))
        break
      case 'run.waiting_confirmation':
        applyRunWaiting(env)
        break
      case 'run.completed':
        applyRunCompleted(env)
        break
      case 'run.failed':
        applyRunFailed(env)
        break
      case 'run.cancelled':
        applyRunCancelled(env)
        break
      default:
        // 未知事件仅按连续 seq 消费并推进序号，不改可见状态
        break
    }
  }

  /* ------------------------------ 动作详情 / 轮询 ------------------------------ */

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function loadAction(actionId: number): Promise<void> {
    const a = area.value
    try {
      const action = await getAgentAction(actionId)
      if (area.value !== a) return
      if (currentConversationId.value !== null && action.conversationId !== currentConversationId.value) return
      upsertAction(action)
      if (action.mode === 'EXECUTABLE' && action.status === 'PROPOSED') startActionPolling(action.id)
      else if (isTerminalActionStatus(action.status)) void refreshCurrentConversation()
    } catch (err) {
      if (area.value !== a) return
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      actionLoadFailures.value = {
        ...actionLoadFailures.value,
        [actionId]: agentErrorCopy(isApiError(err) ? err.code : null, isApiError(err) ? err.message : null),
      }
    }
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function startActionPollingForProposed(): void {
    for (const action of Object.values(actionMap.value)) {
      if (action.mode === 'EXECUTABLE' && action.status === 'PROPOSED') startActionPolling(action.id)
    }
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function startActionPolling(actionId: number, options?: { immediate?: boolean }): void {
    const action = actionMap.value[actionId]
    if (!action || action.mode !== 'EXECUTABLE' || action.status !== 'PROPOSED') return
    if (actionPollTimers.has(actionId)) return
    scheduleActionPoll(actionId, options?.immediate ? 0 : ACTION_POLL_INITIAL_MS)
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function scheduleActionPoll(actionId: number, delay: number): void {
    if (actionPollTimers.has(actionId)) return
    const timer = setTimeout(() => {
      actionPollTimers.delete(actionId)
      void pollActionOnce(actionId)
    }, delay)
    actionPollTimers.set(actionId, timer)
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function pollActionOnce(actionId: number): Promise<void> {
    const action = actionMap.value[actionId]
    if (!action || action.mode !== 'EXECUTABLE' || action.status !== 'PROPOSED') return
    const a = area.value
    const conv = currentConversationId.value
    try {
      const latest = await getAgentAction(actionId)
      if (area.value !== a || currentConversationId.value !== conv) return
      if (latest.conversationId !== conv) return
      upsertAction(latest)
      if (latest.status !== 'PROPOSED') {
        stopActionPolling(actionId)
        settlePhases(actionId)
        // 终态：刷新会话取真实 ACTION_RESULT，不改写 run
        void refreshCurrentConversation()
      } else {
        // GET 明确返回仍 PROPOSED：不确定的确认/取消才允许出现“重试同一动作”
        if (confirmPhaseByAction.value[actionId] === 'uncertain') setPhase(confirmPhaseByAction, actionId, 'retryable')
        if (cancelPhaseByAction.value[actionId] === 'uncertain') setPhase(cancelPhaseByAction, actionId, 'retryable')
        const delay = Math.min((actionPollDelays.get(actionId) ?? ACTION_POLL_INITIAL_MS) * 2, ACTION_POLL_MAX_MS)
        actionPollDelays.set(actionId, delay)
        scheduleActionPoll(actionId, delay)
      }
    } catch (err) {
      if (area.value !== a || currentConversationId.value !== conv) return
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      if (isApiError(err) && err.code === 40401) {
        stopActionPolling(actionId)
        return
      }
      // 网络失败：不推断终态，保留轮询按退避重试
      const delay = Math.min((actionPollDelays.get(actionId) ?? ACTION_POLL_INITIAL_MS) * 2, ACTION_POLL_MAX_MS)
      actionPollDelays.set(actionId, delay)
      scheduleActionPoll(actionId, delay)
    }
  }

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function setPhase(
    target: typeof confirmPhaseByAction,
    actionId: number,
    phase: ActionRequestPhase,
  ): void {
    target.value = { ...target.value, [actionId]: phase }
  }

  /** 轮询发现终态：只收敛 uncertain/retryable 阶段，不清正在进行的 submitting */
  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function settlePhases(actionId: number): void {
    const cp = confirmPhaseByAction.value[actionId]
    if (cp === 'uncertain' || cp === 'retryable') setPhase(confirmPhaseByAction, actionId, 'idle')
    const xp = cancelPhaseByAction.value[actionId]
    if (xp === 'uncertain' || xp === 'retryable') setPhase(cancelPhaseByAction, actionId, 'idle')
  }

  /** 响应未知/明确错误后按 GET action 核对（不重放写请求） */
  const reconcileAction = async (actionId: number, kind: 'confirm' | 'cancel'): Promise<void> => {
    const a = area.value
    const conv = currentConversationId.value
    try {
      const latest = await getAgentAction(actionId)
      if (area.value !== a || currentConversationId.value !== conv) return
      if (!actionMap.value[actionId] || latest.conversationId !== conv) return
      upsertAction(latest)
      if (latest.status !== 'PROPOSED') {
        stopActionPolling(actionId)
        settlePhases(actionId)
        if (kind === 'confirm' && confirmPhaseByAction.value[actionId] === 'uncertain') {
          setPhase(confirmPhaseByAction, actionId, 'idle')
        }
        if (kind === 'cancel' && cancelPhaseByAction.value[actionId] === 'uncertain') {
          setPhase(cancelPhaseByAction, actionId, 'idle')
        }
        void refreshCurrentConversation()
      } else {
        if (kind === 'confirm' && confirmPhaseByAction.value[actionId] === 'uncertain') {
          setPhase(confirmPhaseByAction, actionId, 'retryable')
        }
        if (kind === 'cancel' && cancelPhaseByAction.value[actionId] === 'uncertain') {
          setPhase(cancelPhaseByAction, actionId, 'retryable')
        }
        startActionPolling(actionId)
      }
    } catch (err) {
      if (area.value !== a || currentConversationId.value !== conv) return
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      if (isApiError(err) && err.code === 40401) {
        stopActionPolling(actionId)
        return
      }
      // 查询失败：保持不确定，由动作轮询继续核对，不启用重试
      startActionPolling(actionId)
    }
  };

  /* ------------------------------ 确认 / 取消动作 ------------------------------ */

  const confirmAction = async (actionId: number): Promise<void> => {
    const action = actionMap.value[actionId]
    if (!action || action.mode !== 'EXECUTABLE' || action.status !== 'PROPOSED' || !action.preview) return
    const phase = confirmPhaseByAction.value[actionId] ?? 'idle'
    if (phase === 'submitting' || phase === 'uncertain') return
    const other = cancelPhaseByAction.value[actionId] ?? 'idle'
    if (other === 'submitting' || other === 'uncertain') return
    if (action.expiresAt && agentTimeMs(action.expiresAt) <= Date.now()) {
      setNotice('warning', agentErrorCopy('AGENT_ACTION_EXPIRED'))
      return
    }
    const a = area.value
    const conv = currentConversationId.value
    const expectedRevision = action.revision
    setPhase(confirmPhaseByAction, actionId, 'submitting')
    try {
      const result = await confirmAgentAction(actionId, expectedRevision)
      if (area.value !== a || currentConversationId.value !== conv) return
      const valid = isAgentActionVO(result) && result.id === actionId
      if (valid) upsertAction(result)
      if (valid && result.status !== 'PROPOSED') {
        setPhase(confirmPhaseByAction, actionId, 'idle')
        stopActionPolling(actionId)
        void refreshCurrentConversation()
      } else {
        setPhase(confirmPhaseByAction, actionId, 'uncertain')
        setNotice('info', '确认结果暂未确定，正在核对')
        await reconcileAction(actionId, 'confirm')
      }
    } catch (err) {
      if (area.value !== a || currentConversationId.value !== conv) return
      await handleActionRequestError(actionId, err, 'confirm')
    }
  };

  const cancelAction = async (actionId: number): Promise<void> => {
    const action = actionMap.value[actionId]
    if (!action || action.mode !== 'EXECUTABLE' || action.status !== 'PROPOSED') return
    const phase = cancelPhaseByAction.value[actionId] ?? 'idle'
    if (phase === 'submitting' || phase === 'uncertain') return
    const other = confirmPhaseByAction.value[actionId] ?? 'idle'
    if (other === 'submitting' || other === 'uncertain') return
    if (action.expiresAt && agentTimeMs(action.expiresAt) <= Date.now()) {
      setNotice('warning', agentErrorCopy('AGENT_ACTION_EXPIRED'))
      return
    }
    const a = area.value
    const conv = currentConversationId.value
    setPhase(cancelPhaseByAction, actionId, 'submitting')
    try {
      const result = await cancelAgentAction(actionId)
      if (area.value !== a || currentConversationId.value !== conv) return
      const valid = isAgentActionVO(result) && result.id === actionId
      if (valid) upsertAction(result)
      setPhase(cancelPhaseByAction, actionId, 'idle')
      if (valid && result.status !== 'PROPOSED') {
        stopActionPolling(actionId)
        void refreshCurrentConversation()
      } else {
        startActionPolling(actionId)
      }
    } catch (err) {
      if (area.value !== a || currentConversationId.value !== conv) return
      await handleActionRequestError(actionId, err, 'cancel')
    }
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function handleActionRequestError(actionId: number, err: unknown, kind: 'confirm' | 'cancel'): Promise<void> {
    const phases = kind === 'confirm' ? confirmPhaseByAction : cancelPhaseByAction
    const a = area.value
    if (isApiError(err)) {
      if (isAgentActionVO(err.data) && err.data.id === actionId) upsertAction(err.data)
      if (err.code === 40101) {
        stopAllRuntime()
        return
      }
      if (err.code === -1) {
        setPhase(phases, actionId, 'uncertain')
        setNotice('info', kind === 'confirm' ? '确认结果暂未确定，正在核对' : '取消结果暂未确定，正在核对')
        await reconcileAction(actionId, kind)
        return
      }
      const current = actionMap.value[actionId]
      if (kind === 'confirm') {
        if (err.code === 42408) {
          if (current && current.status === 'PROPOSED') setPhase(phases, actionId, 'retryable')
          else setPhase(phases, actionId, 'idle')
          setNotice('warning', agentErrorCopy(err.code, err.message))
          if (!current || current.status === 'PROPOSED') startActionPolling(actionId)
          return
        }
        if (err.code === 42401) {
          if (a) markAreaDisabled(a)
          setPhase(phases, actionId, 'idle')
          setNotice('warning', agentErrorCopy(err.code, err.message))
          return
        }
        if (err.code === 40003) {
          setPhase(phases, actionId, 'idle')
          setNotice('warning', agentErrorCopy(err.code, err.message))
          return
        }
        if ([42405, 42406, 42407].includes(err.code) || (err.code >= 42200 && err.code < 42300) || err.code === 40902) {
          setPhase(phases, actionId, 'idle')
          setNotice('warning', agentErrorCopy(err.code, err.message))
          if (current && isTerminalActionStatus(current.status)) {
            stopActionPolling(actionId)
            void refreshCurrentConversation()
          } else {
            // data 仍是 PROPOSED 或缺失：以 GET action 的最新状态为准，不自动重试
            await reconcileAction(actionId, kind)
          }
          return
        }
        if (err.code === 40401) {
          setPhase(phases, actionId, 'idle')
          stopActionPolling(actionId)
          setNotice('warning', agentErrorCopy(err.code, err.message))
          return
        }
        // 未知数字码：按不确定处理，先 GET 核对
        setPhase(phases, actionId, 'uncertain')
        setNotice('warning', agentErrorCopy(err.code, err.message))
        await reconcileAction(actionId, kind)
        return
      }
      // cancel
      setPhase(phases, actionId, 'idle')
      setNotice('warning', agentErrorCopy(err.code, err.message))
      if (current && isTerminalActionStatus(current.status)) {
        stopActionPolling(actionId)
        void refreshCurrentConversation()
      } else if (err.code !== 40003) {
        await reconcileAction(actionId, kind)
      }
      return
    }
    // 非 ApiError（响应不可解析等）：结果未知
    setPhase(phases, actionId, 'uncertain')
    setNotice('info', kind === 'confirm' ? '确认结果暂未确定，正在核对' : '取消结果暂未确定，正在核对')
    await reconcileAction(actionId, kind)
  }

  /* ------------------------------ 取消运行 ------------------------------ */

  const cancelRun = async (runId: number): Promise<void> => {
    const run = activeRun.value && activeRun.value.id === runId ? activeRun.value : runMap.value[runId]
    if (!run || run.status !== 'RUNNING' || run.cancelRequested || cancelRunPending.value) return
    cancelRunPending.value = true
    try {
      const updated = await cancelAgentRun(runId)
      runMap.value = { ...runMap.value, [runId]: updated }
      if (activeRunId.value === runId) {
        activeRun.value = { ...(activeRun.value ?? run), ...updated }
        if (updated.status !== 'RUNNING') {
          stopRunTransport()
          if (updated.status === 'WAITING_CONFIRMATION') {
            void hydrateWaitingRun(runId)
            startActionPollingForProposed()
          } else {
            void refreshCurrentConversation()
          }
        }
      }
    } catch (err) {
      if (isApiError(err) && err.code === 40101) {
        stopAllRuntime()
        return
      }
      setNotice('warning', agentErrorCopy(isApiError(err) ? err.code : null, isApiError(err) ? err.message : null))
    } finally {
      cancelRunPending.value = false
    }
  };

  return {
    // state
    area,
    opened,
    statusByArea,
    statusPhaseByArea,
    conversationList,
    conversationTotal,
    conversationListPage,
    currentConversationId,
    conversation,
    messages,
    messageTotal,
    messagePage,
    messageOlderLoading,
    actionMap,
    actionTotal,
    actionPage,
    runMap,
    activeRunId,
    activeRun,
    runTransport,
    runSeqByRunId,
    runPendingByRunId,
    toolProgress,
    streamingText,
    streamingRunId,
    confirmPhaseByAction,
    cancelPhaseByAction,
    sendPhase,
    pendingSend,
    inputError,
    notice,
    cancelRunPending,
    actionLoadFailures,
    // computed
    statusUsable,
    currentStatus,
    maxMessageChars,
    // lifecycle
    enterArea,
    leaveArea,
    openDrawer,
    closeDrawer,
    loadStatus,
    // conversation
    loadConversationList,
    selectConversation,
    loadOlderMessages,
    loadMoreActions,
    refreshCurrentConversation,
    startNewConversation,
    // send
    sendMessage,
    retryPendingSend,
    // run
    cancelRun,
    // action
    confirmAction,
    cancelAction,
    loadAction,
    // misc
    clearNotice,
    stopAllRuntime,
  }
})
