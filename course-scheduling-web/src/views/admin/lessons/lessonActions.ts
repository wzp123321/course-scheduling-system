import type { LessonListItemVO } from '@/types/lesson'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'

/**
 * 课次管理页纯展示逻辑（frontend-design §4.7.1 / 契约 §7.4）：
 * 修正下拉项、纠错提示与成功文案、列表时长 / 计费归属文案，独立于组件便于单测。
 */

/** 修正动作：改判请假 / 改判已完成 / 改判部分上课 */
export type LessonCorrectionAct = 'leave' | 'completed' | 'partial'

export interface CorrectionOption {
  act: LessonCorrectionAct
  label: string
}

/** 合法修正：已完成/部分上课可改判请假，二者之间可互改；请假可改判已完成/部分上课；其余无下拉 */
export const correctionOptions = (row: Pick<LessonListItemVO, 'status'>): CorrectionOption[] => {
  if (row.status === 'COMPLETED') {
    return [
      { act: 'partial', label: '改判为「部分上课」' },
      { act: 'leave', label: '改判为「请假」' },
    ]
  }
  if (row.status === 'PARTIAL') {
    return [
      { act: 'completed', label: '改判为「已完成」' },
      { act: 'partial', label: '调整实上时长' },
      { act: 'leave', label: '改判为「请假」' },
    ]
  }
  if (row.status === 'LEAVE') {
    return [
      { act: 'completed', label: '改判为「已完成」' },
      { act: 'partial', label: '改判为「部分上课」' },
    ]
  }
  return []
};

export const isLessonCorrectionAct = (value: unknown): value is LessonCorrectionAct => {
  return value === 'leave' || value === 'completed' || value === 'partial'
};

/** 下拉 command → 目标状态（partial 走独立弹窗，不需要 targetStatus） */
export const correctionTargetStatus = (act: LessonCorrectionAct): 'LEAVE' | 'COMPLETED' | 'PARTIAL' | null => {
  if (act === 'leave') return 'LEAVE'
  if (act === 'completed') return 'COMPLETED'
  return null
};

const rowBrief = (row: Pick<LessonListItemVO, 'studentName' | 'lessonDate' | 'slotName' | 'slotStart' | 'slotEnd'>): string => {
  return `${row.studentName} · ${row.lessonDate ?? '—'} ${row.slotName} ${row.slotStart}-${row.slotEnd}`
};

/** OpConfirmDialog 顶部提示（leave 对 PARTIAL 额外带折价清除提示） */
export const correctHint = (
  act: 'leave' | 'completed',
  row: LessonListItemVO,
): string => {
  const brief = rowBrief(row)
  if (act === 'leave') {
    const deduction = row.status === 'PARTIAL' ? '；未入账的折价将同时清除' : ''
    return `${brief}：原课次置「请假」留痕，并挂一条顺延待补（继承原收费单，不重复收费）${deduction}。`
  }
  if (row.status === 'PARTIAL') {
    return `${brief}：由「部分上课」改回已完成，实上/少上时长与未入账折价将清除，顺延待排不受影响。`
  }
  return `${brief}：由「请假」改回已完成，该课次对应的顺延待排（若尚未补课）一并撤销。`
};

/** 纠错成功文案 */
export const correctSuccessText = (
  act: 'leave' | 'completed',
  studentName: string,
  fromStatus?: LessonListItemVO['status'],
): string => {
  if (act === 'leave') return `${studentName} 已改判为请假，已生成顺延待排`
  if (fromStatus === 'PARTIAL') return `${studentName} 已改回已完成，实上时长与折价已清除`
  return `${studentName} 已改回已完成，对应顺延待排已撤销`
};

/** 列表「时长」列文案：PARTIAL 展示实上 / 少上 / 折价，其余展示计划时长 */
export const lessonDurationText = (row: LessonListItemVO): string => {
  if (row.status !== 'PARTIAL') return `计划 ${formatMinutes(row.plannedMinutes)}`
  const base = `实上 ${formatMinutes(row.actualMinutes)} · 少上 ${formatMinutes(row.shortMinutes)}`
  return row.deductionAmount > 0
    ? `${base} · 折价 ${formatYuan(row.deductionAmount)}（${row.deductionStateLabel ?? '—'}）`
    : base
};

/** 列表「计费归属」列文案 */
export const lessonBillingText = (row: LessonListItemVO): string => {
  if (row.billId === null || row.billId === undefined) return '未计费'
  return `${row.billMonth ?? '—'} 收费单${row.isMakeup ? ' · 顺延继承' : ''}`
};
