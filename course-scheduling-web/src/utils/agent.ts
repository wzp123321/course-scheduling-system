import type {
  AgentArea,
  AgentGuideLinkVO,
  AgentPageContext,
  AgentPageContextKey,
  GuideIntent,
} from '@/types/agent'

/**
 * 教师助手纯函数（design-detail §10.6 / §10.7）。
 * 这里只做格式/白名单校验与文案映射，不做任何业务判断、金额或时长计算。
 */

/* ------------------------------ 白名单 ------------------------------ */

/** 页面上下文九个白名单键（顺序稳定，便于展示） */
export const AGENT_CONTEXT_KEYS: AgentPageContextKey[] = [
  'routeName',
  'month',
  'date',
  'subjectId',
  'studentId',
  'lessonId',
  'billId',
  'refundId',
  'refundPendingId',
]

/** 现有 Vue Router 的 route.name 白名单（design-detail §10.9 第 1 条） */
export const AGENT_ROUTE_NAMES: Record<AgentArea, string[]> = {
  admin: [
    'admin-dashboard',
    'admin-students',
    'admin-schedule',
    'admin-lessons',
    'admin-slots',
    'admin-bills',
    'admin-refunds',
    'admin-subjects',
  ],
  workbench: ['workbench-home'],
}

const ID_KEYS: AgentPageContextKey[] = ['subjectId', 'studentId', 'lessonId', 'billId', 'refundId', 'refundPendingId']

export const isAgentArea = (value: unknown): value is AgentArea => {
  return value === 'admin' || value === 'workbench'
};

export const isAgentRouteName = (value: unknown): value is string => {
  return typeof value === 'string' && [...AGENT_ROUTE_NAMES.admin, ...AGENT_ROUTE_NAMES.workbench].includes(value)
};

/* ------------------------------ 查询值校验 ------------------------------ */

/** 取 query 的单个字符串值；数组/对象一律视为非法（返回 null） */
export const singleQueryValue = (value: unknown): string | null => {
  return typeof value === 'string' ? value : null
};

/** 正整数 ID：接受数字或纯数字字符串，其他一律 null */
export const positiveIdQuery = (value: unknown): number | null => {
  if (typeof value === 'number') {
    return Number.isSafeInteger(value) && value > 0 ? value : null
  }
  if (typeof value !== 'string') return null
  if (!/^[1-9]\d{0,15}$/.test(value)) return null
  const n = Number(value)
  return Number.isSafeInteger(n) && n > 0 ? n : null
};

/** YYYY-MM 合法月份 */
export const monthQuery = (value: unknown): string | null => {
  if (typeof value !== 'string') return null
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(value)) return null
  return value
};

/** YYYY-MM-DD 合法日期（含真实日期校验） */
export const dateQuery = (value: unknown): string | null => {
  if (typeof value !== 'string') return null
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value)
  if (!match) return null
  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  if (month < 1 || month > 12 || day < 1 || day > 31) return null
  const d = new Date(Date.UTC(year, month - 1, day))
  if (d.getUTCFullYear() !== year || d.getUTCMonth() !== month - 1 || d.getUTCDate() !== day) return null
  return value
};

/** 只保留白名单键并逐项校验；未知/非法/敏感键一律丢弃 */
export const normalizePageContext = (raw: unknown): AgentPageContext => {
  const out: AgentPageContext = {}
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return out
  const source = raw as Record<string, unknown>
  const routeName = source.routeName
  if (isAgentRouteName(routeName)) out.routeName = routeName
  const month = monthQuery(source.month)
  if (month) out.month = month
  const date = dateQuery(source.date)
  if (date) out.date = date
  for (const key of ID_KEYS) {
    const id = positiveIdQuery(source[key])
    if (id !== null) (out as Record<string, unknown>)[key] = id
  }
  return out
};

