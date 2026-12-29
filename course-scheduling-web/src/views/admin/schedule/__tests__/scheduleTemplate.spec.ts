import { describe, expect, it } from 'vitest'
import ExcelJS from 'exceljs'
import { buildScheduleTemplateWorkbook, createScheduleTemplateBlob } from '../scheduleTemplate'
import type { ScheduleExportSlot } from '../scheduleExport'

const slots: ScheduleExportSlot[] = [
  { id: 1, name: '上午', startTime: '10:00', endTime: '12:00' },
  { id: 2, name: '下午1', startTime: '13:30', endTime: '15:30' },
  { id: 3, name: '下午2', startTime: '14:00', endTime: '16:00' },
]

describe('scheduleTemplate 空白排课模板', () => {
  it('表头为时间+时段，左侧为当月每日，单元格留空', () => {
    const workbook = new ExcelJS.Workbook()
    buildScheduleTemplateWorkbook(workbook, { month: '2027-01', slots })
    const sheet = workbook.worksheets[0]

    expect(sheet.rowCount).toBe(32)
    expect(sheet.columnCount).toBe(4)
    expect([sheet.getCell('A1').value, sheet.getCell('B1').value, sheet.getCell('C1').value, sheet.getCell('D1').value])
      .toEqual(['时间', '10:00-12:00', '13:30-15:30', '14:00-16:00'])
    expect(sheet.getCell('A2').value).toBe('1月1日')
    expect(sheet.getCell('A32').value).toBe('1月31日')
    expect(sheet.getCell('B2').value).toBeNull()
    expect(sheet.getCell('D32').value).toBeNull()
  })

  it('按月份天数生成行，并输出 Excel 文件 Blob', async () => {
    const workbook = new ExcelJS.Workbook()
    buildScheduleTemplateWorkbook(workbook, { month: '2027-02', slots })
    expect(workbook.worksheets[0].rowCount).toBe(29)

    const blob = await createScheduleTemplateBlob({ month: '2027-02', slots })
    expect(blob.size).toBeGreaterThan(0)
    expect(blob.type).toContain('spreadsheetml')
  })
})
