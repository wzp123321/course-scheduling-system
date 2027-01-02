<script setup lang="ts">
import type { BillDeductionVO, BillItemVO, BillListItemVO } from '@/types/billing'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'

/**
 * 收费单明细复用块（frontend-design §4.8.1 / 任务 7.1）：
 * 列表展开行与详情弹窗共用同一渲染片段 —— 正常计费 / 往月补计明细、少上折价负向行、合计。
 * 金额一律走 formatYuan（已含 ¥ / 千分位），负向行在前面单独拼「−」。
 */
defineProps<{
  bill: BillListItemVO
}>()

const itemLeftText = (item: BillItemVO): string => {
  const source = item.itemType === 'PRIOR_MONTH' ? `（来源 ${item.sourceMonth}）` : ''
  return `${item.subjectName} · ${item.itemTypeLabel || '正常计费'}${source} · ${item.lessonCount} 节 × ${formatYuan(item.unitPrice)}（单价快照）`
};

const deductionLeftText = (deduction: BillDeductionVO): string => {
  const source = deduction.sourceLessonDate ?? deduction.sourceMonth ?? '—'
  return `少上折价扣减 · ${deduction.subjectName} · 来源 ${source} · 少上 ${formatMinutes(deduction.shortMinutes)} / 计划 ${formatMinutes(deduction.plannedMinutes)}`
};
</script>

<template>
  <div class="bill-detail-block">
    <template v-if="bill.items?.length || bill.deductions?.length">
      <div v-for="item in bill.items ?? []" :key="`item-${item.id}`" class="exp-row">
        <span :class="item.itemType === 'PRIOR_MONTH' ? 'prior-text' : ''">{{ itemLeftText(item) }}</span>
        <span class="num">{{ formatYuan(item.subtotal) }}</span>
      </div>
      <div
        v-for="deduction in bill.deductions ?? []"
        :key="`deduction-${deduction.id}`"
        class="exp-row deduction-row"
      >
        <span>{{ deductionLeftText(deduction) }}</span>
        <span class="num">−{{ formatYuan(deduction.deductionAmount) }}</span>
      </div>
      <div class="exp-row total">
        <span>合计</span>
        <span class="num">{{ formatYuan(bill.totalAmount) }}</span>
      </div>
    </template>
    <div v-else class="empty-line">暂无明细</div>
  </div>
</template>

<style scoped>
.bill-detail-block {
  min-width: 0;
}
.prior-text {
  color: var(--el-color-warning-dark-2);
}
.deduction-row {
  color: var(--el-color-warning-dark-2);
}
</style>
