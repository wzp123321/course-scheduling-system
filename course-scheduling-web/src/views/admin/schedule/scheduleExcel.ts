import type { Workbook, Worksheet } from 'exceljs'
import { monthLabel } from '@/utils/date'
import {
  countConflictScheduleExportLessons,
  countDraftScheduleExportLessons,
  scheduleSheetNames,
  type ScheduleExportMatrix,
  type ScheduleExportMeta,
  type ScheduleExportSlot,
  type ScheduleExportStudent,
} from './scheduleExport'

const FONT_NAME = 'Microsoft YaHei'
const COLOR = {
  text: 'FF1D2939',
  secondary: 'FF667085',
  primary: 'FF2F65D9',
  border: 'FFD9E2EF',
  white: 'FFFFFFFF',
  zebra: 'FFF7F9FC',
  dateFill: 'FFF1F5FB',
  draft: 'FFFFF7E6',
  draftText: 'FF9A5B00',
  conflict: 'FFFDE8E8',
  conflictText: 'FFB42318',
} as const

const THIN_BORDER = {
  top: { style: 'thin' as const, color: { argb: COLOR.border } },
  left: { style: 'thin' as const, color: { argb: COLOR.border } },
  bottom: { style: 'thin' as const, color: { argb: COLOR.border } },
  right: { style: 'thin' as const, color: { argb: COLOR.border } },
}

const fill = (cell: { fill: unknown }, argb: string): void => {
  cell.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb } }
};

const slotHeader = (slot: ScheduleExportSlot): string => {
  const timeRange = slot.startTime && slot.endTime ? `${slot.startTime}-${slot.endTime}` : ''
  return [slot.name, timeRange].filter(Boolean).join('\n')
};

const addScheduleMatrixSheet = (
  workbook: Workbook,
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
): void => {
  const columnCount = matrix.slots.length + 1
  const sheetName = scheduleSheetNames([`${monthLabel(meta.month)}排课表`])[0]
  const worksheet: Worksheet = workbook.addWorksheet(sheetName, {
    views: [{ state: 'frozen', xSplit: 1, ySplit: 1, topLeftCell: 'B2', activeCell: 'B2', showGridLines: false }],
  })
  worksheet.columns = [
    { width: 20 },
    ...matrix.slots.map(() => ({ width: 24 })),
  ]
  worksheet.properties.defaultRowHeight = 24
  worksheet.pageSetup = { orientation: 'landscape', fitToPage: true, fitToWidth: 1, fitToHeight: 0 }

  // 左侧第一列是日期；第 1 行是时间段表头；中间单元格直接放学生姓名。
  const headerRow = worksheet.getRow(1)
  headerRow.height = 46
  const dateHeader = headerRow.getCell(1)
  dateHeader.value = '日期'
  dateHeader.font = { name: FONT_NAME, size: 11.5, bold: true, color: { argb: COLOR.white } }
  dateHeader.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: COLOR.primary } }
  dateHeader.alignment = { vertical: 'middle', horizontal: 'center' }
  dateHeader.border = THIN_BORDER
  matrix.slots.forEach((slot, columnIndex) => {
    const cell = headerRow.getCell(columnIndex + 2)
    cell.value = slotHeader(slot)
    cell.font = { name: FONT_NAME, size: 11.5, bold: true, color: { argb: COLOR.white } }
    cell.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: COLOR.primary } }
    cell.alignment = { vertical: 'middle', horizontal: 'center', wrapText: true }
    cell.border = THIN_BORDER
  })

  matrix.days.forEach((day, dayIndex) => {
    const row = worksheet.getRow(dayIndex + 2)
    const maxNames = Math.max(1, ...day.cells.map((cell) => cell.studentNames.length))
    row.height = Math.max(34, 18 + maxNames * 18)

    const dateCell = row.getCell(1)
    dateCell.value = [day.date, day.weekdayLabel].filter(Boolean).join(' ')
    dateCell.font = { name: FONT_NAME, size: 11, bold: true, color: { argb: COLOR.text } }
    fill(dateCell, COLOR.dateFill)
    dateCell.alignment = { vertical: 'middle', horizontal: 'center', wrapText: true }
    dateCell.border = THIN_BORDER

    day.cells.forEach((cell, slotIndex) => {
      const target = row.getCell(slotIndex + 2)
      target.value = cell.studentNames.join('\n')
      target.numFmt = '@'
      target.font = {
        name: FONT_NAME,
        size: 11,
        bold: cell.studentNames.length > 0,
        color: { argb: cell.conflict ? COLOR.conflictText : cell.draft ? COLOR.draftText : COLOR.text },
      }
      fill(target, cell.conflict ? COLOR.conflict : cell.draft ? COLOR.draft : dayIndex % 2 === 1 ? COLOR.zebra : COLOR.white)
      target.alignment = { vertical: 'middle', horizontal: 'center', wrapText: true }
      target.border = THIN_BORDER
    })
  })

  // 说明放在表格下方，不占用日期行或时段列。
  const draftCount = countDraftScheduleExportLessons(students)
  const conflictCount = countConflictScheduleExportLessons(students)
  const noteRow = worksheet.getRow(matrix.days.length + 3)
  noteRow.height = 34
  worksheet.mergeCells(matrix.days.length + 3, 1, matrix.days.length + 3, columnCount)
  const noteCell = noteRow.getCell(1)
  const draftText = draftCount
    ? `其中 ${draftCount} 项为未保存草稿${conflictCount ? `（含 ${conflictCount} 项保存冲突）` : ''}，请以保存成功后的排课为准。`
    : '所有课次均为已保存排课。'
  noteCell.value = `说明：本表仅包含所选学生「${students.map((student) => student.name).join('、')}」的排课，不含其他学生。${draftText}`
  noteCell.font = { name: FONT_NAME, size: 10, color: { argb: draftCount ? COLOR.draftText : COLOR.secondary } }
  noteCell.alignment = { vertical: 'middle', horizontal: 'left', wrapText: true }

};

/** 独立于浏览器下载逻辑，便于用真实工作簿进行单测和验收。 */
export const buildScheduleWorkbook = (
  workbook: Workbook,
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
): void => {
  addScheduleMatrixSheet(workbook, students, matrix, meta)
};

export const createScheduleExcelBlob = async (
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
): Promise<Blob> => {
  // ExcelJS 体积较大，仅在用户确认导出 Excel 时按需加载。
  const { default: ExcelJS } = await import('exceljs')
  const workbook = new ExcelJS.Workbook()
  workbook.creator = '课程排课系统'
  workbook.created = new Date()
  workbook.modified = new Date()
  buildScheduleWorkbook(workbook, students, matrix, meta)
  const buffer = await workbook.xlsx.writeBuffer()
  const bytes = new Uint8Array(buffer as unknown as ArrayBuffer)
  const body = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer
  return new Blob([body], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  })
};
