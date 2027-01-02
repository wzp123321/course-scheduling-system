<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { backfillLesson, partialLesson } from '@/api/lesson'
import { ApiError } from '@/api/error'
import { getStudent } from '@/api/student'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionVO, LessonActionTarget } from '@/types/lesson'
import { applyServerErrors, clearServerError } from '@/utils/form'
import { formatMinutes, hoursToMinutes, minutesToHours } from '@/utils/duration'
import { formatYuan } from '@/utils/money'
import { estimateDeductionCents } from '@/views/workbench/workbenchLogic'

/**
 * 部分上课（frontend-design §4.9.8 / 契约 §7.3.2）：
 * 实上小时 → 分钟提交；少上时长与折价「≈」仅作提示，单价取当前学生该学科单价（取不到则不估算）。
 * 不传 note（课后记录可在课次管理补录）；备注与图片由 OpConfirmDialog 统一维护。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    lesson: LessonActionTarget | null
    mode?: 'normal' | 'legacy-backfill'
  }>(),
  { lesson: null, mode: 'normal' },
)

const emit = defineEmits<{
  (e: 'success', action: LessonActionVO): void
  (e: 'invalidated'): void
}>()

const actualHours = ref<number | null>(null)
const unitPriceCents = ref<number | null>(null)
const priceLoading = ref(false)
const submitting = ref(false)
const serverErrors = ref<Record<string, string>>({})

const isBackfill = computed(() => props.mode === 'legacy-backfill')
const dialogTitle = computed(() => (isBackfill.value ? '历史补录部分上课' : '部分上课'))
const okText = computed(() => (isBackfill.value ? '确认补录部分上课' : '确认部分上课'))

const plannedMinutes = computed(() => props.lesson?.plannedMinutes ?? 0)
const actualMinutes = computed(() => (actualHours.value === null ? 0 : hoursToMinutes(actualHours.value)))
const valid = computed(() => actualMinutes.value >= 1 && actualMinutes.value < plannedMinutes.value)
const shortMinutes = computed(() => Math.max(0, plannedMinutes.value - actualMinutes.value))
const estimateDeduction = computed(() =>
  estimateDeductionCents(shortMinutes.value, plannedMinutes.value, unitPriceCents.value),
)

const tipText = computed(() => {
  const l = props.lesson
  if (!l) return ''
  const base = `${l.studentName} · ${l.subjectName} · ${l.lessonDate ?? '—'} ${l.slotStart}-${l.slotEnd} · 计划 ${formatMinutes(l.plannedMinutes)}`
  return isBackfill.value ? `${base} · 历史遗留课次补录，不会修改已生成的历史收费单` : base
})

const previewText = computed(() => {
  const estimate = estimateDeduction.value
  const amountText = estimate !== null ? formatYuan(estimate) : '以提交后收费单为准'
  const basisText =
    estimate !== null
      ? `${shortMinutes.value} ÷ ${plannedMinutes.value} × ${formatYuan(unitPriceCents.value)}`
      : '按收费单单价快照'
  return `少上 ${formatMinutes(shortMinutes.value)} · 折价 ≈ ${amountText}（${basisText}）；折价在次月收费单扣减，若次月停课或退课无账单可挂则转未挂账退款。`
})

const resetForm = (): void => {
  actualHours.value = Math.max(0.5, minutesToHours(plannedMinutes.value) - 0.5)
  unitPriceCents.value = null
  priceLoading.value = false
  submitting.value = false
  serverErrors.value = {}
};

/** 当前单价仅用于「≈」估算；失败不阻塞填写（请求静默，避免与提交错误混淆） */
const loadUnitPrice = async (): Promise<void> => {
  const l = props.lesson
  if (!l) return
  unitPriceCents.value = null
  priceLoading.value = true
  try {
    const detail = await getStudent(l.studentId, { meta: { silentError: true } })
    unitPriceCents.value = detail.prices?.find((p) => p.subjectId === l.subjectId)?.unitPrice ?? null
  } catch {
    unitPriceCents.value = null
  } finally {
    priceLoading.value = false
  }
};

watch(
  [visible, () => props.lesson?.studentId, () => props.lesson?.subjectId],
  ([show]) => {
    if (show) {
      resetForm()
      void loadUnitPrice()
    }
  },
  { immediate: true },
)

const onInput = (field: string): void => {
  clearServerError(serverErrors, field)
};

const onConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const l = props.lesson
  if (!l || submitting.value || priceLoading.value) return
  if (!valid.value) {
    ElMessage.warning(`实上时长需大于 0 且小于计划时长 ${minutesToHours(plannedMinutes.value)} 小时`)
    return
  }
  submitting.value = true
  try {
    const res = isBackfill.value
      ? await backfillLesson(l.lessonId, {
          targetStatus: 'PARTIAL',
          actualMinutes: actualMinutes.value,
          remark: payload.remark,
          attachmentIds: payload.attachmentIds,
        })
      : await partialLesson(l.lessonId, {
          actualMinutes: actualMinutes.value,
          remark: payload.remark,
          attachmentIds: payload.attachmentIds,
        })
    ElMessage.success(
      `${isBackfill.value ? '历史补录部分上课' : '已记部分上课'}：实上 ${minutesToHours(actualMinutes.value)} 小时，少上 ${minutesToHours(shortMinutes.value)} 小时（折价将在次月收费单扣减）`,
    )
    visible.value = false
    emit('success', res)
  } catch (err) {
    if (err instanceof ApiError && (err.code === 42201 || err.code === 42202)) {
      visible.value = false
      emit('invalidated')
      return
    }
    // 40001 回填实上时长备注；42210（缺少单价）由请求层提示，弹窗保持打开
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <OpConfirmDialog
    v-model="visible"
    :title="dialogTitle"
    width="560px"
    :ok-text="okText"
    :require-remark="isBackfill"
    :loading="submitting || priceLoading"
    @confirm="onConfirm"
  >
    <template #hint>{{ tipText }}</template>

    <el-form-item label="实上时长（小时）" :error="serverErrors.actualMinutes">
      <el-input-number
        v-model="actualHours"
        :min="0.01"
        :step="0.5"
        :precision="2"
        controls-position="right"
        :disabled="submitting || priceLoading"
        style="width: 160px"
        @update:model-value="onInput('actualMinutes')"
      />
    </el-form-item>
    <div v-if="valid" class="hint-box partial-preview">{{ previewText }}</div>
    <div v-else class="warn-text partial-preview">
      实上时长需大于 0 且小于计划时长 {{ minutesToHours(plannedMinutes) }} 小时
    </div>
  </OpConfirmDialog>
</template>

<style scoped>
.partial-preview {
  margin-bottom: 8px;
  line-height: 1.7;
}
.warn-text {
  color: var(--el-color-warning);
}
</style>
