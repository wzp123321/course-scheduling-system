/** 当前登录教师（契约 §2.1） */
export interface TeacherVO {
  id: number
  phone: string
  name: string
  city: string
  profileCompleted: boolean
  lastLoginAt: string | null
  createdAt: string
}

/** 注册 / 登录响应（契约 §2.1、§2.2） */
export interface LoginResultVO {
  token: string
  teacher: TeacherVO
}

export interface LoginReq {
  phone: string
  password: string
}

export interface RegisterReq {
  phone: string
  password: string
  name?: string
  city?: string
}

export interface UpdateProfileReq {
  name: string
  city: string
}

export interface ChangePasswordReq {
  oldPassword: string
  newPassword: string
}
