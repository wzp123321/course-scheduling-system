/**
 * 统计看板类型（契约 §13.1 / frontend-design §3.4）。
 * 金额单位一律为「分」，前端展示时经 formatYuan 转元。
 */

export interface DashboardStatsVO {
  /** 回显入参月份 YYYY-MM */
  month: string
  /** 本月排课节数（含顺延待排，按 belongMonth 统计） */
  scheduledLessonCount: number
  /** 本月已完成节数（已完成 + 部分上课，部分计 1 节） */
  completedLessonCount: number
  /** 本月实际收入（分，收款日期在本月的已收收费单合计） */
  actualIncome: number
  /** 在读学生数（与月份无关） */
  activeStudentCount: number
}
