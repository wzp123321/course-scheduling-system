import type { RouteLocationRaw } from 'vue-router'
import type { OnboardingStatusVO } from '@/types/teacher'

/** 新手上手清单的一项（管理端首页新手指引卡片使用） */
export interface OnboardingStep {
  key: 'student' | 'lesson' | 'completed' | 'bill'
  title: string
  desc: string
  action: string
  to: RouteLocationRaw
  doneKey: keyof OnboardingStatusVO
}

export const ONBOARDING_STEPS: OnboardingStep[] = [
  {
    key: 'student',
    title: '添加第一个学生',
    desc: '录入学生档案，并设置学科与单价',
    action: '去学生管理',
    to: '/admin/students',
    doneKey: 'hasStudent',
  },
  {
    key: 'lesson',
    title: '排第一周课',
    desc: '在月历里为学生排好第一周的课',
    action: '去排课管理',
    to: '/admin/schedule',
    doneKey: 'hasLesson',
  },
  {
    key: 'completed',
    title: '标记一节完成',
    desc: '上完课后在今日课程里标记为已完成',
    action: '去今日课程',
    to: { path: '/workbench', query: { view: 'today' } },
    doneKey: 'hasCompletedLesson',
  },
  {
    key: 'bill',
    title: '完成一笔收款',
    desc: '在收费单里为已上的课登记收款',
    action: '去收费单',
    to: '/admin/bills',
    doneKey: 'hasPaidBill',
  },
]

/** 四项全部完成：清单自然退场（不写 dismiss 标记） */
export const isOnboardingAllDone = (status: OnboardingStatusVO): boolean => {
  return ONBOARDING_STEPS.every((step) => status[step.doneKey])
};

/** 工作台首次指引在当前浏览器会话是否已弹过的标记（sessionStorage） */
export const WORKBENCH_GUIDE_SESSION_KEY = 'css.workbench-guide-shown'
