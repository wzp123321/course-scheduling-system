<script setup lang="ts">
import { nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { deleteStudent } from '@/api/student'
import { ApiError } from '@/api/error'
import type { StudentListItemVO } from '@/types/student'

const visible = defineModel<boolean>({ default: false })
const props = defineProps<{ student: StudentListItemVO | null }>()
const emit = defineEmits<{ done: [studentId: number] }>()

const formRef = ref<FormInstance>()
const form = reactive({ confirmName: '' })
const serverError = ref('')
const submitting = ref(false)

const rules: FormRules = {
  confirmName: [
    {
      trigger: ['blur', 'change'],
      validator: (_rule, value, callback) => {
        if (value !== props.student?.name) {
          callback(new Error('请输入学生姓名以确认删除'))
        } else {
          callback()
        }
      },
    },
  ],
}

watch(visible, (show) => {
  if (show) {
    form.confirmName = ''
    serverError.value = ''
    void nextTick(() => formRef.value?.clearValidate())
  }
})

async function submit(): Promise<void> {
  if (!props.student || submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  serverError.value = ''
  try {
    await deleteStudent(props.student.id)
    emit('done', props.student.id)
    visible.value = false
    ElMessage.success('学生档案已删除')
  } catch (err) {
    serverError.value = err instanceof ApiError ? err.message : '删除失败，请重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="删除学生档案" width="460px" :close-on-click-modal="false">
    <el-alert
      type="error"
      :closable="false"
      show-icon
      title="此操作不可恢复"
      description="将永久删除该学生档案及其名下课次、课后记录、收费单、退费单、未挂账退款与操作记录，请谨慎确认。"
    />
    <div v-if="student" class="delete-target">
      学生：<strong>{{ student.name }}</strong>（{{ student.gradeLabel }}）
    </div>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="请输入学生姓名以确认" prop="confirmName" :error="serverError || undefined">
        <el-input
          v-model="form.confirmName"
          maxlength="20"
          clearable
          :placeholder="student?.name"
          @input="serverError = ''"
          @keyup.enter="submit"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="danger" :loading="submitting" @click="submit">永久删除</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.delete-target {
  margin-top: 12px;
  font-size: 13px;
}
</style>
