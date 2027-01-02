<script setup lang="ts">
import { computed } from 'vue'
import type { StudentStateResultVO } from '@/types/student'
import { formatYuan } from '@/utils/money'

/**
 * 退课结算结果（frontend-design §4.3.5 / 契约 §5.6 WithdrawSettlementVO 只读展示）：
 * 摘要 + 退费单 / 已取消收费单 / 重算收费单（保留未收）/ 未挂账退款 / 线下收取提示；空区块不渲染。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    studentName?: string
    result?: StudentStateResultVO | null
  }>(),
  {
    studentName: '',
    result: null,
  },
)

const settlement = computed(() => props.result?.settlement ?? null)

const summaryText = computed(() => {
  const result = props.result
  if (!result) return ''
  const voidPart = settlement.value ? `（作废 ${settlement.value.voidedLessonCount} 节）` : ''
  return `状态：${result.fromStatusLabel} → ${result.toStatusLabel} · 受影响课次 ${result.affectedLessonCount} 节${voidPart}`
})

const refundPendingText = computed(() => {
  const ids = settlement.value?.refundPendingIds ?? []
  if (ids.length === 0) return ''
  return `已生成未挂账退款 ${ids.length} 笔（#${ids.join('、#')}），可在工作台待办或「退费单」页处理`
})
</script>

<template>
  <el-dialog v-model="visible" title="退课结算结果" width="560px" :close-on-click-modal="false" append-to-body>
    <template v-if="result">
      <div class="hint-box withdraw-summary">
        <b v-if="studentName">{{ studentName }} · </b>{{ summaryText }}
      </div>
      <template v-if="settlement">
        <div v-if="settlement.refunds.length > 0" class="drawer-sec">
          <div class="drawer-sec-title">退费单</div>
          <div v-for="refund in settlement.refunds" :key="refund.refundId" class="result-row">
            {{ refund.billMonth }} 收费单 · {{ formatYuan(refund.totalAmount) }}（待退，退费单 #{{ refund.refundId }}）
          </div>
        </div>

        <div v-if="settlement.cancelledBillIds.length > 0" class="drawer-sec">
          <div class="drawer-sec-title">已取消收费单</div>
          <div v-for="billId in settlement.cancelledBillIds" :key="billId" class="result-row">
            收费单 #{{ billId }}（已取消）
          </div>
        </div>

        <div v-if="settlement.recalculatedBills.length > 0" class="drawer-sec">
          <div class="drawer-sec-title">重算收费单（保留未收）</div>
          <div v-for="bill in settlement.recalculatedBills" :key="bill.billId" class="result-block">
            <div class="result-row">
              {{ bill.month }} 收费单：原 {{ formatYuan(bill.oldTotalAmount) }} → 新 {{ formatYuan(bill.newTotalAmount) }}
            </div>
            <div v-for="item in bill.items" :key="item.id" class="result-sub">
              {{ item.subjectName }} {{ item.lessonCount }} 节 × {{ formatYuan(item.unitPrice) }}
            </div>
          </div>
        </div>

        <div v-if="refundPendingText" class="drawer-sec">
          <div class="drawer-sec-title">未挂账退款</div>
          <div class="result-row">{{ refundPendingText }}</div>
        </div>

        <div v-if="settlement.offlineCollectLessons.length > 0" class="drawer-sec">
          <div class="drawer-sec-title">线下收取提示</div>
          <div class="warn-box">
            <div class="warn-title">以下已上课次未绑定收费单，请按当前单价线下向家长收取，不进系统账务：</div>
            <div v-for="lesson in settlement.offlineCollectLessons" :key="lesson.lessonId" class="warn-row">
              {{ lesson.lessonDate }} {{ lesson.subjectName }} · {{ formatYuan(lesson.unitPrice) }}/节
            </div>
          </div>
        </div>
      </template>
    </template>
    <template #footer>
      <el-button type="primary" @click="visible = false">知道了</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.withdraw-summary {
  line-height: 1.7;
}
.result-row {
  font-size: 13px;
  color: var(--el-text-color-primary);
  line-height: 1.8;
}
.result-block + .result-block {
  margin-top: 6px;
}
.result-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
  padding-left: 12px;
}
.warn-box {
  background: var(--el-color-warning-light-9);
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: 4px;
  padding: 8px 10px;
  font-size: 12.5px;
  color: var(--el-color-warning-dark-2);
  line-height: 1.7;
}
.warn-title {
  font-weight: 500;
}
.warn-row {
  margin-top: 2px;
}
</style>
