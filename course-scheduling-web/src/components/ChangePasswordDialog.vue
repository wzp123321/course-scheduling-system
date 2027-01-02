<script setup lang="ts">
import { nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { changePassword } from '@/api/auth'
import { ApiError } from '@/api/error'
import { useAuthStore } from '@/stores/auth'
import { applyServerErrors, clearServerError, passwordRule, required } from '@/utils/form'

const visible = defineModel<boolean>({ default: false })
const authStore = useAuthStore()

interface PwdForm {
  oldPassword: string
  newPassword: string
  confirmPassword: string
}

const formRef = ref<FormInstance>()
const form = reactive<PwdForm>({ oldPassword: '', newPassword: '', confirmPassword: '' })
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const rules: FormRules = {
  oldPassword: [required('请输入原密码')],
  newPassword: [
    required('请输入新密码'),
    {
      trigger: ['blur', 'change'],
      validator: (_rule, value, callback) => {
        const v = typeof value === 'string' ? value : ''
        if (v !== '' && v === form.oldPassword) {
          callback(new Error('新密码不能与原密码相同'))
          return
        }
        callback()
      },
    },
    passwordRule,
  ],
  confirmPassword: [
    required('请再次输入新密码'),
    {
      trigger: ['blur', 'change'],
      validator: (_rule, value, callback) => {
        if (value !== form.newPassword) {
          callback(new Error('两次输入的密码不一致'))
          return
        }
        callback()
      },
    },
  ],
}

const resetForm = (): void => {
  form.oldPassword = ''
  form.newPassword = ''
  form.confirmPassword = ''
  serverErrors.value = {}
  void nextTick(() => formRef.value?.clearValidate())
};

watch(visible, (show) => {
  if (show) resetForm()
})

const clearErr = (field: 'oldPassword' | 'newPassword' | 'confirmPassword'): void => {
  clearServerError(serverErrors, field)
};

const submit = async (): Promise<void> => {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  serverErrors.value = {}
  try {
    const res = await changePassword({ oldPassword: form.oldPassword, newPassword: form.newPassword })
    authStore.setToken(res.token)
    ElMessage.success('密码已修改，下次登录请用新密码')
    visible.value = false
  } catch (err) {
    if (err instanceof ApiError && err.code === 40103) {
      serverErrors.value = { ...serverErrors.value, oldPassword: '原密码错误' }
    } else {
      applyServerErrors(serverErrors, err)
    }
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <el-dialog v-model="visible" title="修改密码" width="440px" :close-on-click-modal="false">
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="原密码" prop="oldPassword" :error="serverErrors.oldPassword">
        <el-input
          v-model="form.oldPassword"
          type="password"
          show-password
          maxlength="20"
          clearable
          autocomplete="current-password"
          @input="clearErr('oldPassword')"
        />
      </el-form-item>
      <el-form-item label="新密码" prop="newPassword" :error="serverErrors.newPassword">
        <el-input
          v-model="form.newPassword"
          type="password"
          show-password
          maxlength="20"
          clearable
          autocomplete="new-password"
          @input="clearErr('newPassword')"
        />
      </el-form-item>
      <el-form-item label="确认新密码" prop="confirmPassword" :error="serverErrors.confirmPassword">
        <el-input
          v-model="form.confirmPassword"
          type="password"
          show-password
          maxlength="20"
          clearable
          autocomplete="new-password"
          @input="clearErr('confirmPassword')"
          @keyup.enter="submit"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">确认修改</el-button>
    </template>
  </el-dialog>
</template>
