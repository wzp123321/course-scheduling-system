<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import ImageUpload from './ImageUpload.vue'
import type { OpConfirmPayload, UploadResultVO } from '@/types/common'

/**
 * 通用「备注 + 图片」确认弹窗（frontend-design §3.6.1）。
 * 所有需要备注 + 图片的状态变更操作统一使用本组件：
 * 父组件负责调用 API、维护 loading，成功后关闭并刷新；图片先上传取 id，提交时回传 attachmentIds 与 remark。
 */
const props = withDefaults(
  defineProps<{
    modelValue: boolean
    title: string
    /** 顶部 .task-tip 提示文案（对象、影响说明） */
    hint?: string
    okText?: string
    cancelText?: string
    danger?: boolean
    width?: string
    /** 备注最大长度，默认 500（契约 remark ≤ 500） */
    remarkMaxlength?: number
    /** 最多图片数，默认 3（契约 attachmentIds ≤ 3） */
    maxImages?: number
    /** 为 true 时备注必填（默认选填） */
    requireRemark?: boolean
    /** 提交中：主按钮 loading，禁用取消与关闭 */
    loading?: boolean
  }>(),
  {
    hint: '',
    okText: '确认',
    cancelText: '取消',
    danger: false,
    width: '440px',
    remarkMaxlength: 500,
    maxImages: 3,
    requireRemark: false,
    loading: false,
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'confirm', payload: OpConfirmPayload): void
}>()

const remark = ref('')
const attachments = ref<UploadResultVO[]>([])

const remarkLabel = computed(() => (props.requireRemark ? '备注（必填）' : '备注（选填）'))

/** 清空备注与图片 */
const reset = (): void => {
  remark.value = ''
  attachments.value = []
};

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) reset()
  },
)

const onVisibleChange = (visible: boolean): void => {
  if (!visible && props.loading) return
  emit('update:modelValue', visible)
};

const onCancel = (): void => {
  if (props.loading) return
  emit('update:modelValue', false)
};

const onConfirm = (): void => {
  if (props.loading) return
  const text = remark.value.trim()
  if (props.requireRemark && text === '') {
    ElMessage.warning('请填写备注')
    return
  }
  const list: UploadResultVO[] = attachments.value.map((item) => ({ ...item }))
  emit('confirm', {
    remark: text,
    attachments: list,
    attachmentIds: list.map((item) => item.id),
  })
};

defineExpose({ reset })
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    :width="width"
    :close-on-click-modal="!loading"
    :close-on-press-escape="!loading"
    :show-close="!loading"
    append-to-body
    @update:model-value="onVisibleChange"
  >
    <div v-if="$slots.hint || hint" class="task-tip op-confirm-hint">
      <slot name="hint">{{ hint }}</slot>
    </div>
    <el-form label-position="top" @submit.prevent="onConfirm">
      <!-- 扩展字段区（渲染在备注之前；如收款日期、到账日期、复课单价表） -->
      <slot :remark="remark" :attachments="attachments" />
      <el-form-item :label="remarkLabel">
        <el-input
          v-model="remark"
          type="textarea"
          :rows="2"
          :maxlength="remarkMaxlength"
          show-word-limit
          clearable
          placeholder="留一句说明，方便以后查"
        />
      </el-form-item>
      <el-form-item label="图片（选填）">
        <ImageUpload v-model="attachments" :limit="maxImages" :disabled="loading" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="loading" @click="onCancel">{{ cancelText }}</el-button>
      <el-button :type="danger ? 'danger' : 'primary'" :loading="loading" @click="onConfirm">{{ okText }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.op-confirm-hint {
  margin-bottom: 14px;
}
</style>
