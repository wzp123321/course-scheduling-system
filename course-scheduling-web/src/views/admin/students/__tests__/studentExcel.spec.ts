import { describe, expect, it, vi } from 'vitest'
import ExcelJS from 'exceljs'
import { buildStudentExportBlob, downloadStudentTemplate, parseStudentImportFile } from '../studentExcel'
import type { DictItem, Option } from '@/types/common'
import type { StudentListItemVO } from '@/types/student'

const downloaded: Blob[] = []
vi.mock('@/utils/download', () => ({
  downloadBlob: (blob: Blob) => { downloaded.push(blob) },
}))

const subjects = [{ id: 1, name: '语文' }]
const gradeItems: DictItem[] = [
  { code: 'PRIMARY_3', label: '三年级', enabled: true, sortOrder: 30 },
]
const genderOptions: Option[] = [
  { value: 'MALE', label: '男' },
  { value: 'FEMALE', label: '女' },
]

const readWorkbook = async (blob: Blob): Promise<ExcelJS.Workbook> => {
  const buffer = await new Promise<ArrayBuffer>((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(reader.result as ArrayBuffer)
    reader.onerror = () => reject(reader.error)
    reader.readAsArrayBuffer(blob)
  })
  const wb = new ExcelJS.Workbook()
  await wb.xlsx.load(buffer)
  return wb
};

const gradeValidation = (wb: ExcelJS.Workbook): Record<string, { type?: string }> => {
  // exceljs 类型声明未暴露 dataValidations，运行时存在
  const sheet = wb.getWorksheet('学生档案') as unknown as
    | { dataValidations?: { model?: Record<string, { type?: string }> } }
    | undefined
  return sheet?.dataValidations?.model ?? {}
};

describe('studentExcel', () => {
  it('parses csv with label mapping and skips invalid rows', async () => {
    const csv = [
      '姓名,性别,年级,家长联系人,家长电话,就读学校,家庭住址,备注,语文单价(元)',
      '张三,男,三年级,张家长,13800138000,示例小学,地址1,,200',
      '李四,男,三年级,李家长,13800138001,示例小学,地址2,,abc',
    ].join('\n')
    const file = new File([csv], 'students.csv', { type: 'text/csv' })
    const result = await parseStudentImportFile(file, subjects, gradeItems, genderOptions)
    expect(result.rows).toEqual([
      {
        name: '张三',
        gender: 'MALE',
        gradeCode: 'PRIMARY_3',
        parentName: '张家长',
        parentPhone: '13800138000',
        school: '示例小学',
        address: '地址1',
        remark: '',
        prices: [{ subjectId: 1, unitPrice: 20000 }],
      },
    ])
    expect(result.errors).toHaveLength(1)
    expect(result.errors[0]).toContain('第 3 行')
  })

  it('exports xlsx that can be imported back', async () => {
    const row: StudentListItemVO = {
      id: 1,
      name: '王五',
      gender: 'FEMALE',
      genderLabel: '女',
      gradeCode: 'PRIMARY_3',
      gradeLabel: '三年级',
      status: 'ACTIVE',
      statusLabel: '在读',
      parentName: '王家长',
      parentPhone: '13800138002',
      school: '示例小学',
      address: '',
      remark: '',
      prices: [{ subjectId: 1, subjectName: '语文', unitPrice: 18000 }],
      createdAt: '2026-12-28 10:00:00',
      updatedAt: '2026-12-28 10:00:00',
    }
    const blob = await buildStudentExportBlob([row], subjects, gradeItems, genderOptions)
    const file = new File([blob], 'students.xlsx')
    const result = await parseStudentImportFile(file, subjects, gradeItems, genderOptions)
    expect(result.errors).toEqual([])
    expect(result.rows).toHaveLength(1)
    expect(result.rows[0].name).toBe('王五')
    expect(result.rows[0].gradeCode).toBe('PRIMARY_3')
    expect(result.rows[0].prices).toEqual([{ subjectId: 1, unitPrice: 18000 }])
    const validation = gradeValidation(await readWorkbook(blob))
    expect(validation.C2?.type).toBe('list')
  })

  it('template grade column has dropdown validation for enabled grades', async () => {
    await downloadStudentTemplate(subjects, ['一年级', '三年级'])
    // ExcelJS 读回时按单元格展开范围，不保留 sqref
    const validation = gradeValidation(await readWorkbook(downloaded[0]))
    expect(Object.keys(validation)).toContain('C2')
    expect(Object.keys(validation)).toContain('C201')
    expect(validation.C2?.type).toBe('list')
  })
})
