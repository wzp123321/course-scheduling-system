<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { ActionRequestPhase, AgentActionVO, AgentImpactVO, AgentScheduleConflictVO } from '@/types/agent'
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

function statusTagType(status: string): 'success' | 'danger' | 'info' {
  if (status === 'SUCCEEDED' || status === 'PARTIAL') return 'success'
  if (status === 'FAILED' || status === 'STALE' || status === 'EXPIRED' || status === 'CANCELLED') return 'danger'
  return 'info'
}

function terminalAlertType(status: string): 'success' | 'warning' | 'error' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'PARTIAL') return 'warning'
  return 'error'
}

function impactDetail(impact: AgentImpactVO): string {
  const parts = [impact.description]
  if (impact.amountCents !== null) parts.push(formatYuan(impact.amountCents))
  if (impact.count !== null) parts.push(`${impact.count} 项`)
  if (impact.month) parts.push(impact.month)
  if (impact.studentName) parts.push(impact.studentName)
  return parts.join(' · ')
}

function conflictDetail(conflict: AgentScheduleConflictVO): string {
  const parts = [conflict.reasonLabel]
  if (conflict.date) parts.push(conflict.date)
  if (conflict.occupant) {
    const o = conflict.occupant
    parts.push(`占用：${o.studentName} ${o.date} ${o.slotName} ${o.startTime ?? ''}-${o.endTime ?? ''}`)
  }
  return parts.join(' · ')
}
</script>

