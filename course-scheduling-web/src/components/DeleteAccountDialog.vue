<script setup lang="ts">
import { nextTick, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { deleteTeacherAccount } from '@/api/auth'
import { ApiError } from '@/api/error'
import { useAuthStore } from '@/stores/auth'
import { applyServerErrors, required } from '@/utils/form'

const visible = defineModel<boolean>({ default: false })
const auth = useAuthStore()
const router = useRouter()

const formRef = ref<FormInstance>()
const form = reactive({ password: '' })
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const rules: FormRules = {
  password: [required('请输入登录密码')],
}

watch(visible, (show) => {
  if (show) {
    form.password = ''
    serverErrors.value = {}
    void nextTick(() => formRef.value?.clearValidate())
  }
})

const submit = async (): Promise<void> => {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  serverErrors.value = {}
  try {
    await deleteTeacherAccount(form.password)
    auth.clearAuth()
    visible.value = false
    await router.replace({ name: 'login' })
    ElMessage.success('账号已注销，所有登录会话已失效')
  } catch (err) {
    if (err instanceof ApiError && err.code === 40103) {
      serverErrors.value = { password: '密码错误' }
    } else {
      applyServerErrors(serverErrors, err)
    }
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <el-dialog v-model="visible" title="注销账号" width="440px" :close-on-click-modal="false">
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      title="账号注销后不可恢复"
      description="注销后本账号将无法登录，所有已签发的登录会话立即失效；历史业务数据保留用于追溯，手机号不可重复注册。"
    />
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="delete-pwd-form" @submit.prevent="submit">
      <el-form-item label="请输入登录密码确认" prop="password" :error="serverErrors.password">
        <el-input
          v-model="form.password"
          type="password"
          show-password
          maxlength="20"
          clearable
          autocomplete="current-password"
          @input="serverErrors = {}"
          @keyup.enter="submit"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="danger" :loading="submitting" @click="submit">确认注销</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.delete-pwd-form {
  margin-top: 16px;
}
</style>
