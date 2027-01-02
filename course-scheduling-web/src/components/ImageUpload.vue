<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Close, Loading, Plus } from '@element-plus/icons-vue'
import type { UploadFile, UploadInstance, UploadRawFile } from 'element-plus'
import { uploadImage } from '@/api/file'
import { compressImageFile } from '@/utils/compressImage'
import type { UploadResultVO } from '@/types/common'

/**
 * 图片上传（frontend-design §3.6.2）：
 * 选择文件后立即调 POST /api/files/upload 取 id 与 url；v-model 为已上传的 UploadResultVO[]；
 * 业务提交时只传 attachmentIds（附件 id 列表）。单张 ≤ maxSizeMb（默认 5 MB），扩展名 jpg/jpeg/png/webp/gif。
 */
const props = withDefaults(
  defineProps<{
    modelValue?: UploadResultVO[]
    /** 最多上传张数（默认 3，契约 attachmentIds ≤ 3） */
    limit?: number
    disabled?: boolean
    /** 单张大小上限（MB），默认 5（契约 §12.1） */
    maxSizeMb?: number
    accept?: string
    tip?: string
  }>(),
  {
    modelValue: () => [],
    limit: 3,
    disabled: false,
    maxSizeMb: 5,
    accept: 'image/jpeg,image/png,image/webp,image/gif',
    tip: '',
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: UploadResultVO[]): void
  (e: 'uploading-change', value: boolean): void
}>()

const IMAGE_EXT_PATTERN = /\.(jpe?g|png|webp|gif)$/i

const uploadRef = ref<UploadInstance>()
const uploadingCount = ref(0)

/** 受控值（父组件未传时按空数组处理） */
const attachments = computed<UploadResultVO[]>(() => props.modelValue ?? [])
const previewList = computed(() => attachments.value.map((item) => item.url))
const isUploading = computed(() => uploadingCount.value > 0)
const canAddMore = computed(() => attachments.value.length + uploadingCount.value < props.limit)
const acceptHint = computed(() => `仅支持 jpg / jpeg / png / webp / gif 图片，单张不超过 ${props.maxSizeMb} MB`)

watch(isUploading, (value) => {
  emit('uploading-change', value)
})

const clearInput = (): void => {
  uploadRef.value?.clearFiles()
};

const removeAt = (index: number): void => {
  if (props.disabled) return
  emit(
    'update:modelValue',
    attachments.value.filter((_, i) => i !== index),
  )
};

const onFileChange = async (uploadFile: UploadFile): Promise<void> => {
  const raw = uploadFile.raw as UploadRawFile | undefined
  if (!raw) {
    clearInput()
    return
  }
  if (props.disabled) {
    clearInput()
    return
  }
  if (attachments.value.length + uploadingCount.value >= props.limit) {
    ElMessage.warning(`最多上传 ${props.limit} 张图片`)
    clearInput()
    return
  }
  const maxBytes = props.maxSizeMb * 1024 * 1024
  const extOk = IMAGE_EXT_PATTERN.test(raw.name)
  if (!extOk || raw.size <= 0 || raw.size > maxBytes) {
    ElMessage.warning(acceptHint.value)
    clearInput()
    return
  }

  uploadingCount.value += 1
  try {
    const res = await uploadImage(await compressImageFile(raw))
    const uploaded: UploadResultVO = {
      id: res.id,
      url: res.url,
      originalName: res.originalName,
      sizeBytes: res.sizeBytes,
    }
    // 上传期间数量可能变化（并发上传 / 外部清空）：仅在不超出上限时追加
    if (attachments.value.length < props.limit) {
      emit('update:modelValue', [...attachments.value, uploaded])
    }
  } catch {
    // 失败（如 40005 类型/大小不合规）由请求层统一 ElMessage.error 提示
  } finally {
    uploadingCount.value = Math.max(0, uploadingCount.value - 1)
    clearInput()
  }
};

/** 清空已上传列表（供父组件复用同一表单时调用） */
const clear = (): void => {
  clearInput()
  if (attachments.value.length > 0) emit('update:modelValue', [])
};

defineExpose({ clear })
</script>

<template>
  <div class="img-upload">
    <div class="img-upload-grid">
      <div v-for="(item, i) in attachments" :key="item.id" class="img-upload-item">
        <el-image
          :src="item.url"
          fit="cover"
          class="img-upload-thumb"
          :preview-src-list="previewList"
          :initial-index="i"
          preview-teleported
        />
        <button
          v-if="!disabled"
          type="button"
          class="img-upload-del"
          title="删除图片"
          aria-label="删除图片"
          @click="removeAt(i)"
        >
          <el-icon><Close /></el-icon>
        </button>
      </div>
      <div v-if="isUploading" class="img-upload-item img-upload-loading" aria-label="上传中">
        <el-icon class="is-loading"><Loading /></el-icon>
      </div>
      <el-upload
        v-if="!disabled && canAddMore"
        ref="uploadRef"
        class="img-upload-add"
        :auto-upload="false"
        :show-file-list="false"
        :accept="accept"
        :on-change="onFileChange"
      >
        <div class="img-upload-add-box" title="上传图片">
          <el-icon><Plus /></el-icon>
        </div>
      </el-upload>
    </div>
    <div v-if="tip || !disabled" class="img-upload-tip">{{ tip || `最多 ${limit} 张，单张不超过 ${maxSizeMb} MB` }}</div>
  </div>
</template>

<style scoped>
.img-upload {
  width: 100%;
}
.img-upload-grid {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.img-upload-item {
  position: relative;
  width: 84px;
  height: 84px;
  border-radius: 4px;
  overflow: hidden;
  flex-shrink: 0;
}
.img-upload-thumb {
  width: 84px;
  height: 84px;
  display: block;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
  cursor: pointer;
}
.img-upload-del {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 18px;
  height: 18px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: var(--wbv-mask-overlay);
  color: var(--el-color-white);
  font-size: var(--el-font-size-extra-small);
  line-height: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.img-upload-del:hover {
  background: var(--el-color-danger);
}
.img-upload-del .el-icon {
  font-size: var(--el-font-size-extra-small);
}
.img-upload-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--el-border-color-light);
  background: var(--el-fill-color-light);
  color: var(--el-color-primary);
  font-size: 20px;
}
.img-upload-add-box {
  width: 84px;
  height: 84px;
  border: 1px dashed var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-secondary);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  cursor: pointer;
  transition: border-color 0.15s, color 0.15s;
}
.img-upload-add-box:hover {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}
.img-upload-tip {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}
</style>
