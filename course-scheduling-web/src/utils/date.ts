/**
 * 日期 / 月份工具：只做字符串与整数运算，禁止 new Date('YYYY-MM-DD')（会按 UTC 解析导致跨日）。
 */

const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'] as const

const pad2 = (n: number): string => {
  return String(n).padStart(2, '0')
};

/** Date → 'YYYY-MM-DD'（本地时区） */
export const formatDate = (d: Date): string => {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`
};

/** Date → 'YYYY-MM'（本地时区） */
export const formatMonth = (d: Date): string => {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}`
};

/** 今天：'YYYY-MM-DD' */
export const todayStr = (): string => {
  return formatDate(new Date())
};

/** 当前月：'YYYY-MM' */
export const currentMonth = (): string => {
  return formatMonth(new Date())
};

/** '2027-01' → '2027年1月'；空 → '—' */
export const monthLabel = (month: string | null | undefined): string => {
  if (!month) return '—'
  const [y, m] = month.split('-')
  if (!y || !m) return month
  return `${y}年${Number(m)}月`
};

/** '2027-01-05' → '1月5日'；空 → '—' */
export const shortDate = (dateStr: string | null | undefined): string => {
  if (!dateStr) return '—'
  const [, m, d] = dateStr.split('-')
  if (!m || !d) return dateStr
  return `${Number(m)}月${Number(d)}日`
};

/** 月份加减（纯整数运算，不经过 Date）：addMonths('2027-01', -1) → '2026-12' */
export const addMonths = (month: string, delta: number): string => {
  const [y, m] = month.split('-').map(Number)
  if (!y || !m) return month
  const total = y * 12 + (m - 1) + delta
  const nextYear = Math.floor(total / 12)
  const nextMonth = ((total % 12) + 12) % 12
  return `${nextYear}-${pad2(nextMonth + 1)}`
};

export const prevMonth = (month: string): string => {
  return addMonths(month, -1)
};

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
export function nextMonth(month: string): string {
  return addMonths(month, 1)
}

/** 星期文案：'2027-01-05' → '周二'（本地构造 Date，避免 UTC 偏移） */
export const weekdayLabel = (dateStr: string): string => {
  const [y, m, d] = dateStr.split('-').map(Number)
  if (!y || !m || !d) return ''
  return WEEKDAYS[new Date(y, m - 1, d).getDay()]
};

/** 顶栏日期文案：'2027年1月5日 周二' */
export const todayCnLabel = (): string => {
  const today = todayStr()
  const [y, m, d] = today.split('-').map(Number)
  return `${y}年${m}月${d}日 ${weekdayLabel(today)}`
};

/** a 是否晚于 b（'YYYY-MM-DD' 字符串直接比较） */
export const isAfterDate = (a: string, b: string): boolean => {
  return a > b
};

/** 日期加减天数：'2027-01-05', -1 → '2027-01-04'（本地构造 Date，避免 UTC 偏移） */
export const addDays = (dateStr: string, delta: number): string => {
  const [y, m, d] = dateStr.split('-').map(Number)
  if (!y || !m || !d) return dateStr
  const date = new Date(y, m - 1, d + delta)
  return formatDate(date)
};
