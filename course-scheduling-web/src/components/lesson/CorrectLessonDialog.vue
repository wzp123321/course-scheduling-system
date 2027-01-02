<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import { correctLesson, correctLessonActual, getLesson } from '@/api/lesson'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionVO, LessonDetailVO, LessonListItemVO, LessonNoteInput } from '@/types/lesson'
import { applyServerErrors, clearServerError } from '@/utils/form'
import { formatMinutes, hoursToMinutes, minutesToHours } from '@/utils/duration'

/**
 * 后台纠错 · 改判为「部分上课」（frontend-design §4.7.2 / 契约 §7.4）：
 * 基于 OpConfirmDialog 扩展槽（实上时长 + 课后记录），备注与图片由 OpConfirmDialog 统一维护；
 * 打开时拉取详情回填 plannedMinutes 与既有 note，提交时按 §7.4 组 note（全空不传）。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    lesson?: LessonListItemVO | null
  }>(),
  { lesson: null },
)

const emit = defineEmits<{
  (e: 'success', action: LessonActionVO): void
}>()

const detail = ref<LessonDetailVO | null>(null)
const detailLoading = ref(false)
const submitting = ref(false)
const actualHours = ref<number | null>(null)
const content = ref('')
const homework = ref('')
const feedback = ref('')
const serverErrors = ref<Record<string, string>>({})

const plannedMinutes = computed(() => detail.value?.plannedMinutes ?? 0)
const actualMinutes = computed(() => (actualHours.value === null ? 0 : hoursToMinutes(actualHours.value)))
const valid = computed(() => actualMinutes.value >= 1 && actualMinutes.value < plannedMinutes.value)
const shortMinutes = computed(() => Math.max(0, plannedMinutes.value - actualMinutes.value))
const sourceStatus = computed(() => detail.value?.status ?? props.lesson?.status)
const isPartialAdjust = computed(() => sourceStatus.value === 'PARTIAL')
const usesActualCorrection = computed(
  () => sourceStatus.value === 'COMPLETED' || sourceStatus.value === 'PARTIAL',
)

const tipText = computed(() => {
  const l = props.lesson
  if (!l) return ''
  return `${l.studentName} · ${l.lessonDate ?? '—'} ${l.slotName} ${l.slotStart}-${l.slotEnd} · 计划 ${formatMinutes(plannedMinutes.value)}`
})

const previewText = computed(() => {
  if (usesActualCorrection.value) {
    return isPartialAdjust.value
      ? `少上 ${formatMinutes(shortMinutes.value)} · 折价将按新实上时长重新计算`
      : `少上 ${formatMinutes(shortMinutes.value)} · 折价按收费单快照计算，待后续收费单扣减`
  }
  return `少上 ${formatMinutes(shortMinutes.value)} · 折价按收费单快照计算，顺延待排一并撤销`
})

const resetForm = (): void => {
  detail.value = null
  actualHours.value = null
  content.value = ''
  homework.value = ''
  feedback.value = ''
  serverErrors.value = {}
};

const loadDetail = async (): Promise<void> => {
  const id = props.lesson?.id
  if (id === undefined || id === null) {
    detail.value = null
    return
  }
  detailLoading.value = true
  try {
    const res = await getLesson(id)
    detail.value = res
    content.value = res.note?.content ?? ''
    homework.value = res.note?.homework ?? ''
    feedback.value = res.note?.feedback ?? ''
    actualHours.value = res.status === 'PARTIAL' && res.actualMinutes
      ? minutesToHours(res.actualMinutes)
      : Math.max(0.5, minutesToHours(res.plannedMinutes) - 0.5)
  } catch {
    // 错误提示由请求层统一弹出；保持表单为空、禁用提交
    detail.value = null
  } finally {
    detailLoading.value = false
  }
};

watch(
  [visible, () => props.lesson?.id],
  ([show]) => {
    if (show) {
      resetForm()
      void loadDetail()
    }
  },
  { immediate: true },
)

const onInput = (field: string): void => {
  clearServerError(serverErrors, field)
};

/** 课后记录：仅保留非空 trim 字段；三项全空返回 null（不传 note） */
const buildNote = (): LessonNoteInput | null => {
  const note: LessonNoteInput = {}
  const c = content.value.trim()
  const h = homework.value.trim()
  const f = feedback.value.trim()
  if (c) note.content = c
  if (h) note.homework = h
  if (f) note.feedback = f
  return Object.keys(note).length > 0 ? note : null
};

const onConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const id = props.lesson?.id
  if (id === undefined || id === null || submitting.value || detailLoading.value || !detail.value) return
  if (!valid.value) {
    ElMessage.warning(`实上时长需大于 0 且小于计划时长 ${minutesToHours(plannedMinutes.value)} 小时`)
    return
  }
  const note = buildNote()
  submitting.value = true
  try {
    const request = usesActualCorrection.value ? correctLessonActual : correctLesson
    const res = await request(id, {
      targetStatus: 'PARTIAL',
      actualMinutes: actualMinutes.value,
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
      ...(note ? { note } : {}),
    })
    const success = isPartialAdjust.value
      ? '已调整实上时长，折价已重算'
      : usesActualCorrection.value
        ? '已改判为部分上课，折价待后续收费单扣减'
        : '已改判为部分上课，顺延待排已撤销'
    ElMessage.success(`${props.lesson?.studentName ?? ''} ${success}`)
    visible.value = false
    emit('success', res)
  } catch (err) {
    // 40001 回填到扩展字段；42207/42209/42210 由请求层提示，弹窗保持打开
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <OpConfirmDialog
    v-model="visible"
    :title="isPartialAdjust ? '调整实上时长' : '改判为「部分上课」'"
    width="560px"
    :ok-text="isPartialAdjust ? '保存调整' : '确认改判'"
    :loading="submitting || detailLoading"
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
        :disabled="submitting || detailLoading"
        style="width: 160px"
        @update:model-value="onInput('actualMinutes')"
      />
    </el-form-item>
    <div v-if="valid" class="hint-box correct-preview">{{ previewText }}</div>
    <div v-else class="warn-text correct-preview">
      实上时长需大于 0 且小于计划时长 {{ minutesToHours(plannedMinutes) }} 小时
    </div>

    <el-form-item label="课后记录（选填）" :error="serverErrors.content">
      <el-input
        v-model="content"
        type="textarea"
        :rows="3"
        :maxlength="500"
        show-word-limit
        clearable
        placeholder="这节课讲了什么"
        :disabled="submitting"
        @input="onInput('content')"
      />
    </el-form-item>
    <el-form-item label="作业（选填）" :error="serverErrors.homework">
      <el-input
        v-model="homework"
        :maxlength="200"
        show-word-limit
        clearable
        placeholder="布置的作业"
        :disabled="submitting"
        @input="onInput('homework')"
      />
    </el-form-item>
    <el-form-item label="反馈（选填）" :error="serverErrors.feedback">
      <el-input
        v-model="feedback"
        type="textarea"
        :rows="2"
        :maxlength="300"
        show-word-limit
        clearable
        placeholder="学生课堂表现"
        :disabled="submitting"
        @input="onInput('feedback')"
      />
    </el-form-item>
  </OpConfirmDialog>
</template>

<style scoped>
.correct-preview {
  margin-bottom: 14px;
  line-height: 1.7;
}
.warn-text {
  color: var(--el-color-warning);
}
</style>
