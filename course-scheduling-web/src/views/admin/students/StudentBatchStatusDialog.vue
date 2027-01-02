<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import { batchUpdateStudentStatus } from '@/api/student'
import { useDictsStore } from '@/stores/dicts'
import type { OpConfirmPayload } from '@/types/common'
import type {
  StudentBatchStatusAction,
  StudentListItemVO,
  StudentStateReq,
} from '@/types/student'

/**
 * 学生批量状态调整：暂停/恢复/结课共用一个确认弹窗。
 * 暂停须填写暂停原因类目与说明；结课、恢复沿用备注+图片。
 */
const visible = defineModel<boolean>({ default: false })
const props = withDefaults(
  defineProps<{
    students?: StudentListItemVO[]
    action?: StudentBatchStatusAction | null
  }>(),
  { students: () => [], action: null },
)
const emit = defineEmits<{ done: [count: number] }>()

const dicts = useDictsStore()
const reasonType = ref('')
const reasonDetail = ref('')
const submitting = ref(false)
const reasonOptions = computed(() => dicts.options('attendance_reason'))

const config = computed(() => {
  const count = props.students.length
  switch (props.action) {
    case 'pause':
      return {
        label: '暂停',
        okText: '确认暂停',
        hint: `${count} 名学生 · 未上课次标记暂停待排，费用不退；恢复后作为顺延补上`,
        danger: false,
      }
    case 'resume':
      return {
        label: '恢复',
        okText: '确认恢复',
        hint: `${count} 名学生 · 暂停待排课次转入顺延待补，下月排课时补上；原收费单不重复收`,
        danger: false,
      }
    case 'close':
      return {
        label: '结课',
        okText: '确认结课',
        hint: `${count} 名学生 · 名下课程同步结课，后续不再排课`,
        danger: false,
      }
    default:
      return null
  }
})

watch(
  [visible, () => props.action],
  ([show]) => {
    if (show) {
      reasonType.value = ''
      reasonDetail.value = ''
      if (props.action === 'pause') void dicts.ensureLoaded()
    }
  },
)

const onConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const action = props.action
  if (!action || submitting.value) return
  const ids = props.students.map((student) => student.id)
  if (ids.length === 0) return

  let reason: Pick<StudentStateReq, 'reasonType' | 'reasonDetail'> = {}
  if (action === 'pause') {
    const detail = reasonDetail.value.trim()
    if (!reasonType.value) {
      ElMessage.warning('请选择暂停原因类目')
      return
    }
    if (!detail) {
      ElMessage.warning('请填写原因说明')
      return
    }
    reason = { reasonType: reasonType.value, reasonDetail: detail }
  }

  submitting.value = true
  try {
    const result = await batchUpdateStudentStatus({
      studentIds: ids,
      action,
      ...reason,
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
    })
    ElMessage.success(`已为 ${result.count} 名学生办理${config.value?.label ?? ''}`)
    visible.value = false
    emit('done', result.count)
  } catch {
    // 错误由请求层统一提示，弹窗保持打开
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <OpConfirmDialog
    v-if="config"
    v-model="visible"
    :title="`批量${config.label}`"
    :hint="config.hint"
    :ok-text="config.okText"
    :danger="config.danger"
    :loading="submitting"
    @confirm="onConfirm"
  >
    <template v-if="action === 'pause'">
      <el-form-item label="暂停原因类目（必填）">
        <el-select v-model="reasonType" placeholder="请选择原因类目" style="width: 100%" :disabled="submitting">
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
          :disabled="submitting"
        />
      </el-form-item>
    </template>
  </OpConfirmDialog>
</template>
