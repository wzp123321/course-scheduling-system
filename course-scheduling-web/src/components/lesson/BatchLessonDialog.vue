<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { batchLessons } from '@/api/lesson'
import { ApiError } from '@/api/error'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import { useDictsStore } from '@/stores/dicts'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonBatchResultVO } from '@/types/lesson'

/**
 * 批量办理：一次完成或请假多节课。服务端逐节复用既有规则并在同一事务内执行，
 * 任一节不满足可操作时间/状态时整批回滚，避免只成功一部分。
 */
const visible = defineModel<boolean>({ default: false })
const props = withDefaults(
  defineProps<{
    action?: 'COMPLETED' | 'LEAVE'
    lessonIds?: number[]
  }>(),
  { action: 'COMPLETED', lessonIds: () => [] },
)
const emit = defineEmits<{
  (e: 'success', result: LessonBatchResultVO): void
  (e: 'invalidated'): void
}>()

const dicts = useDictsStore()
const submitting = ref(false)
const reasonType = ref('')
const reasonDetail = ref('')
const reasonOptions = computed(() => dicts.options('attendance_reason'))
const isLeave = computed(() => props.action === 'LEAVE')
const title = computed(() => (isLeave.value ? '批量请假' : '批量完成'))
const okText = computed(() => (isLeave.value ? `确认请假（${props.lessonIds.length} 节）` : `确认完成（${props.lessonIds.length} 节）`))
const hint = computed(() =>
  isLeave.value
    ? `将 ${props.lessonIds.length} 节待上课统一置为请假，并分别生成顺延待补；请假原因共用。任一节不可办理时整批不生效。`
    : `将 ${props.lessonIds.length} 节待上课统一标记为已完成；任一节不可办理时整批不生效。`,
)

watch(visible, (show) => {
  if (!show) return
  reasonType.value = ''
  reasonDetail.value = ''
  submitting.value = false
  if (isLeave.value) void dicts.ensureLoaded()
})

const onConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  if (submitting.value || props.lessonIds.length === 0) return
  if (isLeave.value) {
    if (!reasonType.value) {
      ElMessage.warning('请选择请假原因')
      return
    }
    if (!reasonDetail.value.trim()) {
      ElMessage.warning('请填写原因说明')
      return
    }
  }
  submitting.value = true
  try {
    const res = await batchLessons({
      lessonIds: props.lessonIds,
      action: props.action,
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
      ...(isLeave.value
        ? { reasonType: reasonType.value, reasonDetail: reasonDetail.value.trim() }
        : {}),
    })
    ElMessage.success(
      isLeave.value
        ? `已批量请假 ${res.successCount} 节，顺延待补已生成`
        : `已批量完成 ${res.successCount} 节`,
    )
    visible.value = false
    emit('success', res)
  } catch (err) {
    if (err instanceof ApiError && (err.code === 42201 || err.code === 42202)) {
      visible.value = false
      emit('invalidated')
    }
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <OpConfirmDialog
    v-model="visible"
    :title="title"
    :ok-text="okText"
    :hint="hint"
    :loading="submitting"
    @confirm="onConfirm"
  >
    <template v-if="isLeave">
      <el-form-item label="请假原因类目（必填）">
        <el-select v-model="reasonType" placeholder="请选择原因类目" style="width: 100%">
          <el-option v-for="opt in reasonOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="原因说明（必填）">
        <el-input
          v-model="reasonDetail"
          type="textarea"
          :rows="3"
          :maxlength="500"
          show-word-limit
          placeholder="请具体说明原因"
        />
      </el-form-item>
    </template>
  </OpConfirmDialog>
</template>
