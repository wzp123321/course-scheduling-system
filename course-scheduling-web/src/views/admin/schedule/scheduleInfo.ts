import type { BoardDayView } from './useScheduleBoard'

/** 排课页信息汇总：基于当前投影棋盘（服务端课次 + 草稿叠加）统计，不改变任何数据。 */
export interface ScheduleInfoSummary {
  /** 当前网格全部课次（含其他学科占用与草稿） */
  total: number
  /** 尚未保存的草稿课次 */
  draft: number
  /** 顺延补课（服务端顺延课次或草稿顺延排入） */
  makeup: number
  /** 其他学科占用当前网格的课次 */
  otherSubject: number
  /** 当前月份可编辑日期数 */
  editableDays: number
}

export const summarizeScheduleBoard = (days: BoardDayView[], currentSubjectId: number | null): ScheduleInfoSummary => {
  let total = 0
  let draft = 0
  let makeup = 0
  let otherSubject = 0
  let editableDays = 0
  for (const day of days) {
    if (day.editable) editableDays += 1
    for (const cell of day.cells) {
      for (const chip of cell.chips) {
        total += 1
        if (chip.kind !== 'server') draft += 1
        if (chip.isMakeup || chip.kind === 'makeup') makeup += 1
        if (chip.subjectId !== currentSubjectId) otherSubject += 1
      }
    }
  }
  return { total, draft, makeup, otherSubject, editableDays }
};
