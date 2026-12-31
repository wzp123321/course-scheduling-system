import type { PageResult } from './common'

/**
 * 教师助手前端契约类型（design-detail 第 6 章 / 第 10 章）。
 * 字段名与后端 VO 一一对应，前端不新增后端不存在的字段。
 */

export type AgentArea = 'admin' | 'workbench'

export type AgentRunStatus = 'RUNNING' | 'WAITING_CONFIRMATION' | 'COMPLETED' | 'FAILED' | 'CANCELLED'

export type ActionStatus =
  | 'PROPOSED'
  | 'SUCCEEDED'
  | 'PARTIAL'
  | 'FAILED'
  | 'STALE'
  | 'CANCELLED'
  | 'EXPIRED'
  | 'SUPERSEDED'
  | 'GUIDE_ONLY'

export type ActionMode = 'EXECUTABLE' | 'GUIDED'

/** 第 6.5 节引导意图 code */
export type GuideIntent =
  | 'STUDENT_CREATE'
  | 'STUDENT_EDIT'
  | 'STUDENT_PRICE_UPDATE'
  | 'STUDENT_PAUSE'
  | 'STUDENT_RESUME'
  | 'STUDENT_CLOSE'
  | 'STUDENT_WITHDRAW'
  | 'STUDENT_REOPEN'
  | 'SCHEDULE_EDIT'
  | 'SLOT_MANAGE'
  | 'LESSON_CORRECT'
  | 'LESSON_NOTE'
  | 'BILLING'
  | 'BILL_MARK_PAID'
  | 'BILL_REVOKE_PAID'
  | 'REFUND_LIST'
  | 'REFUND_MARK_REFUNDED'
  | 'REFUND_PENDING_MARK_TRANSFERRED'
  | 'LESSON_DAILY'

/** 第 6.3 节页面上下文：仅九个白名单键 */
export type AgentPageContext = {
  routeName?: string
  month?: string
  date?: string
  subjectId?: number
  studentId?: number
  lessonId?: number
  billId?: number
  refundId?: number
  refundPendingId?: number
}

export type AgentPageContextKey = keyof AgentPageContext

export interface AgentRunCreateRequest {
  conversationId: number | null
  area: AgentArea
  message: string
  context: AgentPageContext | null
  clientRequestId: string
}

/** 确认请求仅允许 expectedRevision；不得携带业务参数 */
export interface AgentActionConfirmRequest {
  expectedRevision: string
}

export interface AgentConversationSummaryVO {
  id: number
  area: AgentArea
  title: string
  createdAt: string
  updatedAt: string
}

export interface AgentConversationVO {
  id: number
  area: AgentArea
  title: string
  createdAt: string
  updatedAt: string
}

/* ------------------------------ 结构化澄清候选（6.2） ------------------------------ */

export type AgentClarificationSelectionMode = 'SINGLE' | 'MULTIPLE'

/** 澄清候选：type/id/label 必有，hint 可选（后端 `meta.clarification.candidates[]`） */
export interface AgentClarificationCandidate {
  type: string
  id: number
  label: string
  hint?: string | null
}

/** `agent_message.meta_json.clarification` 结构（design-detail §1.2）；旧数据可缺 selectionMode */
export interface AgentClarificationMeta {
  sourceTool: string
  queryFingerprint?: string
  createdAt?: string
  turnIndex?: number
  topicGroup?: string
  selectionMode?: AgentClarificationSelectionMode | null
  candidates: AgentClarificationCandidate[]
}

/** 候选卡 submit 事件载荷 */
export interface AgentClarificationSelection {
  ids: number[]
  labels: string[]
}

/** 消息流向上抛出的澄清提交（附所属助手消息 id，供失败提示定位） */
export interface AgentClarificationSubmitPayload extends AgentClarificationSelection {
  messageId: number
}

export type AgentMessageRole = 'USER' | 'ASSISTANT' | 'ACTION_RESULT'

export interface AgentMessageVO {
  id: number
  conversationId: number
  runId: number | null
  role: AgentMessageRole | string
  content: string
  meta: Record<string, unknown> | null
  actionId: number | null
  createdAt: string
}

export interface AgentUsageVO {
  promptTokens: number
  completionTokens: number
  totalTokens: number
  modelCalls: number
}

export interface AgentRunVO {
  id: number
  conversationId: number
  area: AgentArea
  status: AgentRunStatus
  model: string
  promptVersion: string
  toolSchemaVersion: string
  usage: AgentUsageVO
  stepCount: number
  cancelRequested: boolean
  errorCode: string | null
  errorMessage: string | null
  finalMessageId: number | null
  startedAt: string | null
  finishedAt: string | null
  createdAt: string
}