/** 把 ISO / 接口时间（yyyy-MM-dd HH:mm:ss，东八区）解析为毫秒时间戳；非法返回 NaN */
export const agentTimeMs = (value: string | null | undefined): number => {
  if (typeof value !== 'string') return Number.NaN
  const m = /^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})$/.exec(value.trim())
  if (!m) return Number.NaN
  const utc = Date.UTC(
    Number(m[1]),
    Number(m[2]) - 1,
    Number(m[3]),
    Number(m[4]),
    Number(m[5]),
    Number(m[6]),
  )
  // 接口时间为 +08:00 的本地时间
  return utc - 8 * 60 * 60 * 1000
};

/* ------------------------------ clientRequestId ------------------------------ */

/** 生成 1–64 字符的幂等键：优先 randomUUID，不可用时时间戳 + 随机后缀 */
export const newClientRequestId = (): string => {
  try {
    const c = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined
    if (c && typeof c.randomUUID === 'function') {
      const uuid = c.randomUUID()
      if (typeof uuid === 'string' && uuid.length >= 1 && uuid.length <= 64) return uuid
    }
    if (c && typeof c.getRandomValues === 'function') {
      const bytes = new Uint8Array(12)
      c.getRandomValues(bytes)
      const suffix = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
      const id = `${Date.now().toString(36)}-${suffix}`
      return id.slice(0, 64)
    }
  } catch {
    // 落到下方兜底
  }
  const id = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 14)}`
  return id.slice(0, 64)
};

/* ------------------------------ 引导意图路由表（镜像 6.5） ------------------------------ */

export interface GuideIntentRoute {
  targetArea: AgentArea
  path: string
  /** intent query 必须等于该固定值 */
  fixedQuery: Record<string, string>
  requiredQuery: string[]
  optionalQuery: string[]
}

export const AGENT_GUIDE_ROUTES: Record<GuideIntent, GuideIntentRoute> = {
  STUDENT_CREATE: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'create' }, requiredQuery: [], optionalQuery: [] },
  STUDENT_EDIT: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'edit' }, requiredQuery: ['studentId'], optionalQuery: [] },
  STUDENT_PRICE_UPDATE: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'price' }, requiredQuery: ['studentId'], optionalQuery: [] },
  STUDENT_PAUSE: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'pause' }, requiredQuery: ['studentId'], optionalQuery: [] },
  STUDENT_RESUME: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'resume' }, requiredQuery: ['studentId'], optionalQuery: [] },
  STUDENT_CLOSE: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'close' }, requiredQuery: ['studentId'], optionalQuery: [] },
  STUDENT_WITHDRAW: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'withdraw' }, requiredQuery: ['studentId'], optionalQuery: [] },
  STUDENT_REOPEN: { targetArea: 'admin', path: '/admin/students', fixedQuery: { intent: 'reopen' }, requiredQuery: ['studentId'], optionalQuery: [] },
  SCHEDULE_EDIT: { targetArea: 'admin', path: '/admin/schedule', fixedQuery: { intent: 'schedule' }, requiredQuery: [], optionalQuery: ['subjectId', 'month'] },
  SLOT_MANAGE: { targetArea: 'admin', path: '/admin/slots', fixedQuery: { intent: 'slots' }, requiredQuery: [], optionalQuery: [] },
  LESSON_CORRECT: { targetArea: 'admin', path: '/admin/lessons', fixedQuery: { intent: 'correct' }, requiredQuery: ['lessonId'], optionalQuery: [] },
  LESSON_NOTE: { targetArea: 'admin', path: '/admin/lessons', fixedQuery: { intent: 'note' }, requiredQuery: ['lessonId'], optionalQuery: [] },
  BILLING: { targetArea: 'admin', path: '/admin/bills', fixedQuery: { intent: 'list' }, requiredQuery: [], optionalQuery: ['billId', 'studentId', 'month'] },
  BILL_MARK_PAID: { targetArea: 'admin', path: '/admin/bills', fixedQuery: { intent: 'mark-paid' }, requiredQuery: ['billId'], optionalQuery: [] },
  BILL_REVOKE_PAID: { targetArea: 'admin', path: '/admin/bills', fixedQuery: { intent: 'revoke-paid' }, requiredQuery: ['billId'], optionalQuery: [] },
  REFUND_LIST: { targetArea: 'admin', path: '/admin/refunds', fixedQuery: { intent: 'list' }, requiredQuery: [], optionalQuery: ['refundId', 'refundPendingId', 'studentId'] },
  REFUND_MARK_REFUNDED: { targetArea: 'admin', path: '/admin/refunds', fixedQuery: { intent: 'mark-refunded' }, requiredQuery: ['refundId'], optionalQuery: [] },
  REFUND_PENDING_MARK_TRANSFERRED: { targetArea: 'admin', path: '/admin/refunds', fixedQuery: { intent: 'mark-transferred' }, requiredQuery: ['refundPendingId'], optionalQuery: [] },
  LESSON_DAILY: { targetArea: 'workbench', path: '/workbench', fixedQuery: { intent: 'daily' }, requiredQuery: ['lessonId'], optionalQuery: ['date'] },
}

/** 助手展示状态字典（仅展示，不参与业务判断；后端 ActionStatus / AgentRunStatus 的中文映射） */
export const ACTION_STATUS_LABELS: Record<string, string> = {
  PROPOSED: '待确认',
  SUCCEEDED: '已成功',
  PARTIAL: '部分成功',
  FAILED: '办理失败',
  STALE: '预览已失效',
  CANCELLED: '已取消',
  EXPIRED: '已过期',
  SUPERSEDED: '已被新动作替代',
  GUIDE_ONLY: '仅引导',
}

export const RUN_STATUS_LABELS: Record<string, string> = {
  RUNNING: '正在处理',
  WAITING_CONFIRMATION: '已生成操作预览，等待确认',
  COMPLETED: '已完成',
  FAILED: '处理失败',
  CANCELLED: '已取消',
}

export const actionStatusLabel = (status: string): string => {
  return ACTION_STATUS_LABELS[status] ?? status
};

export const runStatusLabel = (status: string | null | undefined): string => {
  return RUN_STATUS_LABELS[status ?? ''] ?? status ?? ''
};

/** 终态动作的固定说明（不含服务端结果时使用） */
export const terminalActionCopy = (status: string): string => {
  switch (status) {
    case 'STALE':
      return '预览影响已变化，未写入；请重新发起预览'
    case 'EXPIRED':
      return '动作已过期，未写入，请重新发起预览'
    case 'CANCELLED':
      return '已取消，未写入'
    case 'SUPERSEDED':
      return '已被同一会话的新动作替代'
    default:
      return ''
  }
};

export const isGuideIntent = (value: unknown): value is GuideIntent => {
  return typeof value === 'string' && Object.prototype.hasOwnProperty.call(AGENT_GUIDE_ROUTES, value)
};

const MONTH_OPTIONAL: GuideIntent[] = ['SCHEDULE_EDIT', 'BILLING']
const DATE_OPTIONAL: GuideIntent[] = ['LESSON_DAILY']
const ID_OPTIONAL: GuideIntent[] = ['SCHEDULE_EDIT', 'BILLING', 'REFUND_LIST', 'LESSON_DAILY']

/**
 * 校验引导链接并返回可安全导航的站内目标。
 * 任何一项不满足（未知 intent、区域/route 不符、query 键或值非法、伪装 URL）均返回 null。
 */
export const validatedGuideLink = (
  link: AgentGuideLinkVO | null | undefined,
): { path: string; query: Record<string, string> } | null => {
  if (!link || typeof link !== 'object') return null
  if (!isGuideIntent(link.intent)) return null
  const rule = AGENT_GUIDE_ROUTES[link.intent]
  if (!isAgentArea(link.targetArea) || link.targetArea !== rule.targetArea) return null
  if (typeof link.route !== 'string' || link.route !== rule.path) return null
  const rawQuery = link.query
  if (!rawQuery || typeof rawQuery !== 'object' || Array.isArray(rawQuery)) return null

  const allowed = new Set<string>([
    ...Object.keys(rule.fixedQuery),
    ...rule.requiredQuery,
    ...rule.optionalQuery,
  ])
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(rawQuery)) {
    if (!allowed.has(key)) return null
    if (typeof value !== 'string') return null
    // 拒绝数组、脚本/协议、路径穿越与额外路径
    if (value.includes('/') || value.includes('\\')) return null
    if (/https?:|javascript:|data:/i.test(value)) return null
    if (value.length > 64) return null
    query[key] = value
  }
  for (const [key, expected] of Object.entries(rule.fixedQuery)) {
    if (query[key] !== expected) return null
  }
  for (const key of rule.requiredQuery) {
    if (query[key] === undefined || query[key] === '') return null
  }
  for (const key of Object.keys(query)) {
    if (rule.fixedQuery[key] !== undefined) continue
    if (MONTH_OPTIONAL.includes(link.intent) && key === 'month') {
      if (!monthQuery(query[key])) return null
    } else if (DATE_OPTIONAL.includes(link.intent) && key === 'date') {
      if (!dateQuery(query[key])) return null
    } else if (ID_OPTIONAL.includes(link.intent) || rule.requiredQuery.includes(key)) {
      if (positiveIdQuery(query[key]) === null) return null
    } else {
      return null
    }
  }
  return { path: rule.path, query }
};

/** 去掉已被页面消费的引导 query 键，保留字符串形式的无关参数 */
export const stripGuideQuery = (
  query: Record<string, unknown> | null | undefined,
  keys: string[],
): Record<string, string> => {
  const out: Record<string, string> = {}
  if (!query) return out
  for (const [key, value] of Object.entries(query)) {
    if (keys.includes(key)) continue
    if (typeof value === 'string') out[key] = value
  }
  return out
};

export type GuideQuery = Record<string, string>

/** 读取并校验当前路由上的引导 query（数组值视为非法） */
export const readGuideQuery = (query: Record<string, unknown> | null | undefined): GuideQuery | null => {
  if (!query || typeof query !== 'object') return null
  const out: Record<string, string> = {}
  for (const [key, value] of Object.entries(query)) {
    if (typeof value !== 'string') return null
    out[key] = value
  }
  return out
};

/* ------------------------------ 错误文案 / 处置类别 ------------------------------ */

export type AgentErrorAction =
  | 'disabled'
  | 'busy'
  | 'quota'
  | 'model'
  | 'reprompt'
  | 'retryable'
  | 'invalid'
  | 'notify'
  | 'unknown'

export interface AgentErrorPolicy {
  message: string
  action: AgentErrorAction
}

const ERROR_POLICIES: Record<string, AgentErrorPolicy> = {
  '42401': { message: '教师助手暂未启用', action: 'disabled' },
  AGENT_DISABLED: { message: '教师助手暂未启用', action: 'disabled' },
  '42402': { message: '当前有助手任务正在运行，请稍后重试', action: 'busy' },
  AGENT_RUN_BUSY: { message: '当前有助手任务正在运行，请稍后重试', action: 'busy' },
  '42403': { message: '今日助手使用额度已用尽', action: 'quota' },
  AGENT_QUOTA_EXCEEDED: { message: '今日助手使用额度已用尽', action: 'quota' },
  '42404': { message: '助手模型服务暂不可用，本次没有完成', action: 'model' },
  AGENT_MODEL_UNAVAILABLE: { message: '助手模型服务暂不可用，本次没有完成', action: 'model' },
  '42405': { message: '预览影响已变化，未写入；请重新发起预览', action: 'reprompt' },
  AGENT_ACTION_STALE: { message: '预览影响已变化，未写入；请重新发起预览', action: 'reprompt' },
  '42406': { message: '动作已过期，未写入，请重新发起预览', action: 'reprompt' },
  AGENT_ACTION_EXPIRED: { message: '动作已过期，未写入，请重新发起预览', action: 'reprompt' },
  '42407': { message: '当前动作状态不允许该操作，请刷新后重试', action: 'invalid' },
  AGENT_ACTION_INVALID: { message: '当前动作状态不允许该操作，请刷新后重试', action: 'invalid' },
  '42408': { message: '本次未写入，可重试同一动作', action: 'retryable' },
  AGENT_EXECUTION_RETRYABLE: { message: '本次未写入，可重试同一动作', action: 'retryable' },
  '42409': { message: '助手本次处理步骤已达上限', action: 'model' },
  AGENT_RUN_STEP_LIMIT: { message: '助手本次处理步骤已达上限', action: 'model' },
  '42410': { message: '助手本次处理超时', action: 'model' },
  AGENT_RUN_TIMEOUT: { message: '助手本次处理超时', action: 'model' },
  '42411': { message: '助手运行因服务重启中断，请重新发送消息', action: 'model' },
  AGENT_RUN_INTERRUPTED: { message: '助手运行因服务重启中断，请重新发送消息', action: 'model' },
  '42412': { message: '该请求标识已被不同内容使用', action: 'notify' },
  AGENT_CLIENT_REQUEST_CONFLICT: { message: '该请求标识已被不同内容使用', action: 'notify' },
  '42413': { message: '当前区域与所选会话不一致，请切换回对应区域', action: 'notify' },
  AGENT_CONVERSATION_AREA_MISMATCH: { message: '当前区域与所选会话不一致，请切换回对应区域', action: 'notify' },
  '40003': { message: '页面来源校验失败，请刷新页面后重试', action: 'notify' },
  '40101': { message: '登录已失效，请重新登录', action: 'notify' },
  '40401': { message: '记录不存在或已不可用', action: 'notify' },
}

const BUSINESS_REJECTION_MESSAGE = '未写入，请按最新页面状态重新发起预览'

/** 数字码或枚举名 → 用户文案；fallback（通常是服务端 message）优先，但空串忽略 */
export const agentErrorCopy = (codeOrName: number | string | null | undefined, fallback?: string | null): string => {
  if (typeof fallback === 'string' && fallback.trim()) return fallback.trim()
  if (codeOrName === null || codeOrName === undefined) return '操作未确认，请稍后重试或刷新页面'
  const key = String(codeOrName)
  const policy = ERROR_POLICIES[key]
  if (policy) return policy.message
  const numeric = Number(key)
  if (numeric === -1) return '网络异常或请求超时，结果暂未确定，请稍后重试'
  if (numeric === 40001 || numeric === 40002) return '参数或上下文有误，请修改后重试'
  if ((numeric >= 42200 && numeric < 42300) || numeric === 40902) return BUSINESS_REJECTION_MESSAGE
  if (numeric >= 42000 && numeric < 43000) return '本次操作未完成，请稍后重试'
  return '操作未确认，请稍后重试或刷新页面'
};

export const agentErrorPolicy = (codeOrName: number | string | null | undefined): AgentErrorPolicy => {
  const key = String(codeOrName ?? '')
  const policy = ERROR_POLICIES[key]
  if (policy) return policy
  const numeric = Number(key)
  if ((numeric >= 42200 && numeric < 42300) || numeric === 40902) {
    return { message: BUSINESS_REJECTION_MESSAGE, action: 'reprompt' }
  }
  if (numeric === 40001 || numeric === 40002) {
    return { message: '参数或上下文有误，请修改后重试', action: 'notify' }
  }
  return { message: '操作未确认，请稍后重试或刷新页面', action: 'unknown' }
};
