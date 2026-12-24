<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { ActionRequestPhase, AgentActionVO } from '@/types/agent'
import { actionStatusLabel, agentErrorCopy, agentTimeMs, terminalActionCopy } from '@/utils/agent'
import { formatYuan } from '@/utils/money'

/**
 * 可执行动作卡（design-detail §10.5.3）。
 * 只有本卡的“确认执行”按钮才 emit confirm；聊天文字、关闭抽屉、取消按钮都不会确认。
 * 金额/日期/结果全部来自服务端结构，不提供任何编辑入口。
 */
const props = defineProps<{
  action: AgentActionVO
  confirmPhase: ActionRequestPhase
  cancelPhase: ActionRequestPhase
  nowMs?: number
}>()
const emit = defineEmits<{
  (e: 'confirm', actionId: number): void
  (e: 'cancel', actionId: number): void
  (e: 'retry-confirm', actionId: number): void
  (e: 'retry-cancel', actionId: number): void
  (e: 'refresh-action', actionId: number): void
  (e: 'reload-page'): void
}>()

const preview = computed(() => props.action.preview)
const isProposed = computed(() => props.action.status === 'PROPOSED')
const busy = computed(
  () =>
    props.confirmPhase === 'submitting' ||
    props.confirmPhase === 'uncertain' ||
    props.cancelPhase === 'submitting' ||
    props.cancelPhase === 'uncertain',
)
const terminal = computed(() => props.action.mode === 'EXECUTABLE' && props.action.status !== 'PROPOSED')
const expired = computed(() => {
  const ts = agentTimeMs(props.action.expiresAt)
  return Number.isFinite(ts) && ts <= (props.nowMs ?? Date.now())
})

// 本地同步锁：在父级把 confirmPhase 更新为 submitting 之前拦住双击/连点
const confirmLock = ref(false)
const cancelLock = ref(false)
watch(
  () => props.confirmPhase,
  (phase) => {
    if (phase !== 'submitting' && phase !== 'uncertain') confirmLock.value = false
  },
)
watch(
  () => props.cancelPhase,
  (phase) => {
    if (phase !== 'submitting' && phase !== 'uncertain') cancelLock.value = false
  },
)

function onConfirm(): void {
  if (confirmLock.value || busy.value) return
  if (expired.value) return
  if (!isProposed.value || !preview.value) return
  confirmLock.value = true
  emit('confirm', props.action.id)
}

function onCancel(): void {
  if (cancelLock.value || busy.value) return
  if (expired.value) return
  if (!isProposed.value) return
  cancelLock.value = true
  emit('cancel', props.action.id)
}

function onRetryConfirm(): void {
  if (confirmLock.value || busy.value) return
  if (!isProposed.value || !preview.value) return
  confirmLock.value = true
  emit('retry-confirm', props.action.id)
}

function onRetryCancel(): void {
  if (cancelLock.value || busy.value) return
  if (!isProposed.value) return
  cancelLock.value = true
  emit('retry-cancel', props.action.id)
}

function onReloadPage(): void {
  emit('reload-page')
}

function errorText(): string {
  if (props.action.errorMessage) return props.action.errorMessage
  if (props.action.errorCode) return agentErrorCopy(props.action.errorCode)
  return ''
}

function beforeText(value: string | null): string {
  return value === null || value === undefined || value === '' ? '—' : value
}
</script>