export interface AgentRunCreatedVO {
  runId: number
  conversationId: number
  status: AgentRunStatus
  duplicate: boolean
}

export interface AgentRunDetailVO {
  run: AgentRunVO
  assistantMessage: AgentMessageVO | null
  actions: AgentActionVO[]
}

export interface AgentStatusLimitsVO {
  actionTtlSeconds: number
  maxMessageChars: number
  retentionDays: number
}

export interface AgentToolSummaryVO {
  name: string
  title: string
  description: string
  type: string
  group: string
}

export interface AgentStatusVO {
  enabled: boolean
  modelConfigured: boolean
  disabledReason: string | null
  area: AgentArea
  areaLabel: string
  tools: AgentToolSummaryVO[]
  limits: AgentStatusLimitsVO
}

export interface AgentConversationDetailVO {
  conversation: AgentConversationVO
  messages: PageResult<AgentMessageVO>
  runs: AgentRunVO[]
  actions: PageResult<AgentActionVO>
}

export interface AgentFieldChangeVO {
  field: string
  label: string
  before: string | null
  after: string | null
}

export interface AgentImpactVO {
  type: string
  label: string
  description: string
  studentId: number | null
  studentName: string | null
  month: string | null
  count: number | null
  amountCents: number | null
}

export interface AgentScheduleItemVO {
  clientId: string
  type: string
  typeLabel: string
  lessonId: number | null
  originLessonId: number | null
  studentId: number | null
  studentName: string | null
  date: string | null
  slotId: number | null
  slotName: string | null
  fromDate: string | null
  fromSlotId: number | null
  fromSlotName: string | null
  description: string
  executable: boolean
}

export interface AgentOccupantVO {
  studentId: number
  studentName: string
  lessonId: number
  date: string
  slotId: number | null
  slotName: string
  startTime: string | null
  endTime: string | null
}

export interface AgentScheduleConflictVO {
  clientId: string
  type: string
  lessonId: number | null
  originLessonId: number | null
  date: string | null
  slotId: number | null
  studentId: number | null
  reason: string
  reasonLabel: string
  occupant: AgentOccupantVO | null
}

/** 保存结果里的冲突占用沿用既有 `ConflictOccupantVO`（字段是 lessonDate/slotStart/slotEnd） */
export interface AgentResultOccupantVO {
  studentId: number | null
  studentName: string | null
  lessonId: number | null
  lessonDate: string | null
  slotId: number | null
  slotName: string | null
  slotStart: string | null
  slotEnd: string | null
}

/** 保存结果里的冲突 `ScheduleConflictVO`：与预览 `AgentScheduleConflictVO` 的 occupant 形状不同 */
export interface AgentResultScheduleConflictVO {
  clientId: string
  type: string
  lessonId: number | null
  originLessonId: number | null
  date: string | null
  slotId: number | null
  studentId: number | null
  reason: string
  reasonLabel: string
  occupant: AgentResultOccupantVO | null
}

export interface AgentSchedulePreviewVO {
  subjectId: number
  subjectName: string
  month: string
  items: AgentScheduleItemVO[]
  conflicts: AgentScheduleConflictVO[]
  affectedBillMonths: string[]
}

export interface AgentLessonPreviewVO {
  lessonId: number
  studentId: number
  studentName: string
  subjectName: string
  date: string | null
  slotName: string
  beforeStatus: string
  beforeStatusLabel: string
  afterStatus: string
  afterStatusLabel: string
  plannedMinutes: number
  actualMinutes: number | null
  shortMinutes: number | null
  unitPrice: number | null
  deductionAmount: number | null
  warnings: string[]
}

export interface AgentBillPreviewItemVO {
  itemType: string
  sourceMonth: string
  lessonCount: number
  unitPrice: number
  subtotal: number
}

export interface AgentBillPreviewVO {
  billId: number
  studentId: number
  studentName: string
  month: string
  itemsSubtotal: number
  deductionTotal: number
  totalAmount: number
  beforeStatus: string
  beforeStatusLabel: string
  afterStatus: string
  afterStatusLabel: string
  paidDate: string
  paidDateDefaulted: boolean
  items: AgentBillPreviewItemVO[]
}

export interface AgentGuideLinkVO {
  targetArea: AgentArea
  intent: GuideIntent
  route: string
  query: Record<string, string>
  objectType: string | null
  objectId: number | null
  label: string
}

export interface AgentGuideVO {
  summary: string
  links: AgentGuideLinkVO[]
}

