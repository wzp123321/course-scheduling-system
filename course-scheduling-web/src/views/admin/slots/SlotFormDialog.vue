<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { createSlot, updateSlot } from '@/api/slot'
import type { SlotVO } from '@/types/slot'
import { formatMinutes } from '@/utils/duration'
import {
  applyServerErrors,
  clearServerError,
  slotEndTimeRule,
  slotNameRule,
  slotStartTimeRule,
} from '@/utils/form'
import { diffMinutes } from '@/utils/time'

/**
 * 时段模板新增 / 编辑弹窗（frontend-design §4.5.2 / 契约 §6.2、§6.3）：
 * 字段 name（必填 1–10）、startTime / endTime（HH:mm，结束晚于开始）；计划时长由服务端推导，前端仅预览。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    /** null = 新增；非空 = 编辑 */
    slot?: SlotVO | null
  }>(),
  {
    slot: null,
  },
)

const emit = defineEmits<{
  (e: 'saved', slot: SlotVO): void
}>()

interface SlotForm {
  name: string
  startTime: string
  endTime: string
}

const formRef = ref<FormInstance>()
const form = reactive<SlotForm>({ name: '', startTime: '', endTime: '' })
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const rules: FormRules = {
  name: [slotNameRule],
  startTime: [slotStartTimeRule],
  endTime: [slotEndTimeRule(() => form.startTime)],
}

/** 计划时长预览（分钟；结束不晚于开始时为 null，不展示） */
const previewMinutes = computed(() => {
  if (!form.startTime || !form.endTime) return null
  const diff = diffMinutes(form.startTime, form.endTime)
  return diff > 0 ? diff : null
})

function resetForm(): void {
  form.name = props.slot?.name ?? ''
  form.startTime = props.slot?.startTime ?? ''
  form.endTime = props.slot?.endTime ?? ''
  serverErrors.value = {}
  void nextTick(() => formRef.value?.clearValidate())
}

watch(
  [visible, () => props.slot],
  ([show]) => {
    if (show) resetForm()
  },
)

function clearErr(field: keyof SlotForm): void {
  clearServerError(serverErrors, field)
}

function onNameInput(): void {
  clearErr('name')
}

function onStartChange(): void {
  clearErr('startTime')
  // 开始时间变化后重新校验结束时间（结束须晚于开始）
  if (form.endTime) void formRef.value?.validateField('endTime').catch(() => undefined)
}

function onEndChange(): void {
  clearErr('endTime')
}

async function submit(): Promise<void> {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  const payload = {
    name: form.name.trim(),
    startTime: form.startTime,
    endTime: form.endTime,
  }
  const editing = props.slot
  submitting.value = true
  serverErrors.value = {}
  try {
    const res = editing ? await updateSlot(editing.id, payload) : await createSlot(payload)
    ElMessage.success(editing ? '已保存时段，已排课次保留原时间快照' : '已新增时段')
    emit('saved', res)
    visible.value = false
  } catch (err) {
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="slot ? '编辑时段' : '新增时段'"
    width="440px"
    :close-on-click-modal="false"
    append-to-body
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="84px" @submit.prevent="submit">
      <el-form-item label="时段名称" prop="name" :error="serverErrors.name">
        <el-input
          v-model="form.name"
          maxlength="10"
          show-word-limit
          clearable
          placeholder="如 上午"
          @input="onNameInput"
          @keyup.enter="submit"
        />
      </el-form-item>
      <el-form-item label="开始时间" prop="startTime" :error="serverErrors.startTime">
        <el-time-select
          v-model="form.startTime"
          start="07:00"
          step="00:30"
          end="22:00"
          placeholder="开始时间"
          style="width: 100%"
          @change="onStartChange"
        />
      </el-form-item>
      <el-form-item label="结束时间" prop="endTime" :error="serverErrors.endTime">
        <el-time-select
          v-model="form.endTime"
          start="07:30"
          step="00:30"
          end="22:30"
          placeholder="结束时间"
          style="width: 100%"
          @change="onEndChange"
        />
      </el-form-item>
    </el-form>
    <div v-if="previewMinutes !== null" class="hint-box" style="margin-bottom: 10px">
      计划时长：{{ previewMinutes }} 分钟（{{ formatMinutes(previewMinutes) }}）
    </div>
    <div class="cell-sub">只改名称与时间，不设停用；已排课次保留排课时的时间快照。</div>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>
