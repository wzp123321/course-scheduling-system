<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { applyServerErrors, clearServerError, maxLenRule, required } from '@/utils/form'

const auth = useAuthStore()

/** 首次登录画像引导：已登录且教师信息非空、画像未完善时自动弹出（不可取消，只能保存） */
const visible = computed(() => auth.isLoggedIn && auth.teacher !== null && !auth.profileCompleted)

const formRef = ref<FormInstance>()
const form = reactive({ name: '', city: '' })
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const rules: FormRules = {
  name: [required('请输入姓名 / 称呼'), maxLenRule(20)],
  city: [required('请输入所在城市'), maxLenRule(20)],
}

watch(
  visible,
  (show) => {
    if (!show) return
    form.name = auth.teacher?.name ?? ''
    form.city = auth.teacher?.city ?? ''
    serverErrors.value = {}
    void nextTick(() => formRef.value?.clearValidate())
  },
  { immediate: true },
)

function clearErr(field: 'name' | 'city'): void {
  clearServerError(serverErrors, field)
}

async function submit(): Promise<void> {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  serverErrors.value = {}
  try {
    await auth.updateProfile({ name: form.name.trim(), city: form.city.trim() })
    ElMessage.success('画像已保存')
  } catch (err) {
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="完善个人信息"
    width="440px"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
    :show-close="false"
    append-to-body
  >
    <div class="task-tip" style="margin-bottom: 14px">
      首次登录请完善姓名 / 称呼与所在城市，保存后即可开始使用。
    </div>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="账号">
        <el-input :model-value="auth.teacher?.phone ?? ''" disabled />
      </el-form-item>
      <el-form-item label="姓名 / 称呼" prop="name" :error="serverErrors.name">
        <el-input
          v-model="form.name"
          maxlength="20"
          show-word-limit
          clearable
          placeholder="如 李老师"
          @input="clearErr('name')"
          @keyup.enter="submit"
        />
      </el-form-item>
      <el-form-item label="所在城市" prop="city" :error="serverErrors.city">
        <el-input
          v-model="form.city"
          maxlength="20"
          show-word-limit
          clearable
          placeholder="如 北京"
          @input="clearErr('city')"
          @keyup.enter="submit"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button type="primary" style="width: 100%" :loading="submitting" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>
