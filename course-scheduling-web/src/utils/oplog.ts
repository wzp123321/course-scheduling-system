import type { OperationLogVO } from '@/types/common'
import { formatMinutes } from './duration'
import { formatYuan } from './money'

const textOf = (value: unknown): string => {
  if (typeof value === 'string') return value.trim()
  if (typeof value === 'number' && Number.isFinite(value)) return String(value)
  return ''
};

const numberOf = (value: unknown): number | null => {
  if (typeof value === 'number' && Number.isFinite(value)) return value
  if (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) return Number(value)
  return null
};

/**
 * 操作记录 `extra` 摘要文案（设计拟稿，见 frontend-design §3.6.4 / §3.8）。
 * 仅展示已知键，未知键忽略；无可用内容返回空串：
 * - `paidDate` → 收款日期：x
 * - `originalPaidDate` → 原收款日期：x
 * - `refundDate` → 到账日期：x
 * - `processedAt` → 处理时间：x
 * - `actualMinutes` / `shortMinutes` / `deductionAmount` → 实上 x，少上 y，折价 ¥z（时长走 formatMinutes，金额走 formatYuan）
 * - `originalUnitPrice` / `newUnitPrice` → 单价：¥x → ¥y
 */
export const formatOperationExtra = (log: Pick<OperationLogVO, 'extra'> | null | undefined): string => {
  const extra = log?.extra
  if (!extra || typeof extra !== 'object') return ''
  const parts: string[] = []

  const paidDate = textOf(extra.paidDate)
  if (paidDate) parts.push(`收款日期：${paidDate}`)

  const originalPaidDate = textOf(extra.originalPaidDate)
  if (originalPaidDate) parts.push(`原收款日期：${originalPaidDate}`)

  const refundDate = textOf(extra.refundDate)
  if (refundDate) parts.push(`到账日期：${refundDate}`)

  const processedAt = textOf(extra.processedAt)
  if (processedAt) parts.push(`处理时间：${processedAt}`)

  const lessonParts: string[] = []
  const actualMinutes = numberOf(extra.actualMinutes)
  if (actualMinutes !== null) lessonParts.push(`实上 ${formatMinutes(actualMinutes)}`)
  const shortMinutes = numberOf(extra.shortMinutes)
  if (shortMinutes !== null) lessonParts.push(`少上 ${formatMinutes(shortMinutes)}`)
  const deductionAmount = numberOf(extra.deductionAmount)
  if (deductionAmount !== null) lessonParts.push(`折价 ${formatYuan(deductionAmount)}`)
  if (lessonParts.length > 0) parts.push(lessonParts.join('，'))

  const originalUnitPrice = numberOf(extra.originalUnitPrice)
  const newUnitPrice = numberOf(extra.newUnitPrice)
  if (originalUnitPrice !== null && newUnitPrice !== null) {
    parts.push(`单价：${formatYuan(originalUnitPrice)} → ${formatYuan(newUnitPrice)}`)
  }

  return parts.join('；')
};
