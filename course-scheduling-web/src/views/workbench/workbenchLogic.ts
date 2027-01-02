import type { LessonActionTarget } from '@/types/lesson'
import type { WorkbenchLessonVO } from '@/types/workbench'

/**
 * 工作台纯逻辑（便于 vitest 单测，无 Vue / DOM 依赖）：
 * - toActionTarget：列表项 → 课次操作弹窗通用目标；
 * - estimateDeductionCents：部分上课折价「≈」估算（与契约 §7.3.2 公式同构，四舍五入到分）；
 * - weeklyBucketOf / findLessonPage：月度 5 周桶归属与分页引导定位。
 */

export const WEEKLY_BUCKET_COUNT = 5

/** 按日分桶（1–7、8–14、15–21、22–28、29–31），与后端 weeklyCounts 口径一致。 */
export const weeklyBucketOf = (lessonDate: string | null | undefined): number | null => {
  if (!lessonDate || lessonDate.length < 10) return null
  const day = Number(lessonDate.slice(8, 10))
  if (!Number.isInteger(day) || day < 1 || day > 31) return null
  return Math.min(Math.floor((day - 1) / 7), WEEKLY_BUCKET_COUNT - 1)
};

/** 按页查找课次所在页码（用于助手 daily 引导跨页定位）。 */
export const findLessonPage = async <T extends { lessonId: number }>(
  lessonId: number,
  fetchPage: (page: number) => Promise<{ lessons: T[]; total: number }>,
  size = 100,
): Promise<number | null> => {
  let page = 1
  while (true) {
    const data = await fetchPage(page)
    if (data.lessons.some((l) => l.lessonId === lessonId)) return page
    if (data.lessons.length === 0 || page * size >= data.total) return null
    page++
  }
};

export const toActionTarget = (l: WorkbenchLessonVO): LessonActionTarget => {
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
};

/**
 * 折价估算 = round(shortMinutes / plannedMinutes × 单价快照)。
 * 单价取不到时返回 null，弹窗展示「以提交后收费单为准」；实际金额以服务端按收费单单价快照计算为准。
 */
export const estimateDeductionCents = (
  shortMinutes: number,
  plannedMinutes: number,
  unitPriceCents: number | null,
): number | null => {
  if (unitPriceCents === null || !Number.isFinite(unitPriceCents)) return null
  if (!Number.isFinite(shortMinutes) || !Number.isFinite(plannedMinutes) || plannedMinutes <= 0 || shortMinutes < 0) {
    return null
  }
  return Math.round((shortMinutes * unitPriceCents) / plannedMinutes)
};
