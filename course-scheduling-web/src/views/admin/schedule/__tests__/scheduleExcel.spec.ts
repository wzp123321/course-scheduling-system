import { describe, expect, it } from 'vitest'
import ExcelJS from 'exceljs'
import { buildScheduleWorkbook, createScheduleExcelBlob } from '../scheduleExcel'
import type {
  ScheduleExportMatrix,
  ScheduleExportMeta,
  ScheduleExportStudent,
} from '../scheduleExport'

const meta: ScheduleExportMeta = {
  month: '2027-02',
  subjectName: '语文',
  generatedAt: '2027-02-01 09:05',
}

const zhang: ScheduleExportStudent = {
  id: 3,
  name: '张伟',
  gradeLabel: '高一',
  lessons: [
    {
      date: '2027-02-06',
      weekdayLabel: '周六',
      slotName: '上午',
      slotStart: '09:00',
      slotEnd: '10:30',
      subjectName: '语文',
      statusLabel: '待上课',
      kind: 'regular',
      kindLabel: '常规排课',
      draft: false,
      conflict: false,
      note: '',
    },
    {
      date: '2027-02-07',
      weekdayLabel: '周日',
      slotName: '下午',
      slotStart: '14:00',
      slotEnd: '15:30',
      subjectName: '语文',
      statusLabel: '待上课',
      kind: 'moved',
      kindLabel: '调课',
      draft: true,
      conflict: false,
      note: '未保存草稿',
    },
  ],
}

const li: ScheduleExportStudent = {
  id: 4,
  name: '李娜',
  gradeLabel: '高二',
  lessons: [
    {
      ...zhang.lessons[0],
      date: '2027-02-06',
      slotName: '晚自习',
      slotStart: '18:30',
      slotEnd: '20:00',
    },
    {
      ...zhang.lessons[1],
      weekdayLabel: '周日',
      slotName: '下午',
      slotStart: '14:00',
      slotEnd: '15:30',
      kind: 'added',
      kindLabel: '新增',
      conflict: true,
      note: '未保存草稿（有冲突）',
    },
  ],
}

const emptyCell = (studentNames: string[] = []) => ({ studentNames, draft: false, conflict: false })

const matrix: ScheduleExportMatrix = {
  slots: [
    { id: 1, name: '上午', startTime: '09:00', endTime: '10:30' },
    { id: 2, name: '下午', startTime: '14:00', endTime: '15:30' },
    { id: 3, name: '晚自习', startTime: '18:30', endTime: '20:00' },
  ],
  days: [
    { date: '2027-02-06', weekdayLabel: '周六', cells: [emptyCell(['张伟']), emptyCell(), emptyCell(['李娜'])] },
    {
      date: '2027-02-07',
      weekdayLabel: '周日',
      cells: [emptyCell(), { studentNames: ['张伟', '李娜'], draft: true, conflict: true }, emptyCell()],
    },
    { date: '2027-02-08', weekdayLabel: '周一', cells: [emptyCell(), emptyCell(), emptyCell()] },
  ],
}

const text = (workbook: ExcelJS.Workbook): string => {
  const values: string[] = []
  const append = (cell: ExcelJS.Cell) => values.push(String(cell.value ?? ''))
  workbook.worksheets.forEach((worksheet) => worksheet.eachRow((row) => row.eachCell(append)))
  return values.join('\n')
};

