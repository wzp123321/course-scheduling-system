import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  ackGuide as ackGuideApi,
  getMe,
  login as loginApi,
  register as registerApi,
  updateProfile as updateProfileApi,
} from '@/api/auth'
import type {
  GuideScene,
  LoginReq,
  LoginResultVO,
  RegisterReq,
  TeacherVO,
  UpdateProfileReq,
} from '@/types/teacher'
import { clearAuthStorage, loadAuth, saveAuth } from '@/utils/tokenStorage'
import { maskPhone } from '@/utils/form'

export const useAuthStore = defineStore('auth', () => {
  const persisted = loadAuth()
  const token = ref(persisted?.token ?? '')
  const teacher = ref<TeacherVO | null>(persisted?.teacher ?? null)

  const isLoggedIn = computed(() => !!token.value)
  const profileCompleted = computed(() => teacher.value?.profileCompleted ?? false)
  const displayName = computed(
    () => teacher.value?.name?.trim() || maskPhone(teacher.value?.phone) || '老师',
  )
  const avatarChar = computed(() => (teacher.value?.name?.trim() || '师').slice(0, 1))

  /** 登录 / 注册成功后写入会话并持久化到 localStorage['css.auth'] */
  function setAuth(result: LoginResultVO): void {
    token.value = result.token
    teacher.value = result.teacher
    saveAuth({ token: result.token, teacher: result.teacher })
  }

  /** 令牌刷新成功后仅替换 token，保留教师画像并同步本地会话 */
  function setToken(value: string): void {
    token.value = value
    saveAuth({ token: value, teacher: teacher.value })
  }

  function setTeacher(value: TeacherVO): void {
    teacher.value = value
    if (token.value) saveAuth({ token: token.value, teacher: value })
  }

  function clearAuth(): void {
    token.value = ''
    teacher.value = null
    clearAuthStorage()
  }

  async function login(req: LoginReq): Promise<LoginResultVO> {
    const result = await loginApi(req)
    setAuth(result)
    return result
  }

  async function register(req: RegisterReq): Promise<LoginResultVO> {
    const result = await registerApi(req)
    setAuth(result)
    return result
  }

  /** 确保已拿到教师信息（本地有缓存则直接返回；否则请求 /teachers/me） */
  async function ensureTeacher(force = false): Promise<TeacherVO | null> {
    if (!force && teacher.value) return teacher.value
    if (!token.value) return null
    const me = await getMe()
    setTeacher(me)
    return me
  }

  /** 校准本地会话（App.vue 挂载时非阻塞调用；401 由请求层统一处理） */
  async function fetchMe(): Promise<TeacherVO | null> {
    return ensureTeacher(true)
  }

  /** 保存画像：返回的 TeacherVO.profileCompleted = true，画像引导弹窗随之关闭 */
  async function updateProfile(req: UpdateProfileReq): Promise<TeacherVO> {
    const me = await updateProfileApi(req)
    setTeacher(me)
    return me
  }

  /** 标记引导场景已读：成功后用返回的 TeacherVO 写回本地会话，失败抛出由调用方吞掉 */
  async function ackGuide(scene: GuideScene): Promise<TeacherVO> {
    const me = await ackGuideApi(scene)
    setTeacher(me)
    return me
  }

  /** 契约无登出接口：仅清本地会话 */
  function logout(): void {
    clearAuth()
  }

  return {
    token,
    teacher,
    isLoggedIn,
    profileCompleted,
    displayName,
    avatarChar,
    setAuth,
    setToken,
    setTeacher,
    clearAuth,
    login,
    register,
    ensureTeacher,
    fetchMe,
    updateProfile,
    ackGuide,
    logout,
  }
})
