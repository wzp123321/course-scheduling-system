/** 引导场景（契约 guide-ack）：管理端首页清单 / 工作台首次指引 / 小程序导览 */
export type GuideScene = 'ADMIN_CHECKLIST' | 'WORKBENCH' | 'MINIAPP'

/** 当前登录教师（契约 §2.1） */
export interface TeacherVO {
  id: number
  phone: string
  name: string
  city: string
  profileCompleted: boolean
  lastLoginAt: string | null
  createdAt: string
  /** 管理端首页上手清单关闭时间（为空表示未关闭） */
  adminChecklistDismissedAt?: string | null
  /** 工作台首次指引已读时间（为空表示未看过） */
  workbenchGuideSeenAt?: string | null
  /** 小程序首次导览已读时间（为空表示未看过） */
  miniappGuideSeenAt?: string | null
}

/** 新手上手清单完成态（GET /api/teachers/me/onboarding，只读计算） */
export interface OnboardingStatusVO {
  hasStudent: boolean
  hasLesson: boolean
  hasCompletedLesson: boolean
  hasPaidBill: boolean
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
