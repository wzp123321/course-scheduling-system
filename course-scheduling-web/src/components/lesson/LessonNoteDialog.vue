<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createLessonNote, getLesson, updateLessonNote } from '@/api/lesson'
import { ApiError } from '@/api/error'
import type { LessonDetailVO, LessonNoteVO } from '@/types/lesson'
import { applyServerErrors, clearServerError } from '@/utils/form'

/**
 * 课后记录补录 / 修改（frontend-design §4.7.3 / 契约 §7.5）：
 * 打开时按详情是否已有 note 决定 create(POST) / edit(PUT)；三项选填但至少一项非空；
 * 本弹窗只维护课后记录三项，无备注 / 图片（与完成 / 纠错弹窗区分）。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    lessonId?: number | null
  }>(),
  { lessonId: null },
)

const emit = defineEmits<{
  (e: 'saved', note: LessonNoteVO): void
}>()

type Mode = 'create' | 'edit'

const mode = ref<Mode>('create')
const detail = ref<LessonDetailVO | null>(null)
const loading = ref(false)
const submitting = ref(false)
const content = ref('')
const homework = ref('')
const feedback = ref('')
const serverErrors = ref<Record<string, string>>({})

const tipText = computed(() => {
  const d = detail.value
  if (!d) return ''
  return `${d.studentName} · ${d.lessonDate ?? '—'} ${d.slotName} ${d.slotStart}-${d.slotEnd}`
})

const onInput = (field: string): void => {
  clearServerError(serverErrors, field)
};

const loadDetail = async (): Promise<void> => {
  const id = props.lessonId
  if (id === undefined || id === null) {
    detail.value = null
    return
  }
  loading.value = true
  try {
    const res = await getLesson(id)
    detail.value = res
    mode.value = res.note ? 'edit' : 'create'
    content.value = res.note?.content ?? ''
    homework.value = res.note?.homework ?? ''
    feedback.value = res.note?.feedback ?? ''
    serverErrors.value = {}
  } catch {
    detail.value = null
  } finally {
    loading.value = false
  }
};

watch(
  [visible, () => props.lessonId],
  ([show]) => {
    if (show) void loadDetail()
  },
  { immediate: true },
)

const onSubmit = async (): Promise<void> => {
  const id = props.lessonId
  if (id === undefined || id === null || submitting.value || !detail.value) return
  const c = content.value.trim()
  const h = homework.value.trim()
  const f = feedback.value.trim()
  if (!c && !h && !f) {
    ElMessage.warning('请至少填写一项课后记录')
    return
  }
  const req = { content: c, homework: h, feedback: f }
  submitting.value = true
  try {
    const saved = mode.value === 'create' ? await createLessonNote(id, req) : await updateLessonNote(id, req)
    ElMessage.success('课后记录已保存')
    visible.value = false
    emit('saved', saved)
  } catch (err) {
    // 40903（已有记录）：请求层已提示，自动切到 edit 模式并重新加载（设计拟稿）
    if (err instanceof ApiError && err.code === 40903) {
      mode.value = 'edit'
      void loadDetail()
      return
    }
    // 40001 回填字段；42201（状态非已完成/部分上课）由请求层提示
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="mode === 'edit' ? '修改课后记录' : '补录课后记录'"
    width="560px"
    :close-on-click-modal="false"
    append-to-body
    v-loading="loading"
  >
    <div v-if="tipText" class="task-tip note-tip">{{ tipText }}</div>
    <el-form label-position="top" @submit.prevent="onSubmit">
      <el-form-item label="内容" :error="serverErrors.content">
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
      <el-form-item label="作业" :error="serverErrors.homework">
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
      <el-form-item label="反馈" :error="serverErrors.feedback">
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
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="onSubmit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.note-tip {
  margin-bottom: 14px;
}
</style>
