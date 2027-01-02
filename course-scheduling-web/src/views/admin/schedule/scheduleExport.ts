import type { ScheduleGridVO } from '@/types/schedule'
import type { BoardDayView } from './useScheduleBoard'
import { monthLabel } from '@/utils/date'

/** 导出的排课明细来自当前棋盘投影，因此会与页面一样包含尚未保存的草稿变更。 */
export type ScheduleExportFormat = 'xlsx' | 'png'
export type ScheduleExportLessonKind = 'regular' | 'added' | 'moved' | 'makeup'

export interface ScheduleExportLesson {
  date: string
  weekdayLabel: string
  slotName: string
  slotStart: string
  slotEnd: string
  subjectName: string
  statusLabel: string
  kind: ScheduleExportLessonKind
  kindLabel: string
  draft: boolean
  conflict: boolean
  note: string
}

export interface ScheduleExportStudent {
  id: number
  name: string
  gradeLabel: string
  lessons: ScheduleExportLesson[]
}

export interface ScheduleExportMeta {
  /** YYYY-MM */
  month: string
  /** 当前排课页的学科；导出同时包含网格中可见的跨学科课次 */
  subjectName: string
  /** YYYY-MM-DD HH:mm（本地时间） */
  generatedAt: string
}

/** 导出的月历网格：日期为行、时段为列，单元格只放所选学生的姓名。 */
export interface ScheduleExportSlot {
  id: number
  name: string
  startTime: string
  endTime: string
}

export interface ScheduleExportCell {
  studentNames: string[]
  draft: boolean
  conflict: boolean
}

export interface ScheduleExportDay {
  date: string
  weekdayLabel: string
  cells: ScheduleExportCell[]
}

export interface ScheduleExportMatrix {
  slots: ScheduleExportSlot[]
  days: ScheduleExportDay[]
}

const pad2 = (value: number): string => {
  return String(value).padStart(2, '0')
};

