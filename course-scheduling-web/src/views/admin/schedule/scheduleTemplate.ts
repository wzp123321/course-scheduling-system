import type { Workbook } from 'exceljs'
import { monthLabel } from '@/utils/date'
import { scheduleSheetNames, type ScheduleExportSlot } from './scheduleExport'

/** 空白排课模板：与标准月历一致，第一行为「时间」+ 时段，左侧为当月每日，单元格留空。 */
export interface ScheduleTemplateInput {
  /** YYYY-MM */
  month: string
  slots: readonly ScheduleExportSlot[]
}

const FONT_NAME = 'Microsoft YaHei'
const THIN_BORDER = {
  top: { style: 'thin' as const, color: { argb: 'FFD9E2EF' } },
  left: { style: 'thin' as const, color: { argb: 'FFD9E2EF' } },
  bottom: { style: 'thin' as const, color: { argb: 'FFD9E2EF' } },
  right: { style: 'thin' as const, color: { argb: 'FFD9E2EF' } },
}

const daysInMonth = (month: string): { year: number; monthNumber: number; days: number } => {
  const [year, rawMonth] = month.split('-').map(Number)
  return { year, monthNumber: rawMonth, days: new Date(year, rawMonth, 0).getDate() }
};

export const buildScheduleTemplateWorkbook = (
  workbook: Workbook,
  input: ScheduleTemplateInput,
): void => {
  const { year, monthNumber, days } = daysInMonth(input.month)
  if (!year || !monthNumber || !Number.isFinite(days)) {
    throw new Error('月份格式非法')
  }
  const sheetName = scheduleSheetNames([`${monthLabel(input.month)}排课模板`])[0]
  const worksheet = workbook.addWorksheet(sheetName, {
    views: [{ state: 'frozen', xSplit: 1, ySplit: 1, topLeftCell: 'B2', activeCell: 'B2', showGridLines: false }],
  })
  worksheet.columns = [{ width: 16 }, ...input.slots.map(() => ({ width: 18 }))]
  worksheet.properties.defaultRowHeight = 30
  worksheet.pageSetup = { orientation: 'landscape', fitToPage: true, fitToWidth: 1, fitToHeight: 0 }

  const headerRow = worksheet.getRow(1)
  headerRow.height = 36
  const dateHeader = headerRow.getCell(1)
  dateHeader.value = '时间'
  dateHeader.font = { name: FONT_NAME, size: 11, bold: true, color: { argb: 'FFFFFFFF' } }
  dateHeader.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF2F65D9' } }
  dateHeader.alignment = { vertical: 'middle', horizontal: 'center' }
  dateHeader.border = THIN_BORDER

  input.slots.forEach((slot, index) => {
    const cell = headerRow.getCell(index + 2)
    cell.value = `${slot.startTime}-${slot.endTime}`
    cell.font = { name: FONT_NAME, size: 11, bold: true, color: { argb: 'FFFFFFFF' } }
    cell.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF2F65D9' } }
    cell.alignment = { vertical: 'middle', horizontal: 'center' }
    cell.border = THIN_BORDER
  })

  for (let day = 1; day <= days; day++) {
    const row = worksheet.getRow(day + 1)
    const dateCell = row.getCell(1)
    dateCell.value = `${monthNumber}月${day}日`
    dateCell.font = { name: FONT_NAME, size: 11, bold: true, color: { argb: 'FF1D2939' } }
    dateCell.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FFF1F5FB' } }
    dateCell.alignment = { vertical: 'middle', horizontal: 'center' }
    dateCell.border = THIN_BORDER

    for (let slotIndex = 0; slotIndex < input.slots.length; slotIndex++) {
      const cell = row.getCell(slotIndex + 2)
      cell.value = null
      cell.border = THIN_BORDER
      cell.alignment = { vertical: 'middle', horizontal: 'center' }
    }
  }
};

export const createScheduleTemplateBlob = async (input: ScheduleTemplateInput): Promise<Blob> => {
  const { default: ExcelJS } = await import('exceljs')
  const workbook = new ExcelJS.Workbook()
  workbook.creator = '课程排课系统'
  workbook.created = new Date()
  workbook.modified = new Date()
  buildScheduleTemplateWorkbook(workbook, input)
  const buffer = await workbook.xlsx.writeBuffer()
  const bytes = new Uint8Array(buffer as unknown as ArrayBuffer)
  const body = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer
  return new Blob([body], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  })
};
