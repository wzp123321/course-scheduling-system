<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { backfillLesson, leaveLesson } from '@/api/lesson'
import { useDictsStore } from '@/stores/dicts'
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
    mode?: 'normal' | 'legacy-backfill'
  }>(),
  { lesson: null, mode: 'normal' },
)

const emit = defineEmits<{
  (e: 'success', action: LessonActionVO): void
  (e: 'invalidated'): void
}>()

const submitting = ref(false)
const dicts = useDictsStore()
const reasonType = ref('')
const reasonDetail = ref('')
const reasonOptions = computed(() => dicts.options('attendance_reason'))
const isBackfill = computed(() => props.mode === 'legacy-backfill')
const dialogTitle = computed(() => (isBackfill.value ? '历史补录请假' : '确认请假'))
const okText = computed(() => (isBackfill.value ? '确认补录请假' : '确认请假'))
watch(visible, (show) => {
  if (!show) return
  reasonType.value = ''
  reasonDetail.value = ''
  void dicts.ensureLoaded()
})

const hintText = computed(() => {
  const l = props.lesson
  if (!l) return ''
  const base = `${l.studentName} · ${l.lessonDate ?? '—'} ${l.slotName} ${l.slotStart}-${l.slotEnd}（计划 ${formatMinutes(l.plannedMinutes)}）：原课次置「请假」留痕，并挂一条顺延待补；下月排课时把顺延课拖入月历格子、保存确认后补上。已收费不重复收。`
  return isBackfill.value ? `${base} 历史遗留补录不会修改已生成的历史收费单。` : base
})

const onConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const l = props.lesson
  if (!l || submitting.value) return
  if (!reasonType.value) {
    ElMessage.warning('请选择请假原因')
    return
  }
  const detail = reasonDetail.value.trim()
  if (!detail) {
    ElMessage.warning('请填写原因说明')
    return
  }
  submitting.value = true
  try {
    const res = isBackfill.value
      ? await backfillLesson(l.lessonId, {
          targetStatus: 'LEAVE',
          reasonType: reasonType.value,
          reasonDetail: detail,
          remark: payload.remark,
          attachmentIds: payload.attachmentIds,
        })
      : await leaveLesson(l.lessonId, {
          reasonType: reasonType.value,
          reasonDetail: detail,
          remark: payload.remark,
          attachmentIds: payload.attachmentIds,
        })
    ElMessage.success(isBackfill.value ? '历史补录请假：原课次留痕，已挂顺延待补' : '已请假：原课次留痕，已挂顺延待补')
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
};
</script>

<template>
  <OpConfirmDialog
    v-model="visible"
    :title="dialogTitle"
    :ok-text="okText"
    :require-remark="isBackfill"
    :hint="hintText"
    :loading="submitting"
    @confirm="onConfirm"
  >
    <el-form-item label="原因类目（必填）">
      <el-select v-model="reasonType" placeholder="请选择原因类目" style="width: 100%">
        <el-option v-for="opt in reasonOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
    </el-form-item>
    <el-form-item label="原因说明（必填）">
      <el-input v-model="reasonDetail" type="textarea" :rows="3" :maxlength="500" show-word-limit placeholder="请具体说明原因" />
    </el-form-item>
  </OpConfirmDialog>
</template>
