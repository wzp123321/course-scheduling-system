import type { LessonActionTarget } from '@/types/lesson'
import type { WorkbenchLessonVO } from '@/types/workbench'

/**
 * 工作台纯逻辑（便于 vitest 单测，无 Vue / DOM 依赖）：
 * - toActionTarget：列表项 → 课次操作弹窗通用目标；
 * - estimateDeductionCents：部分上课折价「≈」估算（与契约 §7.3.2 公式同构，四舍五入到分）。
 */

export function toActionTarget(l: WorkbenchLessonVO): LessonActionTarget {
  return {
    lessonId: l.lessonId,
    studentId: l.studentId,
    studentName: l.studentName,
    subjectId: l.subjectId,
    subjectName: l.subjectName,
    lessonDate: l.lessonDate,
    slotName: l.slotName,
    slotStart: l.slotStart,
    slotEnd: l.slotEnd,
    plannedMinutes: l.plannedMinutes,
  }
}

/**
 * 折价估算 = round(shortMinutes / plannedMinutes × 单价快照)。
 * 单价取不到时返回 null，弹窗展示「以提交后收费单为准」；实际金额以服务端按收费单单价快照计算为准。
 */
export function estimateDeductionCents(
  shortMinutes: number,
  plannedMinutes: number,
  unitPriceCents: number | null,
): number | null {
  if (unitPriceCents === null || !Number.isFinite(unitPriceCents)) return null
  if (!Number.isFinite(shortMinutes) || !Number.isFinite(plannedMinutes) || plannedMinutes <= 0 || shortMinutes < 0) {
    return null
  }
  return Math.round((shortMinutes * unitPriceCents) / plannedMinutes)
}
