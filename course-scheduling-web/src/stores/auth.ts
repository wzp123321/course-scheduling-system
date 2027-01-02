import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  ackGuide as ackGuideApi,
  getMe,
  login as loginApi,
  logout as logoutApi,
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
  const setAuth = (result: LoginResultVO): void => {
    token.value = result.token
    teacher.value = result.teacher
    saveAuth({ token: result.token, teacher: result.teacher })
  };

  /** 令牌刷新成功后仅替换 token，保留教师画像并同步本地会话 */
  const setToken = (value: string): void => {
    token.value = value
    saveAuth({ token: value, teacher: teacher.value })
  };

  const setTeacher = (value: TeacherVO): void => {
    teacher.value = value
    if (token.value) saveAuth({ token: token.value, teacher: value })
  };

  const clearAuth = (): void => {
    token.value = ''
    teacher.value = null
    clearAuthStorage()
  };

  const login = async (req: LoginReq): Promise<LoginResultVO> => {
    const result = await loginApi(req)
    setAuth(result)
    return result
  };

  const register = async (req: RegisterReq): Promise<LoginResultVO> => {
    const result = await registerApi(req)
    setAuth(result)
    return result
  };

  /** 确保已拿到教师信息（本地有缓存则直接返回；否则请求 /teachers/me） */
  const ensureTeacher = async (force = false): Promise<TeacherVO | null> => {
    if (!force && teacher.value) return teacher.value
    if (!token.value) return null
    const me = await getMe()
    setTeacher(me)
    return me
  };

  /** 校准本地会话（App.vue 挂载时非阻塞调用；401 由请求层统一处理） */
  const fetchMe = async (): Promise<TeacherVO | null> => {
    return ensureTeacher(true)
  };

  /** 保存画像：返回的 TeacherVO.profileCompleted = true，画像引导弹窗随之关闭 */
  const updateProfile = async (req: UpdateProfileReq): Promise<TeacherVO> => {
    const me = await updateProfileApi(req)
    setTeacher(me)
    return me
  };

  /** 标记引导场景已读：成功后用返回的 TeacherVO 写回本地会话，失败抛出由调用方吞掉 */
  const ackGuide = async (scene: GuideScene): Promise<TeacherVO> => {
    const me = await ackGuideApi(scene)
    setTeacher(me)
    return me
  };

  /** 登出：先请求服务端吊销令牌（失败不阻塞），再清本地会话 */
  const logout = async (): Promise<void> => {
    try {
      await logoutApi()
    } catch {
      // 令牌已失效或网络异常时仍清理本地会话
    }
    clearAuth()
  };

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