export interface AgentActionPreviewVO {
  title: string
  summary: string
  targetType: string
  targetId: number | null
  targetLabel: string
  changes: AgentFieldChangeVO[]
  impacts: AgentImpactVO[]
  warnings: string[]
  schedule: AgentSchedulePreviewVO | null
  lesson: AgentLessonPreviewVO | null
  bill: AgentBillPreviewVO | null
  guide: AgentGuideVO | null
}

export interface AgentResultFieldVO {
  label: string
  value: string
}

export interface AgentResultObjectVO {
  type: string
  id: number
  label: string
}

export interface AgentScheduleSavedVO {
  clientId: string
  type: string
  lessonId: number | null
  newLessonId: number | null
  originLessonId: number | null
}

export interface AgentScheduleBillVO {
  billId: number
  studentId: number
  studentName: string
  month: string
  action: string
  actionLabel: string
  totalAmount: number
  status: string
}

export interface AgentDeferredSummaryItemVO {
  originLessonId: number | null
  studentId: number | null
  studentName: string | null
  subjectId: number | null
  subjectName: string | null
  sourceMonth: string | null
  outcome: string
  reason: string | null
  reasonLabel: string | null
  newLessonId: number | null
  date: string | null
  slotId: number | null
}

export interface AgentDeferredSummaryVO {
  totalCount: number
  placedCount: number
  leftCount: number
  items: AgentDeferredSummaryItemVO[]
}

export interface AgentScheduleResultVO {
  saved: AgentScheduleSavedVO[]
  conflicts: AgentResultScheduleConflictVO[]
  bills: AgentScheduleBillVO[]
  deferredSummary: AgentDeferredSummaryVO | null
}

export interface AgentActionResultVO {
  summary: string
  fields: AgentResultFieldVO[]
  objects: AgentResultObjectVO[]
  schedule: AgentScheduleResultVO | null
}

export interface AgentActionVO {
  id: number
  runId: number
  conversationId: number
  area: AgentArea
  mode: ActionMode
  kind: string
  kindLabel: string
  targetType: string
  targetId: number | null
  status: ActionStatus
  revision: string
  impactDigest: string
  traceId: string
  preview: AgentActionPreviewVO | null
  result: AgentActionResultVO | null
  errorCode: string | null
  errorMessage: string | null
  expiresAt: string | null
  confirmedAt: string | null
  executedAt: string | null
  createdAt: string
}

/** UI 请求阶段：idle / submitting / uncertain（响应未知）/ retryable（明确可重试） */
export type ActionRequestPhase = 'idle' | 'submitting' | 'uncertain' | 'retryable'

export interface AgentToolProgress {
  toolCallId: number
  toolName: string
  status: 'RUNNING' | 'SUCCEEDED' | 'FAILED'
  durationMs?: number
  errorCode?: string | null
  toolGroup?: string
  toolType?: string
  step?: number
}

/* ------------------------------ SSE 信封（6.7） ------------------------------ */

export interface AgentSseEnvelope {
  runId: number
  seq: number
  type: string
  createdAt: string
  payload: Record<string, unknown>
}

export interface AgentRunEventPayloadMap {
  'run.started': { conversationId: number; area: string; status: 'RUNNING'; startedAt: string }
  'tool.started': { toolCallId: number; toolName: string; toolGroup: string; toolType: string; step: number }
  'tool.completed': {
    toolCallId: number
    toolName: string
    status: 'SUCCEEDED' | 'FAILED'
    durationMs: number
    errorCode: string | null
    objectIds: number[]
  }
  'message.delta': { delta: string }
  'message.completed': {
    messageId: number
    role: 'ASSISTANT'
    content: string
    meta: Record<string, unknown> | null
    createdAt: string
  }
  'action.proposed': {
    actionId: number
    kind: string
    kindLabel: string
    mode: 'EXECUTABLE'
    status: 'PROPOSED'
    revision: string
    impactDigest: string
    targetType: string
    targetId: number | null
    expiresAt: string
    preview: AgentActionPreviewVO
  }
  'guided.proposed': {
    actionId: number
    kind: string
    kindLabel: string
    mode: 'GUIDED'
    status: 'GUIDE_ONLY'
    targetType: string
    targetId: number | null
    preview: AgentActionPreviewVO
  }
  'run.completed': {
    status: 'COMPLETED'
    finishedAt: string
    finalMessageId: number | null
    actionId: number | null
    usage: AgentUsageVO
  }
  'run.failed': { status: 'FAILED'; finishedAt: string; errorCode: string; message: string }
  'run.cancelled': { status: 'CANCELLED'; finishedAt: string }
  'run.waiting_confirmation': { status: 'WAITING_CONFIRMATION'; finishedAt: string; actionId: number }
}
