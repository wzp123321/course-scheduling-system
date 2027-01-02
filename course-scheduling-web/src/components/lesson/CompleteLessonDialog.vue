<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { backfillLesson, completeLesson } from '@/api/lesson'
import { ApiError } from '@/api/error'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionVO, LessonActionTarget, LessonNoteInput } from '@/types/lesson'
import { applyServerErrors, clearServerError } from '@/utils/form'
import { formatMinutes } from '@/utils/duration'

/**
 * 完成课次（frontend-design §4.9.7 / 契约 §7.3.1）：
 * 备注与图片由 OpConfirmDialog 统一维护；课后记录三项选填，全空时不传 note。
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
  /** 他端已操作 / 不可操作：父组件关闭弹窗并刷新全部面板 */
  (e: 'invalidated'): void
}>()

const content = ref('')
const homework = ref('')
const feedback = ref('')
const submitting = ref(false)
const serverErrors = ref<Record<string, string>>({})

const isBackfill = computed(() => props.mode === 'legacy-backfill')
const dialogTitle = computed(() => (isBackfill.value ? '历史补录完成' : '完成课次'))
const okText = computed(() => (isBackfill.value ? '确认补录完成' : '确认完成'))

const tipText = computed(() => {
  const l = props.lesson
  if (!l) return ''
  const base = `${l.studentName} · ${l.subjectName} · ${l.lessonDate ?? '—'} ${l.slotStart}-${l.slotEnd} · 计划 ${formatMinutes(l.plannedMinutes)}`
  return isBackfill.value ? `${base} · 历史遗留课次补录，不会修改已生成的历史收费单` : base
})

const resetForm = (): void => {
  content.value = ''
  homework.value = ''
  feedback.value = ''
  submitting.value = false
  serverErrors.value = {}
};

watch(visible, (show) => {
  if (show) resetForm()
})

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
  const l = props.lesson
  if (!l || submitting.value) return
  const note = buildNote()
  const body = {
    remark: payload.remark,
    attachmentIds: payload.attachmentIds,
    ...(note ? { note } : {}),
  }
  submitting.value = true
  try {
    const res = isBackfill.value
      ? await backfillLesson(l.lessonId, { targetStatus: 'COMPLETED', ...body })
      : await completeLesson(l.lessonId, body)
    ElMessage.success(`${isBackfill.value ? '历史补录完成' : '已完成'}：${l.studentName} · ${l.lessonDate ?? '—'}`)
    visible.value = false
    emit('success', res)
  } catch (err) {
    if (err instanceof ApiError && (err.code === 42201 || err.code === 42202)) {
      visible.value = false
      emit('invalidated')
      return
    }
    // 40001 回填课后记录字段；其他错误码由请求层统一提示，弹窗保持打开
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
    :loading="submitting"
    @confirm="onConfirm"
  >
    <template #hint>{{ tipText }}</template>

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
