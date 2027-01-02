import type { BillListItemVO } from '@/types/billing'
import { formatYuan } from './money'

/**
 * 收费单明细摘要（frontend-design §4.8.1 / §3.8）：收费单列表列与学生详情抽屉收费单 tab 复用。
 * 金额一律走 formatYuan（已自带 ¥ / 千分位），此处不再额外拼接货币符号。
 */
export const billSummaryText = (bill: BillListItemVO): string => {
  const parts = (bill?.items ?? []).map((item) => {
    const prior = item.itemType === 'PRIOR_MONTH' ? `（往月补计 ${item.sourceMonth}）` : ''
    return `${item.subjectName} ${item.lessonCount} 节 × ${formatYuan(item.unitPrice)}${prior}`
  })
  if (bill?.deductionTotal > 0) {
    parts.push(`少上扣减 −${formatYuan(bill.deductionTotal)}`)
  }
  return parts.join('，') || '—'
};
