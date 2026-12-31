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

/** 近 6 个月趋势的月度项（design-detail §1.1，固定 6 条升序，缺月补 0） */
export interface DashboardTrendMonthVO {
  /** 月份 YYYY-MM */
  month: string
  /** 当月排课节数 */
  scheduledLessons: number
  /** 当月已完成节数（已完成 + 部分上课，部分计 1 节） */
  completedLessons: number
  /** 当月实际收入（分，收款日期在本月的已收收费单合计） */
  actualIncome: number
}

/** 近 6 个月趋势（以 endMonth 为末月，按月份升序） */
export interface DashboardTrendVO {
  months: DashboardTrendMonthVO[]
}