/** 本地时间 'YYYY-MM-DD HH:mm'，用于文件名与图片页眉。 */
export const formatScheduleExportTime = (date: Date = new Date()): string => {
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())} ${pad2(date.getHours())}:${pad2(date.getMinutes())}`
};

const lessonKindOf = (chip: BoardDayView['cells'][number]['chips'][number]): ScheduleExportLessonKind => {
  if (chip.isMakeup) return 'makeup'
  if (chip.kind === 'added') return 'added'
  if (chip.kind === 'moved') return 'moved'
  return 'regular'
};

const kindLabelOf = (kind: ScheduleExportLessonKind): string => {
  switch (kind) {
    case 'added':
      return '新增'
    case 'moved':
      return '调课'
    case 'makeup':
      return '顺延补课'
    default:
      return '常规排课'
  }
};

/**
 * 从当前棋盘生成学生候选清单：
 * - 当前学科学生池全部保留（即使本月暂无课，也可导出空课表）；
 * - 网格中出现了、但不在当前学科学生池里的跨学科课次学生也会补充进来；
 * - 每个学生的课次只来自棋盘当前投影（移除/调走的课次不会出现在原日期）。
 */
export const buildScheduleExportStudents = (grid: ScheduleGridVO, days: BoardDayView[]): ScheduleExportStudent[] => {
  const result: ScheduleExportStudent[] = []
  const byId = new Map<number, ScheduleExportStudent>()
  const slotOrder = new Map(grid.slots.map((slot, index) => [slot.id, index]))
  const boardDays = new Map(days.map((day) => [day.date, day]))
  const lessonSort = new Map<ScheduleExportLesson, { slotOrder: number; sequence: number }>()

  const ensureStudent = (id: number, name: string, gradeLabel = ''): ScheduleExportStudent => {
    const existing = byId.get(id)
    if (existing) {
      if (!existing.gradeLabel && gradeLabel) existing.gradeLabel = gradeLabel
      return existing
    }
    const created: ScheduleExportStudent = { id, name, gradeLabel, lessons: [] }
    byId.set(id, created)
    result.push(created)
    return created
  };

  for (const student of grid.students) ensureStudent(student.id, student.name, student.gradeLabel)

  let sequence = 0
  for (const gridDay of grid.days) {
    const boardDay = boardDays.get(gridDay.date)
    if (!boardDay) continue
    const boardCells = new Map(boardDay.cells.map((cell) => [cell.slotId, cell]))
    for (const gridCell of gridDay.cells) {
      const boardCell = boardCells.get(gridCell.slotId)
      if (!boardCell) continue
      const slot = grid.slots.find((item) => item.id === gridCell.slotId)
      for (const chip of boardCell.chips) {
        const student = ensureStudent(chip.studentId, chip.studentName)
        const kind = lessonKindOf(chip)
        const lesson: ScheduleExportLesson = {
          date: gridDay.date,
          weekdayLabel: gridDay.weekdayLabel,
          slotName: slot?.name ?? '',
          slotStart: slot?.startTime ?? '',
          slotEnd: slot?.endTime ?? '',
          subjectName: chip.subjectName,
          statusLabel: chip.statusLabel || chip.status,
          kind,
          kindLabel: kindLabelOf(kind),
          draft: chip.kind !== 'server',
          conflict: Boolean(chip.conflict),
          note: chip.conflict ? '未保存草稿（有冲突）' : chip.kind === 'server' ? '' : '未保存草稿',
        }
        student.lessons.push(lesson)
        lessonSort.set(lesson, { slotOrder: slotOrder.get(gridCell.slotId) ?? 0, sequence: sequence++ })
      }
    }
  }

  // 稳定排序：日期升序 → 时段模板顺序 → 同一格内的渲染顺序。
  for (const student of result) {
    student.lessons.sort((a, b) => {
      if (a.date !== b.date) return a.date.localeCompare(b.date)
      const aSort = lessonSort.get(a)
      const bSort = lessonSort.get(b)
      if (aSort && bSort && aSort.slotOrder !== bSort.slotOrder) return aSort.slotOrder - bSort.slotOrder
      return (aSort?.sequence ?? 0) - (bSort?.sequence ?? 0)
    })
  }

  return result
};

/** 按弹窗中的勾选顺序返回学生；不存在的 id 会被忽略。 */
export const pickScheduleExportStudents = (
  all: ScheduleExportStudent[],
  selectedIds: readonly number[],
): ScheduleExportStudent[] => {
  const byId = new Map(all.map((student) => [student.id, student]))
  const picked: ScheduleExportStudent[] = []
  const seen = new Set<number>()
  for (const id of selectedIds) {
    if (seen.has(id)) continue
    seen.add(id)
    const student = byId.get(id)
    if (student) picked.push(student)
  }
  return picked
};

/**
 * 把当前棋盘投影转换为「日期行 × 时段列」的月历：
 * 每个单元格只收集勾选学生的姓名，其他学生完全不进入导出网格。
 */
export const buildScheduleExportMatrix = (
  grid: ScheduleGridVO,
  days: BoardDayView[],
  selectedIds: readonly number[],
): ScheduleExportMatrix => {
  const selectedOrder = new Map<number, number>()
  selectedIds.forEach((id, index) => {
    if (!selectedOrder.has(id)) selectedOrder.set(id, index)
  })
  const selected = new Set(selectedOrder.keys())
  const boardDays = new Map(days.map((day) => [day.date, day]))
  const slots = grid.slots.map((slot) => ({
    id: slot.id,
    name: slot.name,
    startTime: slot.startTime,
    endTime: slot.endTime,
  }))

  return {
    slots,
    days: grid.days.map((gridDay) => {
      const boardDay = boardDays.get(gridDay.date)
      const boardCells = new Map(boardDay?.cells.map((cell) => [cell.slotId, cell]) ?? [])
      return {
        date: gridDay.date,
        weekdayLabel: gridDay.weekdayLabel,
        cells: grid.slots.map((slot) => {
          const chips = (boardCells.get(slot.id)?.chips ?? [])
            .filter((chip) => selected.has(chip.studentId))
            .sort((a, b) => (selectedOrder.get(a.studentId) ?? 0) - (selectedOrder.get(b.studentId) ?? 0))
          const seen = new Set<number>()
          const studentNames: string[] = []
          for (const chip of chips) {
            if (seen.has(chip.studentId)) continue
            seen.add(chip.studentId)
            studentNames.push(chip.studentName)
          }
          return {
            studentNames,
            draft: chips.some((chip) => chip.kind !== 'server'),
            conflict: chips.some((chip) => Boolean(chip.conflict)),
          }
        }),
      }
    }),
  }
};

export const countScheduleExportLessons = (students: readonly ScheduleExportStudent[]): number => {
  return students.reduce((total, student) => total + student.lessons.length, 0)
};

export const countDraftScheduleExportLessons = (students: readonly ScheduleExportStudent[]): number => {
  return students.reduce(
    (total, student) => total + student.lessons.filter((lesson) => lesson.draft).length,
    0,
  )
};

export const countConflictScheduleExportLessons = (students: readonly ScheduleExportStudent[]): number => {
  return students.reduce(
    (total, student) => total + student.lessons.filter((lesson) => lesson.conflict).length,
    0,
  )
};

/** 去掉 Windows / macOS 文件名非法字符，避免下载失败。 */
export const sanitizeFilePart = (value: string, fallback: string): string => {
  const cleaned = value
    .replace(/[\\/:*?"<>|\r\n\t]/g, '_')
    .replace(/\s+/g, ' ')
    .replace(/^\.+|\.+$/g, '')
    .trim()
  return cleaned.slice(0, 40) || fallback
};

const fileStamp = (generatedAt: string): string => {
  return generatedAt.replace(/[-: ]/g, '').slice(0, 12)
};

/** 文件名不含扩展名；多学生使用首位学生姓名 + 人数，避免过长。 */
export const scheduleExportFileBase = (
  students: readonly ScheduleExportStudent[],
  meta: ScheduleExportMeta,
): string => {
  const first = students[0]?.name ?? '学生'
  const who = students.length > 1 ? `${first}等${students.length}人` : first
  const month = monthLabel(meta.month).replace(/\s+/g, '')
  return `排课表_${month}_${sanitizeFilePart(who, '学生')}_${sanitizeFilePart(meta.subjectName, '学科')}_${fileStamp(meta.generatedAt)}`
};

/** 清洗 Excel 工作表名（≤31 字符、不含 : \\ / ? * [ ]、首尾无单引号），同名自动加序号。 */
export const scheduleSheetNames = (names: readonly string[]): string[] => {
  const used = new Set<string>()
  return names.map((name) => {
    const base =
      name
        .replace(/[\\/?*[\]:]/g, '_')
        .replace(/^'+|'+$/g, '')
        .trim()
        .slice(0, 31) || '学生'
    let candidate = base
    let index = 2
    while (used.has(candidate.toLocaleLowerCase())) {
      const suffix = `(${index})`
      candidate = `${base.slice(0, 31 - suffix.length)}${suffix}`
      index += 1
    }
    used.add(candidate.toLocaleLowerCase())
    return candidate
  })
};