describe('scheduleExcel 真实工作簿 · 月历矩阵', () => {
  it('只生成一个月历工作表：左侧日期、表头时间段、单元格是所选学生姓名', async () => {
    const workbook = new ExcelJS.Workbook()
    buildScheduleWorkbook(workbook, [zhang, li], matrix, meta)
    expect(workbook.worksheets.map((sheet) => sheet.name)).toEqual(['2027年2月排课表'])

    const buffer = await workbook.xlsx.writeBuffer()
    const loaded = new ExcelJS.Workbook()
    await loaded.xlsx.load(buffer)
    expect(loaded.worksheets).toHaveLength(1)

    const sheet = loaded.worksheets[0]
    expect([
      sheet.getCell('A1').value,
      sheet.getCell('B1').value,
      sheet.getCell('C1').value,
      sheet.getCell('D1').value,
    ]).toEqual(['日期', '上午\n09:00-10:30', '下午\n14:00-15:30', '晚自习\n18:30-20:00'])
    expect([
      sheet.getCell('A2').value,
      sheet.getCell('B2').value,
      sheet.getCell('C2').value ?? '',
      sheet.getCell('D2').value,
    ]).toEqual(['2027-02-06 周六', '张伟', '', '李娜'])
    expect([
      sheet.getCell('A3').value,
      sheet.getCell('B3').value ?? '',
      sheet.getCell('C3').value,
      sheet.getCell('D3').value ?? '',
    ]).toEqual(['2027-02-07 周日', '', '张伟\n李娜', ''])
    expect([sheet.getCell('A4').value, sheet.getCell('B4').value ?? '', sheet.getCell('C4').value ?? '']).toEqual([
      '2027-02-08 周一',
      '',
      '',
    ])

    // 空单元格留空；原来的“学科/类型/状态/备注”明细列不再出现。
    const allText = text(loaded)
    expect(allText).not.toContain('王芳')
    expect(allText).not.toContain('常规排课')
    expect(allText).not.toContain('未保存草稿（有冲突）')
    expect(sheet.getColumn(5).values.filter(Boolean)).toHaveLength(0)
    expect(sheet.views[0]).toMatchObject({ state: 'frozen', xSplit: 1, ySplit: 1 })
    expect(sheet.getCell('C3').fill).toMatchObject({ type: 'pattern', pattern: 'solid', fgColor: { argb: 'FFFDE8E8' } })

    const noteText = String(sheet.getCell('A6').value ?? '')
    expect(noteText).toContain('本表仅包含所选学生「张伟、李娜」')
    expect(noteText).toContain('2 项为未保存草稿（含 1 项保存冲突）')
  })

  it('只选择一名学生时，其他学生姓名不会进入任何日期单元格', async () => {
    const liOnly: ScheduleExportMatrix = {
      slots: matrix.slots,
      days: [
        { date: '2027-02-06', weekdayLabel: '周六', cells: [emptyCell(), emptyCell(), emptyCell(['李娜'])] },
        {
          date: '2027-02-07',
          weekdayLabel: '周日',
          cells: [emptyCell(), { studentNames: ['李娜'], draft: true, conflict: true }, emptyCell()],
        },
        { date: '2027-02-08', weekdayLabel: '周一', cells: [emptyCell(), emptyCell(), emptyCell()] },
      ],
    }
    const workbook = new ExcelJS.Workbook()
    buildScheduleWorkbook(workbook, [li], liOnly, meta)
    expect(workbook.worksheets).toHaveLength(1)
    expect(workbook.worksheets[0].getCell('D2').value).toBe('李娜')
    expect(workbook.worksheets[0].getCell('C3').value).toBe('李娜')
    expect(workbook.worksheets[0].getCell('B2').value ?? '').toBe('')
    expect(text(workbook)).not.toContain('张伟')
  })

  it('createScheduleExcelBlob 生成可重新打开的 xlsx，网格内容保持一致', async () => {
    const blob = await createScheduleExcelBlob([zhang, li], matrix, meta)
    expect(blob.type).toBe('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')
    expect(blob.size).toBeGreaterThan(1000)
    // jsdom 的 Blob 没有 arrayBuffer()，用 FileReader 取二进制验证产物可被 ExcelJS 重新打开。
    const binary = await new Promise<ArrayBuffer>((resolve, reject) => {
      const reader = new FileReader()
      reader.onload = () => resolve(reader.result as ArrayBuffer)
      reader.onerror = () => reject(reader.error)
      reader.readAsArrayBuffer(blob)
    })
    const loaded = new ExcelJS.Workbook()
    await loaded.xlsx.load(binary)
    expect(loaded.worksheets.map((sheet) => sheet.name)).toEqual(['2027年2月排课表'])
    const sheet = loaded.worksheets[0]
    expect(sheet.getCell('A2').value).toBe('2027-02-06 周六')
    expect(sheet.getCell('B2').value).toBe('张伟')
    expect(sheet.getCell('C3').value).toBe('张伟\n李娜')
  })
})
