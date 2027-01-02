/**
 * 排课页上次选择的月份 / 学科（按教师维度本地持久化）：
 * 刷新后恢复上次选择；首次无记录时由页面回退默认「下月 + 首个启用学科」。
 * 存储值均做运行时校验，损坏或不合法字段直接忽略。
 */

export const SCHEDULE_SELECTION_PREFIX = 'schedule.selection:'

export interface StoredScheduleSelection {
  month?: string
  subjectId?: number
}

export const scheduleSelectionKey = (teacherId: number): string => {
  return `${SCHEDULE_SELECTION_PREFIX}${teacherId}`
};

/** 仅接受 'YYYY-MM' 且月份为 01–12 */
export const isScheduleMonth = (value: unknown): value is string => {
  return typeof value === 'string' && /^\d{4}-(0[1-9]|1[0-2])$/.test(value)
};

const isSubjectId = (value: unknown): value is number => {
  return typeof value === 'number' && Number.isInteger(value) && value > 0
};

const storage = (): Storage | null => {
  try {
    return typeof localStorage !== 'undefined' ? localStorage : null
  } catch {
    return null
  }
};

export const loadScheduleSelection = (teacherId: number): StoredScheduleSelection | null => {
  const store = storage()
  if (!store) return null
  try {
    const raw = store.getItem(scheduleSelectionKey(teacherId))
    if (!raw) return null
    const parsed: unknown = JSON.parse(raw)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
    const data = parsed as Record<string, unknown>
    const result: StoredScheduleSelection = {}
    if (isScheduleMonth(data.month)) result.month = data.month
    if (isSubjectId(data.subjectId)) result.subjectId = data.subjectId
    return result.month === undefined && result.subjectId === undefined ? null : result
  } catch {
    return null
  }
};

export const saveScheduleSelection = (
  teacherId: number,
  value: { month?: string; subjectId?: number | null },
): void => {
  const store = storage()
  if (!store) return
  const payload: StoredScheduleSelection = {}
  if (isScheduleMonth(value.month)) payload.month = value.month
  if (isSubjectId(value.subjectId)) payload.subjectId = value.subjectId
  if (payload.month === undefined && payload.subjectId === undefined) return
  try {
    store.setItem(scheduleSelectionKey(teacherId), JSON.stringify(payload))
  } catch {
    // 存储不可用（隐私模式 / 配额满）时忽略，不阻塞排课
  }
};
