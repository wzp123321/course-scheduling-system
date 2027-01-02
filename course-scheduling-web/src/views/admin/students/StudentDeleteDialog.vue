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

const submit = async (): Promise<void> => {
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
};
</script>

<template>
  <el-dialog v-model="visible" title="删除学生档案" width="440px" :close-on-click-modal="false">
    <el-alert
      type="error"
      :closable="false"
      show-icon
      title="仅可删除在读且尚无教学或账务记录的误建档案"
      description="已有课次、收费单、退费单或未挂账退款，或已结课、退课的学生不可删除；如需停止学习请办理退课或结课。确认删除后将永久移除档案、课程、收费标准与操作记录，不可恢复。"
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
