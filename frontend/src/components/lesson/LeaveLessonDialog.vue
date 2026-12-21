<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { leaveLesson } from '@/api/lesson'
import { ApiError } from '@/api/error'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionVO, LessonActionTarget } from '@/types/lesson'
import { formatMinutes } from '@/utils/duration'

/**
 * 请假（frontend-design §4.9.2 / 契约 §7.3.3）：备注 + 图片由 OpConfirmDialog 维护。
 * 原课次置「请假」留痕并挂一条顺延待排，继承 billId，下月排课补上时不重复收费。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    lesson: LessonActionTarget | null
  }>(),
  { lesson: null },
)

const emit = defineEmits<{
  (e: 'success', action: LessonActionVO): void
  (e: 'invalidated'): void
}>()

const submitting = ref(false)

const hintText = computed(() => {
  const l = props.lesson
  if (!l) return ''
  return `${l.studentName} · ${l.lessonDate ?? '—'} ${l.slotName} ${l.slotStart}-${l.slotEnd}（计划 ${formatMinutes(l.plannedMinutes)}）：原课次置「请假」留痕，并挂一条顺延待补；下月排课时把顺延课拖入月历格子、保存确认后补上。已收费不重复收。`
})

async function onConfirm(payload: OpConfirmPayload): Promise<void> {
  const l = props.lesson
  if (!l || submitting.value) return
  submitting.value = true
  try {
    const res = await leaveLesson(l.lessonId, {
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
    })
    ElMessage.success('已请假：原课次留痕，已挂顺延待补')
    visible.value = false
    emit('success', res)
  } catch (err) {
    if (err instanceof ApiError && (err.code === 42201 || err.code === 42202)) {
      visible.value = false
      emit('invalidated')
      return
    }
    // 40001 等错误由请求层统一提示，弹窗保持打开（OpConfirmDialog 已维护备注与图片）
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <OpConfirmDialog
    v-model="visible"
    title="确认请假"
    ok-text="确认请假"
    :hint="hintText"
    :loading="submitting"
    @confirm="onConfirm"
  />
</template>
