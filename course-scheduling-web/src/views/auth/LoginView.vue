<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { safeRedirect } from '@/router/guards'
import { ApiError } from '@/api/error'
import {
  applyServerErrors,
  clearServerError,
  maxLenRule,
  passwordRule,
  phoneRule,
  required,
} from '@/utils/form'

type Mode = 'login' | 'register'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const mode = ref<Mode>(route.query.mode === 'register' ? 'register' : 'login')
watch(
  () => route.query.mode,
  (value) => {
    mode.value = value === 'register' ? 'register' : 'login'
  },
)

const loginFormRef = ref<FormInstance>()
const loginForm = reactive({ phone: '', password: '' })
const registerFormRef = ref<FormInstance>()
const registerForm = reactive({ phone: '', password: '', name: '', city: '' })
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const loginRules: FormRules = {
  phone: [required('请输入手机号'), phoneRule],
  password: [required('请输入密码')],
}

const registerRules: FormRules = {
  phone: [required('请输入手机号'), phoneRule],
  password: [required('请输入密码'), passwordRule],
  name: [maxLenRule(20)],
  city: [maxLenRule(20)],
}

function buildQuery(next: Mode): Record<string, string> {
  const query: Record<string, string> = {}
  if (next === 'register') query.mode = 'register'
  const raw = route.query.redirect
  const redirect = Array.isArray(raw) ? raw[0] : raw
  if (typeof redirect === 'string' && redirect) query.redirect = redirect
  return query
}

function switchMode(next: Mode): void {
  mode.value = next
  serverErrors.value = {}
  void router.replace({ name: 'login', query: buildQuery(next) })
}

function clearErr(field: 'phone' | 'password' | 'name' | 'city'): void {
  clearServerError(serverErrors, field)
}

function handleError(err: unknown): void {
  if (applyServerErrors(serverErrors, err)) return
  // 40901 手机号已注册：请求层已提示，这里补字段级错误（服务端未给 fieldErrors 时的兜底）
  if (err instanceof ApiError && err.code === 40901) {
    serverErrors.value = { ...serverErrors.value, phone: '该手机号已注册' }
  }
}

async function submitLogin(): Promise<void> {
  if (submitting.value) return
  const valid = await loginFormRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  serverErrors.value = {}
  try {
    await auth.login({ phone: loginForm.phone.trim(), password: loginForm.password })
    ElMessage.success('登录成功，欢迎回来')
    await router.replace(safeRedirect(route.query.redirect))
  } catch (err) {
    handleError(err)
  } finally {
    submitting.value = false
  }
}

async function submitRegister(): Promise<void> {
  if (submitting.value) return
  const valid = await registerFormRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  serverErrors.value = {}
  try {
    const name = registerForm.name.trim()
    const city = registerForm.city.trim()
    await auth.register({
      phone: registerForm.phone.trim(),
      password: registerForm.password,
      name: name || undefined,
      city: city || undefined,
    })
    ElMessage.success('注册成功')
    await router.replace(safeRedirect(route.query.redirect))
  } catch (err) {
    handleError(err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-box">
      <div class="login-brand">
        <div class="logo-sq">课</div>
        <div>
          <div class="login-name">课时管理</div>
          <div class="login-sub">独立教师课程经营工具</div>
        </div>
      </div>

      <el-form
        v-if="mode === 'login'"
        ref="loginFormRef"
        :model="loginForm"
        :rules="loginRules"
        label-position="top"
        @submit.prevent="submitLogin"
      >
        <el-form-item prop="phone" :error="serverErrors.phone">
          <el-input
            v-model="loginForm.phone"
            maxlength="11"
            clearable
            placeholder="手机号"
                       autocomplete="username"
            @input="clearErr('phone')"
            @keyup.enter="submitLogin"
          />
        </el-form-item>
        <el-form-item prop="password" :error="serverErrors.password">
          <el-input
            v-model="loginForm.password"
            type="password"
            show-password
            maxlength="20"
            placeholder="密码"
                       autocomplete="current-password"
            @input="clearErr('password')"
            @keyup.enter="submitLogin"
          />
        </el-form-item>
        <el-button type="primary" style="width: 100%; margin-top: 2px" :loading="submitting" @click="submitLogin">
          登录
        </el-button>
        <div class="login-foot">
          还没有账号？
          <button type="button" class="login-switch" @click="switchMode('register')">立即注册</button>
        </div>
      </el-form>

      <el-form
        v-else
        ref="registerFormRef"
        :model="registerForm"
        :rules="registerRules"
        label-position="top"
        @submit.prevent="submitRegister"
      >
        <el-form-item prop="phone" :error="serverErrors.phone">
          <el-input
            v-model="registerForm.phone"
            maxlength="11"
            clearable
            placeholder="手机号（主账号）"
                       autocomplete="username"
            @input="clearErr('phone')"
          />
        </el-form-item>
        <el-form-item prop="password" :error="serverErrors.password">
          <el-input
            v-model="registerForm.password"
            type="password"
            show-password
            maxlength="20"
            placeholder="密码（8–20 位）"
                       autocomplete="new-password"
            @input="clearErr('password')"
          />
        </el-form-item>
        <el-form-item prop="name" :error="serverErrors.name">
          <el-input
            v-model="registerForm.name"
            maxlength="20"
            show-word-limit
            clearable
            placeholder="姓名 / 称呼，如 李老师（选填）"
                       @input="clearErr('name')"
          />
        </el-form-item>
        <el-form-item prop="city" :error="serverErrors.city">
          <el-input
            v-model="registerForm.city"
            maxlength="20"
            show-word-limit
            clearable
            placeholder="所在城市，如 北京（选填）"
                       @input="clearErr('city')"
            @keyup.enter="submitRegister"
          />
        </el-form-item>
        <el-button type="primary" style="width: 100%; margin-top: 2px" :loading="submitting" @click="submitRegister">
          注册并进入
        </el-button>
        <div class="login-foot">
          已有账号？
          <button type="button" class="login-switch" @click="switchMode('login')">返回登录</button>
        </div>
      </el-form>
    </div>
  </div>
</template>
