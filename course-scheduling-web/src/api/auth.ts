import { request } from './request'
import type {
  ChangePasswordReq,
  LoginReq,
  LoginResultVO,
  RegisterReq,
  TeacherVO,
  UpdateProfileReq,
} from '@/types/teacher'

/** #1 POST /api/auth/register 注册并登录（不带 Authorization） */
export function register(req: RegisterReq): Promise<LoginResultVO> {
  return request.post<LoginResultVO>('/auth/register', req, { meta: { skipAuth: true } })
}

/** #2 POST /api/auth/login 登录（不带 Authorization） */
export function login(req: LoginReq): Promise<LoginResultVO> {
  return request.post<LoginResultVO>('/auth/login', req, { meta: { skipAuth: true } })
}

/** #3 GET /api/teachers/me 当前教师信息 */
export function getMe(): Promise<TeacherVO> {
  return request.get<TeacherVO>('/teachers/me')
}

/** #4 PUT /api/teachers/me 保存画像 */
export function updateProfile(req: UpdateProfileReq): Promise<TeacherVO> {
  return request.put<TeacherVO>('/teachers/me', req)
}

/** #5 PUT /api/teachers/me/password 修改密码 */
export function changePassword(req: ChangePasswordReq): Promise<null> {
  return request.put<null>('/teachers/me/password', req)
}