<template>
  <el-card
    class="agent-action-card"
    shadow="never"
    :data-action-id="action.id"
    :data-status="action.status"
  >
    <template #header>
      <div class="agent-card-head">
        <span class="agent-card-title">{{ preview?.title || action.kindLabel }}</span>
        <el-tag
          class="agent-card-status"
          :data-status="action.status"
          size="small"
          effect="plain"
          :type="statusTagType(action.status)"
        >
          {{ actionStatusLabel(action.status) }}
        </el-tag>
      </div>
    </template>

    <div class="agent-card-body">
      <div v-if="preview" class="agent-card-summary">{{ preview.summary }}</div>
      <div class="agent-card-meta">
        <el-tag size="small" type="info" effect="plain">{{ action.kindLabel }}</el-tag>
        <el-tag v-if="preview" size="small" type="info" effect="plain">
          目标：{{ preview.targetLabel }}<template v-if="preview.targetId !== null"> #{{ preview.targetId }}</template>
        </el-tag>
        <el-tag v-if="preview && preview.targetType" size="small" type="info" effect="plain">
          {{ preview.targetType }}
        </el-tag>
      </div>

      <template v-if="preview">
        <div v-if="preview.changes.length > 0" class="agent-card-section">
          <div class="agent-section-title">字段变更</div>
          <el-table :data="preview.changes" border size="small" class="agent-ep-table">
            <el-table-column prop="label" label="字段" min-width="80" />
            <el-table-column label="变更前" min-width="70">
              <template #default="{ row }">{{ beforeText(row.before) }}</template>
            </el-table-column>
            <el-table-column label="变更后" min-width="70">
              <template #default="{ row }">{{ beforeText(row.after) }}</template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="preview.impacts.length > 0" class="agent-card-section">
          <div class="agent-section-title">影响</div>
          <el-table :data="preview.impacts" border size="small" class="agent-ep-table">
            <el-table-column prop="label" label="项目" min-width="76" />
            <el-table-column label="说明" min-width="140">
              <template #default="{ row }">{{ impactDetail(row) }}</template>
            </el-table-column>
          </el-table>
        </div>

        <el-alert
          v-if="preview.warnings.length > 0"
          class="agent-card-warning"
          type="warning"
          :closable="false"
          show-icon
        >
          <template #title>
            <div class="agent-section-title">提醒</div>
            <ul class="agent-alert-list">
              <li v-for="(warning, index) in preview.warnings" :key="index">{{ warning }}</li>
            </ul>
          </template>
        </el-alert>

        <!-- 排课预览 -->
        <div v-if="preview.schedule" class="agent-card-section agent-schedule-preview">
          <div class="agent-section-title">
            排课预览 · {{ preview.schedule.subjectName }} · {{ preview.schedule.month }}
          </div>
          <el-table :data="preview.schedule.items" border stripe size="small" class="agent-ep-table">
            <el-table-column prop="typeLabel" label="类型" min-width="66" />
            <el-table-column label="学生" min-width="70">
              <template #default="{ row }">{{ row.studentName || '—' }}</template>
            </el-table-column>
            <el-table-column label="原时间" min-width="90">
              <template #default="{ row }">{{ [row.fromDate, row.fromSlotName].filter(Boolean).join(' ') || '—' }}</template>
            </el-table-column>
            <el-table-column label="新时间" min-width="90">
              <template #default="{ row }">{{ [row.date, row.slotName].filter(Boolean).join(' ') || '—' }}</template>
            </el-table-column>
            <el-table-column prop="description" label="说明" min-width="110" />
            <el-table-column label="状态" width="76">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="row.executable ? 'success' : 'danger'">
                  {{ row.executable ? '可保存' : '不可保存' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="preview.schedule.conflicts.length > 0" class="agent-conflicts">
            <div class="agent-sub-title">冲突（{{ preview.schedule.conflicts.length }}）</div>
            <el-table :data="preview.schedule.conflicts" border size="small" class="agent-ep-table">
              <el-table-column label="原因" min-width="160">
                <template #default="{ row }">{{ conflictDetail(row) }}</template>
              </el-table-column>
            </el-table>
          </div>
          <div v-if="preview.schedule.affectedBillMonths.length > 0" class="agent-affected-months">
            可能影响收费单月份：{{ preview.schedule.affectedBillMonths.join('、') }}
          </div>
        </div>

        <!-- 课次预览 -->
        <div v-if="preview.lesson" class="agent-card-section agent-lesson-preview">
          <div class="agent-section-title">课次预览 · {{ preview.lesson.studentName }} · {{ preview.lesson.subjectName }}</div>
          <el-descriptions :column="2" border size="small" class="agent-ep-desc">
            <el-descriptions-item label="时间">
              {{ preview.lesson.date ?? '—' }} {{ preview.lesson.slotName }}
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              {{ preview.lesson.beforeStatusLabel }} → {{ preview.lesson.afterStatusLabel }}
            </el-descriptions-item>
            <el-descriptions-item label="时长">
              计划 {{ preview.lesson.plannedMinutes }} 分钟
              <template v-if="preview.lesson.actualMinutes !== null"> · 实上 {{ preview.lesson.actualMinutes }} 分钟</template>
              <template v-if="preview.lesson.shortMinutes !== null"> · 少上 {{ preview.lesson.shortMinutes }} 分钟</template>
            </el-descriptions-item>
            <el-descriptions-item label="费用">
              <template v-if="preview.lesson.unitPrice !== null">
                单价 {{ formatYuan(preview.lesson.unitPrice) }}
                <template v-if="preview.lesson.deductionAmount !== null"> · 折价 {{ formatYuan(preview.lesson.deductionAmount) }}</template>
              </template>
              <template v-else>—</template>
            </el-descriptions-item>
          </el-descriptions>
          <el-alert
            v-if="preview.lesson.warnings.length > 0"
            class="agent-card-warning"
            type="warning"
            :closable="false"
            show-icon
          >
            <template #title>
              <ul class="agent-alert-list">
                <li v-for="(warning, index) in preview.lesson.warnings" :key="index">{{ warning }}</li>
              </ul>
            </template>
          </el-alert>
        </div>

        <!-- 收费单预览 -->
        <div v-if="preview.bill" class="agent-card-section agent-bill-preview">
          <div class="agent-section-title">收费单预览 · 账单 #{{ preview.bill.billId }}</div>
          <el-descriptions :column="2" border size="small" class="agent-ep-desc">
            <el-descriptions-item label="学生">{{ preview.bill.studentName }}</el-descriptions-item>
            <el-descriptions-item label="月份">{{ preview.bill.month }}</el-descriptions-item>
            <el-descriptions-item label="明细合计">{{ formatYuan(preview.bill.itemsSubtotal) }}</el-descriptions-item>
            <el-descriptions-item label="折价">{{ formatYuan(preview.bill.deductionTotal) }}</el-descriptions-item>
            <el-descriptions-item label="应收">{{ formatYuan(preview.bill.totalAmount) }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              {{ preview.bill.beforeStatusLabel }} → {{ preview.bill.afterStatusLabel }}
            </el-descriptions-item>
            <el-descriptions-item label="收款日期" :span="2">
              {{ preview.bill.paidDate }}
              <span v-if="preview.bill.paidDateDefaulted" class="agent-default-date">（默认收款日期，服务端当天）</span>
            </el-descriptions-item>
          </el-descriptions>
          <el-table
            v-if="preview.bill.items.length > 0"
            :data="preview.bill.items"
            border
            size="small"
            class="agent-ep-table agent-bill-items"
          >
            <el-table-column label="类型" min-width="70">
              <template #default="{ row }">{{ row.itemType === 'PRIOR_MONTH' ? '往月补计' : '正常' }}</template>
            </el-table-column>
            <el-table-column prop="sourceMonth" label="月份" min-width="68" />
            <el-table-column prop="lessonCount" label="节数" width="56" />
            <el-table-column label="单价" min-width="66">
              <template #default="{ row }">{{ formatYuan(row.unitPrice) }}</template>
            </el-table-column>
            <el-table-column label="小计" min-width="66">
              <template #default="{ row }">{{ formatYuan(row.subtotal) }}</template>
            </el-table-column>
          </el-table>
        </div>
      </template>

      <!-- 操作区：只有 EXECUTABLE + PROPOSED + preview 才可确认 -->
      <el-alert
        v-if="action.mode === 'EXECUTABLE' && isProposed && preview && expired"
        class="agent-card-expired"
        type="warning"
        :closable="false"
        title="动作已过期，未写入，请重新发起预览"
      />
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
      <p v-else-if="action.mode === 'EXECUTABLE' && isProposed && !preview" class="agent-card-note">
        历史动作的预览内容已清理，无法再操作；请重新发起。
      </p>

      <!-- 终态提示 -->
      <el-alert
        v-if="terminal"
        class="agent-card-terminal"
        :type="terminalAlertType(action.status)"
        :closable="false"
        show-icon
      >
        <template #title>
          <div v-if="terminalActionCopy(action.status)" class="agent-terminal-copy">
            {{ terminalActionCopy(action.status) }}
          </div>
          <div v-if="action.status === 'FAILED' && errorText()" class="agent-terminal-error">{{ errorText() }}</div>
          <div v-if="action.status === 'PARTIAL'" class="agent-terminal-copy">部分已保存、部分未保存，请核对下方结果。</div>
        </template>
      </el-alert>

      <div v-if="terminal && action.result" class="agent-result">
        <div class="agent-result-summary">{{ action.result.summary }}</div>
        <el-descriptions v-if="action.result.fields.length > 0" :column="1" border size="small" class="agent-ep-desc">
          <el-descriptions-item v-for="(field, index) in action.result.fields" :key="index" :label="`${field.label}：`">
            {{ field.value }}
          </el-descriptions-item>
        </el-descriptions>
        <div v-if="action.result.objects.length > 0" class="agent-result-tags">
          <el-tag v-for="(object, index) in action.result.objects" :key="index" size="small" effect="plain">
            {{ object.label }}（{{ object.type }} #{{ object.id }}）
          </el-tag>
        </div>

        <template v-if="action.result.schedule">
          <div class="agent-sub-title">已保存（{{ action.result.schedule.saved.length }}）</div>
          <el-table
            v-if="action.result.schedule.saved.length > 0"
            :data="action.result.schedule.saved"
            border
            size="small"
            class="agent-ep-table"
          >
            <el-table-column prop="type" label="类型" min-width="70" />
            <el-table-column label="课次" min-width="80">
              <template #default="{ row }">课次 {{ row.lessonId ?? '—' }}</template>
            </el-table-column>
            <el-table-column label="新生成" min-width="76">
              <template #default="{ row }">{{ row.newLessonId !== null ? `#${row.newLessonId}` : '—' }}</template>
            </el-table-column>
          </el-table>

          <div class="agent-sub-title">冲突 / 未保存（{{ action.result.schedule.conflicts.length }}）</div>
          <el-table
            v-if="action.result.schedule.conflicts.length > 0"
            :data="action.result.schedule.conflicts"
            border
            size="small"
            class="agent-ep-table"
          >
            <el-table-column label="原因" min-width="160">
              <template #default="{ row }">
                {{ row.reasonLabel }}<template v-if="row.occupant"> · 占用：{{ row.occupant.studentName ?? '' }} {{ row.occupant.lessonDate ?? '—' }} {{ row.occupant.slotName ?? '' }}</template>
              </template>
            </el-table-column>
          </el-table>

          <div class="agent-sub-title">收费单（{{ action.result.schedule.bills.length }}）</div>
          <el-table
            v-if="action.result.schedule.bills.length > 0"
            :data="action.result.schedule.bills"
            border
            size="small"
            class="agent-ep-table"
          >
            <el-table-column label="收费单" min-width="160">
              <template #default="{ row }">
                {{ row.studentName }} · {{ row.month }} · {{ row.actionLabel }} · {{ formatYuan(row.totalAmount) }} · {{ row.status }}
              </template>
            </el-table-column>
          </el-table>

          <template v-if="action.result.schedule.deferredSummary">
            <div class="agent-sub-title">
              顺延待补：共 {{ action.result.schedule.deferredSummary.totalCount }}，已排
              {{ action.result.schedule.deferredSummary.placedCount }}，剩余
              {{ action.result.schedule.deferredSummary.leftCount }}
            </div>
            <el-table
              v-if="action.result.schedule.deferredSummary.items.length > 0"
              :data="action.result.schedule.deferredSummary.items"
              border
              size="small"
              class="agent-ep-table"
            >
              <el-table-column label="明细" min-width="160">
                <template #default="{ row }">
                  {{ row.studentName ?? '—' }} · {{ row.sourceMonth ?? '—' }} · {{ row.reasonLabel ?? row.outcome }}
                </template>
              </el-table-column>
            </el-table>
          </template>
        </template>
      </div>

      <div v-if="terminal && action.result" class="agent-result-refresh">
        <el-button class="agent-reload-page-btn" size="small" text type="primary" @click="onReloadPage">
          刷新当前页
        </el-button>
        <span class="agent-result-refresh-hint">页面不会自动刷新，确认结果以动作卡为准。</span>
      </div>
    </div>
  </el-card>
</template>

<style scoped>
.agent-action-card {
  margin-bottom: 10px;
  font-size: 12.5px;
  line-height: 1.6;
}
.agent-action-card :deep(.el-card__header) {
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.agent-action-card :deep(.el-card__body) {
  padding: 10px 12px;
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
.agent-card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.agent-card-summary {
  margin-top: 6px;
  color: var(--el-text-color-primary);
}
.agent-card-section {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-border-color-lighter);
}
.agent-section-title,
.agent-sub-title {
  font-weight: 600;
  color: var(--el-text-color-regular);
  margin-bottom: 6px;
}
.agent-sub-title {
  margin-top: 8px;
  font-weight: 500;
}
.agent-ep-table {
  width: 100%;
  font-size: 12px;
}
.agent-ep-desc {
  width: 100%;
  margin-top: 6px;
}
.agent-card-warning,
.agent-card-terminal {
  margin-top: 8px;
}
.agent-alert-list {
  margin: 2px 0 0;
  padding-left: 16px;
}
.agent-conflicts,
.agent-affected-months {
  margin-top: 6px;
}
.agent-affected-months {
  color: var(--el-text-color-secondary);
}
.agent-default-date {
  color: var(--el-color-warning);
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
}
.agent-card-note {
  margin: 8px 0 0;
  color: var(--el-text-color-secondary);
}
.agent-terminal-copy {
  font-weight: 500;
}
.agent-terminal-error {
  color: var(--el-color-danger);
}
.agent-result {
  margin-top: 8px;
  padding: 8px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
}
.agent-result-summary {
  font-weight: 600;
  margin-bottom: 6px;
}
.agent-result-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.agent-result-refresh {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}
.agent-result-refresh-hint {
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
</style>