<template>
  <div class="agent-action-card" :data-action-id="action.id" :data-status="action.status">
    <div class="agent-card-head">
      <div class="agent-card-title">{{ preview?.title || action.kindLabel }}</div>
      <span class="agent-card-status" :data-status="action.status">{{ actionStatusLabel(action.status) }}</span>
    </div>
    <div v-if="preview" class="agent-card-summary">{{ preview.summary }}</div>
    <div class="agent-card-meta">
      <span>{{ action.kindLabel }}</span>
      <span v-if="preview"> · 目标：{{ preview.targetLabel }}</span>
      <span v-if="preview && preview.targetId !== null"> #{{ preview.targetId }}</span>
      <span v-if="preview && preview.targetType"> · {{ preview.targetType }}</span>
    </div>

    <template v-if="preview">
      <div v-if="preview.changes.length > 0" class="agent-card-section">
        <div class="agent-section-title">字段变更</div>
        <ul class="agent-changes">
          <li v-for="(change, index) in preview.changes" :key="`${change.field}-${index}`">
            <span class="agent-change-label">{{ change.label }}：</span>
            <span>{{ beforeText(change.before) }}</span>
            <span class="agent-arrow"> → </span>
            <span>{{ beforeText(change.after) }}</span>
          </li>
        </ul>
      </div>

      <div v-if="preview.impacts.length > 0" class="agent-card-section">
        <div class="agent-section-title">影响</div>
        <ul class="agent-impacts">
          <li v-for="(impact, index) in preview.impacts" :key="`${impact.type}-${index}`">
            <span class="agent-impact-label">{{ impact.label }}：</span>{{ impact.description }}
            <span v-if="impact.amountCents !== null"> · {{ formatYuan(impact.amountCents) }}</span>
            <span v-if="impact.count !== null"> · {{ impact.count }} 项</span>
            <span v-if="impact.month"> · {{ impact.month }}</span>
            <span v-if="impact.studentName"> · {{ impact.studentName }}</span>
          </li>
        </ul>
      </div>

      <div v-if="preview.warnings.length > 0" class="agent-card-section agent-warnings">
        <div class="agent-section-title">提醒</div>
        <ul>
          <li v-for="(warning, index) in preview.warnings" :key="index">{{ warning }}</li>
        </ul>
      </div>

      <!-- 排课预览 -->
      <div v-if="preview.schedule" class="agent-card-section agent-schedule-preview">
        <div class="agent-section-title">
          排课预览 · {{ preview.schedule.subjectName }} · {{ preview.schedule.month }}
        </div>
        <ul class="agent-schedule-items">
          <li v-for="item in preview.schedule.items" :key="item.clientId">
            <span class="agent-item-type">{{ item.typeLabel }}</span>
            <span v-if="item.studentName"> · {{ item.studentName }}</span>
            <span v-if="item.fromDate || item.fromSlotName">
              · {{ item.fromDate }} {{ item.fromSlotName }} →
            </span>
            <span v-if="item.date || item.slotName"> {{ item.date }} {{ item.slotName }}</span>
            <span> · {{ item.description }}</span>
            <span class="agent-item-state" :class="{ ok: item.executable, fail: !item.executable }">
              {{ item.executable ? '可保存' : '不可保存' }}
            </span>
          </li>
        </ul>
        <div v-if="preview.schedule.conflicts.length > 0" class="agent-conflicts">
          <div class="agent-sub-title">冲突（{{ preview.schedule.conflicts.length }}）</div>
          <ul>
            <li v-for="conflict in preview.schedule.conflicts" :key="`${conflict.clientId}-${conflict.reason}`">
              {{ conflict.reasonLabel }}<span v-if="conflict.date"> · {{ conflict.date }}</span>
              <span v-if="conflict.occupant">
                · 占用：{{ conflict.occupant.studentName }} {{ conflict.occupant.date }}
                {{ conflict.occupant.slotName }} {{ conflict.occupant.startTime }}-{{ conflict.occupant.endTime }}
              </span>
            </li>
          </ul>
        </div>
        <div v-if="preview.schedule.affectedBillMonths.length > 0" class="agent-affected-months">
          可能影响收费单月份：{{ preview.schedule.affectedBillMonths.join('、') }}
        </div>
      </div>

      <!-- 课次预览 -->
      <div v-if="preview.lesson" class="agent-card-section agent-lesson-preview">
        <div class="agent-section-title">课次预览 · {{ preview.lesson.studentName }} · {{ preview.lesson.subjectName }}</div>
        <div>{{ preview.lesson.date ?? '—' }} {{ preview.lesson.slotName }}</div>
        <div>
          状态：{{ preview.lesson.beforeStatusLabel }} → {{ preview.lesson.afterStatusLabel }}
        </div>
        <div>
          计划 {{ preview.lesson.plannedMinutes }} 分钟
          <span v-if="preview.lesson.actualMinutes !== null"> · 实上 {{ preview.lesson.actualMinutes }} 分钟</span>
          <span v-if="preview.lesson.shortMinutes !== null"> · 少上 {{ preview.lesson.shortMinutes }} 分钟</span>
        </div>
        <div v-if="preview.lesson.unitPrice !== null">
          单价 {{ formatYuan(preview.lesson.unitPrice) }}
          <span v-if="preview.lesson.deductionAmount !== null"> · 折价 {{ formatYuan(preview.lesson.deductionAmount) }}</span>
        </div>
        <ul v-if="preview.lesson.warnings.length > 0" class="agent-warnings">
          <li v-for="(warning, index) in preview.lesson.warnings" :key="index">{{ warning }}</li>
        </ul>
      </div>

      <!-- 收费单预览 -->
      <div v-if="preview.bill" class="agent-card-section agent-bill-preview">
        <div class="agent-section-title">收费单预览 · 账单 #{{ preview.bill.billId }}</div>
        <div>{{ preview.bill.studentName }} · {{ preview.bill.month }}</div>
        <div>明细合计 {{ formatYuan(preview.bill.itemsSubtotal) }} · 折价 {{ formatYuan(preview.bill.deductionTotal) }} · 应收 {{ formatYuan(preview.bill.totalAmount) }}</div>
        <div>状态：{{ preview.bill.beforeStatusLabel }} → {{ preview.bill.afterStatusLabel }}</div>
        <div>
          收款日期：{{ preview.bill.paidDate }}
          <span v-if="preview.bill.paidDateDefaulted" class="agent-default-date">（默认收款日期，服务端当天）</span>
        </div>
        <table v-if="preview.bill.items.length > 0" class="agent-bill-items">
          <thead>
            <tr>
              <th>类型</th>
              <th>月份</th>
              <th>节数</th>
              <th>单价</th>
              <th>小计</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, index) in preview.bill.items" :key="index">
              <td>{{ item.itemType === 'PRIOR_MONTH' ? '往月补计' : '正常' }}</td>
              <td>{{ item.sourceMonth }}</td>
              <td>{{ item.lessonCount }}</td>
              <td>{{ formatYuan(item.unitPrice) }}</td>
              <td>{{ formatYuan(item.subtotal) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>

    <!-- 操作区：只有 EXECUTABLE + PROPOSED + preview 才可确认 -->
    <div v-if="action.mode === 'EXECUTABLE' && isProposed && preview && expired" class="agent-card-expired">
      动作已过期，未写入，请重新发起预览
    </div>
    <div v-else-if="action.mode === 'EXECUTABLE' && isProposed && preview" class="agent-card-actions">
      <template v-if="confirmPhase === 'retryable'">
        <el-button class="agent-retry-confirm-btn" type="primary" size="small" :disabled="busy" @click="onRetryConfirm">
          重试同一动作
        </el-button>
      </template>
      <template v-else-if="cancelPhase === 'retryable'">
        <el-button class="agent-retry-cancel-btn" size="small" :disabled="busy" @click="onRetryCancel">
          重试取消
        </el-button>
      </template>
      <template v-else>
        <el-button
          class="agent-confirm-btn"
          type="primary"
          size="small"
          :loading="confirmPhase === 'submitting'"
          :disabled="busy"
          @click="onConfirm"
        >
          {{ confirmPhase === 'submitting' ? '确认中…' : confirmPhase === 'uncertain' ? '正在核对…' : '确认执行' }}
        </el-button>
        <el-button
          class="agent-cancel-btn"
          size="small"
          :loading="cancelPhase === 'submitting'"
          :disabled="busy"
          @click="onCancel"
        >
          {{ cancelPhase === 'submitting' ? '取消中…' : cancelPhase === 'uncertain' ? '正在核对…' : '取消' }}
        </el-button>
      </template>
      <span v-if="confirmPhase === 'uncertain' || cancelPhase === 'uncertain'" class="agent-verifying">
        确认结果暂未确定，正在核对
      </span>
    </div>
    <div v-else-if="action.mode === 'EXECUTABLE' && isProposed && !preview" class="agent-card-note">
      历史动作的预览内容已清理，无法再操作；请重新发起。
    </div>

    <!-- 终态提示 -->
    <div v-if="terminal" class="agent-card-terminal">
      <div v-if="terminalActionCopy(action.status)" class="agent-terminal-copy">
        {{ terminalActionCopy(action.status) }}
      </div>
      <div v-if="action.status === 'FAILED' && errorText()" class="agent-terminal-error">{{ errorText() }}</div>
      <div v-if="action.status === 'PARTIAL'" class="agent-terminal-copy">部分已保存、部分未保存，请核对下方结果。</div>

      <div v-if="action.result" class="agent-result">
        <div class="agent-result-summary">{{ action.result.summary }}</div>
        <ul v-if="action.result.fields.length > 0" class="agent-result-fields">
          <li v-for="(field, index) in action.result.fields" :key="index">
            <span class="agent-result-label">{{ field.label }}：</span>{{ field.value }}
          </li>
        </ul>
        <ul v-if="action.result.objects.length > 0" class="agent-result-objects">
          <li v-for="(object, index) in action.result.objects" :key="index">
            {{ object.label }}（{{ object.type }} #{{ object.id }}）
          </li>
        </ul>
        <div v-if="action.result.schedule" class="agent-result-schedule">
          <div class="agent-sub-title">已保存（{{ action.result.schedule.saved.length }}）</div>
          <ul>
            <li v-for="item in action.result.schedule.saved" :key="item.clientId">
              {{ item.type }} · 课次 {{ item.lessonId ?? '—' }}
              <span v-if="item.newLessonId !== null"> → 新生成 #{{ item.newLessonId }}</span>
            </li>
          </ul>
          <div class="agent-sub-title">冲突 / 未保存（{{ action.result.schedule.conflicts.length }}）</div>
          <ul>
            <li v-for="conflict in action.result.schedule.conflicts" :key="`${conflict.clientId}-${conflict.reason}`">
              {{ conflict.reasonLabel }}<span v-if="conflict.occupant"> · 占用：{{ conflict.occupant.studentName }} {{ conflict.occupant.lessonDate ?? '—' }} {{ conflict.occupant.slotName }}</span>
            </li>
          </ul>
          <div class="agent-sub-title">收费单（{{ action.result.schedule.bills.length }}）</div>
          <ul>
            <li v-for="bill in action.result.schedule.bills" :key="bill.billId">
              {{ bill.studentName }} · {{ bill.month }} · {{ bill.actionLabel }} · {{ formatYuan(bill.totalAmount) }} · {{ bill.status }}
            </li>
          </ul>
          <template v-if="action.result.schedule.deferredSummary">
            <div class="agent-sub-title">
              顺延待补：共 {{ action.result.schedule.deferredSummary.totalCount }}，已排
              {{ action.result.schedule.deferredSummary.placedCount }}，剩余
              {{ action.result.schedule.deferredSummary.leftCount }}
            </div>
            <ul>
              <li v-for="(item, index) in action.result.schedule.deferredSummary.items" :key="index">
                {{ item.studentName ?? '—' }} · {{ item.sourceMonth ?? '—' }} · {{ item.reasonLabel ?? item.outcome }}
              </li>
            </ul>
          </template>
        </div>
      </div>

      <div class="agent-result-refresh">
        <el-button class="agent-reload-page-btn" size="small" text type="primary" @click="onReloadPage">
          刷新当前页
        </el-button>
        <span class="agent-result-refresh-hint">页面不会自动刷新，确认结果以动作卡为准。</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.agent-action-card {
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  padding: 10px 12px;
  background: var(--el-bg-color);
  margin-bottom: 10px;
  font-size: 12.5px;
  line-height: 1.7;
}
.agent-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.agent-card-title {
  font-weight: 600;
  font-size: 13.5px;
  color: var(--el-text-color-primary);
}
.agent-card-status {
  flex: none;
  padding: 0 8px;
  border-radius: var(--el-border-radius-base);
  font-size: 11.5px;
  background: var(--el-fill-color);
  color: var(--el-text-color-regular);
}
.agent-card-status[data-status='SUCCEEDED'],
.agent-card-status[data-status='PARTIAL'] {
  color: var(--el-color-success);
  background: var(--el-color-success-light-9);
}
.agent-card-status[data-status='FAILED'],
.agent-card-status[data-status='STALE'],
.agent-card-status[data-status='EXPIRED'] {
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}
.agent-card-summary {
  margin-top: 4px;
  color: var(--el-text-color-primary);
}
.agent-card-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.agent-card-section {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-border-color-lighter);
}
.agent-section-title,
.agent-sub-title {
  font-weight: 600;
  color: var(--el-text-color-regular);
}
.agent-sub-title {
  margin-top: 6px;
  font-weight: 500;
}
.agent-changes,
.agent-impacts,
.agent-warnings,
.agent-schedule-items,
.agent-conflicts ul,
.agent-result-schedule ul,
.agent-result-fields,
.agent-result-objects {
  margin: 4px 0 0;
  padding-left: 18px;
}
.agent-warnings {
  color: var(--el-color-warning);
}
.agent-item-state.ok {
  color: var(--el-color-success);
}
.agent-item-state.fail {
  color: var(--el-color-danger);
}
.agent-affected-months {
  margin-top: 4px;
  color: var(--el-text-color-secondary);
}
.agent-default-date {
  color: var(--el-color-warning);
}
.agent-bill-items {
  width: 100%;
  margin-top: 6px;
  border-collapse: collapse;
  font-size: 12px;
}
.agent-bill-items th,
.agent-bill-items td {
  border: 1px solid var(--el-border-color-lighter);
  padding: 2px 4px;
  text-align: left;
}
.agent-card-actions {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.agent-verifying {
  color: var(--el-color-warning);
}
.agent-card-expired {
  margin-top: 8px;
  color: var(--el-color-warning);
}
.agent-card-note,
.agent-card-terminal {
  margin-top: 8px;
  color: var(--el-text-color-regular);
}
.agent-terminal-copy {
  color: var(--el-text-color-regular);
  font-weight: 500;
}
.agent-terminal-error {
  color: var(--el-color-danger);
}
.agent-result {
  margin-top: 6px;
  padding: 8px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
}
.agent-result-summary {
  font-weight: 600;
}
.agent-result-label {
  color: var(--el-text-color-secondary);
}
.agent-result-refresh {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 6px;
}
.agent-result-refresh-hint {
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
</style>
