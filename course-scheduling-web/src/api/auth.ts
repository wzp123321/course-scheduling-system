import { request } from './request'
import type {
  ChangePasswordReq,
  GuideScene,
  LoginReq,
  LoginResultVO,
  OnboardingStatusVO,
  RegisterReq,
  TeacherVO,
  UpdateProfileReq,
} from '@/types/teacher'

/** #1 POST /api/auth/register 注册并登录（不带 Authorization） */
export const register = (req: RegisterReq): Promise<LoginResultVO> => {
  return request.post<LoginResultVO>('/auth/register', req, { meta: { skipAuth: true } })
};

/** #2 POST /api/auth/login 登录（不带 Authorization） */
export const login = (req: LoginReq): Promise<LoginResultVO> => {
  return request.post<LoginResultVO>('/auth/login', req, { meta: { skipAuth: true } })
};

/** POST /api/auth/refresh 令牌失效后用旧令牌换发新令牌（静默失败，由请求层统一处理） */
export const refreshToken = (token: string): Promise<LoginResultVO> => {
  return request.post<LoginResultVO>('/auth/refresh', { token }, {
    meta: { skipAuth: true, silentError: true, skipRefresh: true, skipUnauthorized: true },
  })
};

/** 登出：吊销当前账号已签发的全部令牌（失败由调用方忽略并继续清本地会话） */
export const logout = (): Promise<null> => {
  return request.post<null>('/auth/logout', undefined, { meta: { silentError: true } })
};

/** #3 POST /api/teachers/me 当前教师信息 */
export const getMe = (): Promise<TeacherVO> => {
  return request.post<TeacherVO>('/teachers/me', undefined)
};

/** #4 POST /api/teachers/me/profile 保存画像 */
export const updateProfile = (req: UpdateProfileReq): Promise<TeacherVO> => {
  return request.post<TeacherVO>('/teachers/me/profile', req)
};

/** GET /api/teachers/me/onboarding 新手上手清单四项完成态（只读；失败静默，不打断首页） */
export const getOnboardingStatus = (): Promise<OnboardingStatusVO> => {
  return request.get<OnboardingStatusVO>('/teachers/me/onboarding', {
    meta: { silentError: true },
  })
};

/** POST /api/teachers/me/guide-ack 标记某引导场景已读（幂等），返回更新后的教师信息 */
export const ackGuide = (scene: GuideScene): Promise<TeacherVO> => {
  return request.post<TeacherVO>('/teachers/me/guide-ack', { scene })
};

/** #5 POST /api/teachers/me/password 修改密码（成功后返回新令牌，旧令牌已被吊销） */
export const changePassword = (req: ChangePasswordReq): Promise<LoginResultVO> => {
  return request.post<LoginResultVO>('/teachers/me/password', req)
};

/** POST /api/teachers/me/delete 注销当前教师账号（需校验密码） */
export const deleteTeacherAccount = (password: string): Promise<null> => {
  return request.post<null>('/teachers/me/delete', { password })
};
