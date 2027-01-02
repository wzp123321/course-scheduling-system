import type { DraftChange, ScheduleGridVO } from '@/types/schedule'
import { addDays } from '@/utils/date'

/** 待加入排课草稿的新增课次（尚未生成 clientId）。 */
export interface ScheduleAddition {
  studentId: number
  date: string
  slotId: number
}

const cellOccupiedBySameStudent = (grid: ScheduleGridVO, item: ScheduleAddition): boolean => {
  const day = grid.days.find((d) => d.date === item.date)
  const cell = day?.cells.find((c) => c.slotId === item.slotId)
  return cell?.lesson?.studentId === item.studentId
};

/** 过滤服务端已有同学生同格课次与草稿中已有的 ADD，避免重复添加。 */
export const filterNewAdditions = (
  grid: ScheduleGridVO,
  changes: DraftChange[],
  additions: ScheduleAddition[],
): ScheduleAddition[] => {
  const seen = new Set<string>()
  const inDraft = new Set(
    changes
      .filter((c) => c.type === 'ADD')
      .map((c) => `${c.studentId}|${c.date}|${c.slotId}`),
  )
  return additions.filter((item) => {
    const key = `${item.studentId}|${item.date}|${item.slotId}`
    if (seen.has(key) || inDraft.has(key) || cellOccupiedBySameStudent(grid, item)) return false
    seen.add(key)
    return true
  })
};

/**
 * 复制来源月课表：按“该月第几个星期几”映射到目标月，保留周内相对位置。
 * 仅复制目标学科、非顺延、非暂停待排的课次；目标月没有对应周次或日期不可编辑时跳过。
 */
export const copyPreviousMonthAdditions = (
  sourceGrid: ScheduleGridVO,
  targetGrid: ScheduleGridVO,
  subjectId: number,
): ScheduleAddition[] => {
  if (!targetGrid.editable) return []
  const result: ScheduleAddition[] = []
  const targetDays = new Map<number, typeof targetGrid.days>()
  for (const day of targetGrid.days) {
    const list = targetDays.get(day.weekday) ?? []
    list.push(day)
    targetDays.set(day.weekday, list)
  }
  for (const sourceDay of sourceGrid.days) {
    const ordinal = Math.floor((sourceDay.day - 1) / 7)
    const targetDay = targetDays.get(sourceDay.weekday)?.[ordinal]
    if (!targetDay?.editable) continue
    for (const cell of sourceDay.cells) {
      const lesson = cell.lesson
      if (!lesson || lesson.subjectId !== subjectId || lesson.isMakeup || lesson.pausedPending) continue
      const targetCell = targetDay.cells.find((c) => c.slotId === cell.slotId)
      if (!targetCell) continue
      result.push({ studentId: lesson.studentId, date: targetDay.date, slotId: cell.slotId })
    }
  }
  return filterNewAdditions(targetGrid, [], result)
};

/** 从起始日期起每周同一天重复，最多 weeks 周；仅保留目标月内可编辑日期。 */
export const repeatWeeklyAdditions = (
  grid: ScheduleGridVO,
  options: { studentId: number | null; slotId: number | null; startDate: string; weeks: number },
  changes: DraftChange[],
): ScheduleAddition[] => {
  const { studentId, slotId, startDate } = options
  const weeks = Math.max(1, Math.min(12, Math.floor(options.weeks)))
  if (!grid.editable || studentId === null || slotId === null) return []
  if (!startDate.startsWith(`${grid.month}-`)) return []
  const result: ScheduleAddition[] = []
  for (let i = 0; i < weeks; i++) {
    const date = addDays(startDate, i * 7)
    if (!date.startsWith(`${grid.month}-`)) break
    const day = grid.days.find((d) => d.date === date)
    if (!day?.editable) continue
    if (!grid.slots.some((slot) => slot.id === slotId)) continue
    result.push({ studentId, date, slotId })
  }
  return filterNewAdditions(grid, changes, result)
};
