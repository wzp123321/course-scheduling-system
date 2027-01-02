<script setup lang="ts">
import { computed } from 'vue'
import { useEnumsStore } from '@/stores/enums'
import { formatYuan } from '@/utils/money'
import { shortDate } from '@/utils/date'
import type { ScheduleSaveResultVO } from '@/types/schedule'

/** 保存结果弹窗（frontend-design §4.6.9）：摘要 / 冲突 / 收费单 / 顺延汇总 */
const props = defineProps<{ modelValue: boolean; result: ScheduleSaveResultVO | null }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void }>()

const enums = useEnumsStore()
const summary = computed(() => ({
  saved: props.result?.saved.length ?? 0,
  conflicts: props.result?.conflicts.length ?? 0,
}))

const close = (): void => {
  emit('update:modelValue', false)
};
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="保存排课结果"
    width="560px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template v-if="result">
      <div class="task-tip" style="margin-bottom: 12px">
        成功保存 <b>{{ summary.saved }}</b> 项 · 冲突未保存 <b>{{ summary.conflicts }}</b> 项
      </div>

      <template v-if="result.conflicts.length">
        <div class="res-title">冲突清单</div>
        <div class="res-list">
          <div v-for="(conflict, index) in result.conflicts" :key="index" class="res-row">
            <el-tag type="danger" effect="light">{{ enums.labelOf('scheduleChangeType', conflict.type) }}</el-tag>
            <span>{{ conflict.reasonLabel || conflict.reason }}</span>
            <span v-if="conflict.occupant" class="muted">
              占用：{{ conflict.occupant.studentName }} {{ shortDate(conflict.occupant.lessonDate) }}
              {{ conflict.occupant.slotName }} {{ conflict.occupant.slotStart }}-{{ conflict.occupant.slotEnd }}
            </span>
            <span v-else-if="conflict.date" class="muted">
              {{ shortDate(conflict.date) }} 时段 {{ conflict.slotId }}
            </span>
          </div>
        </div>
      </template>

      <template v-if="result.bills.length">
        <div class="res-title">收费单</div>
        <div class="res-list">
          <div v-for="bill in result.bills" :key="bill.billId" class="res-row">
            <span>{{ bill.studentName }} · {{ bill.month }}</span>
            <el-tag :type="bill.action === 'SKIPPED_PAID' ? 'warning' : 'success'" effect="light">
              {{ bill.actionLabel || enums.labelOf('billGenerateAction', bill.action) }}
            </el-tag>
            <span class="num">{{ formatYuan(bill.totalAmount) }}</span>
            <span v-if="bill.action === 'SKIPPED_PAID'" class="skipped-tip">
              已收，新加课次并入下月收费单
            </span>
          </div>
        </div>
      </template>

      <template v-if="result.deferredSummary.totalCount > 0">
        <div class="res-title">顺延汇总</div>
        <div class="task-tip" style="margin-bottom: 8px">
          本次补 {{ result.deferredSummary.placedCount }} 节，还剩 {{ result.deferredSummary.leftCount }} 节未补
        </div>
        <div class="res-list">
          <div v-for="item in result.deferredSummary.items" :key="item.originLessonId" class="res-row">
            <el-tag
              :type="item.outcome === 'PLACED' ? 'success' : item.outcome === 'CONFLICT' ? 'danger' : 'info'"
                           effect="light"
            >
              {{ enums.labelOf('deferredOutcome', item.outcome) || item.outcome }}
            </el-tag>
            <span>{{ item.studentName }} · 原 {{ item.sourceMonth }}</span>
            <span v-if="item.outcome === 'PLACED'" class="muted">
              → {{ shortDate(item.date) }} 时段 {{ item.slotId }}
            </span>
            <span v-else-if="item.outcome === 'CONFLICT'" class="danger-text">
              {{ item.reasonLabel || item.reason }}
            </span>
            <span v-else class="muted">继续挂账</span>
          </div>
        </div>
      </template>
    </template>
    <template #footer>
      <el-button type="primary" @click="close">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.res-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  margin: 12px 0 6px;
}
.res-list {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  overflow: hidden;
}
.res-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 12.5px;
}
.res-row:last-child {
  border-bottom: none;
}
.skipped-tip {
  color: var(--el-color-warning-dark-2);
  font-size: 12px;
  flex-basis: 100%;
}
</style>
