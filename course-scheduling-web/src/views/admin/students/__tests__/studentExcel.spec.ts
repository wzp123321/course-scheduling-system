import { describe, expect, it } from 'vitest'
import { buildStudentExportBlob, parseStudentImportFile } from '../studentExcel'
import type { DictItem, Option } from '@/types/common'
import type { StudentListItemVO } from '@/types/student'

const subjects = [{ id: 1, name: '语文' }]
const gradeItems: DictItem[] = [
  { code: 'PRIMARY_3', label: '三年级', enabled: true, sortOrder: 30 },
]
const genderOptions: Option[] = [
  { value: 'MALE', label: '男' },
  { value: 'FEMALE', label: '女' },
]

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
  })
})
