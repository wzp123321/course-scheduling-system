import ExcelJS from 'exceljs'
import { downloadBlob } from '@/utils/download'
import type { StudentCreateReq, StudentListItemVO } from '@/types/student'
import type { DictItem, Option } from '@/types/common'

export interface StudentSubjectColumn {
  id: number
  name: string
}

const BASE_HEADERS = ['姓名', '性别', '年级', '家长联系人', '家长电话', '就读学校', '家庭住址', '备注']
const FONT_NAME = 'Microsoft YaHei'
const MAX_IMPORT_ROWS = 200

/**
 * exceljs 4.4 的类型声明里把 `Worksheet.dataValidations` 注释掉了（index.d.ts），
 * 运行时该属性存在（add(range, validation) 与 model 读取），这里做最小类型补充。
 */
interface WorksheetDataValidations {
  add(range: string, validation: Record<string, unknown>): void
  readonly model?: Record<string, unknown>
}

const dataValidationsOf = (sheet: ExcelJS.Worksheet): WorksheetDataValidations => {
  return (sheet as unknown as { dataValidations: WorksheetDataValidations }).dataValidations
};

const priceHeader = (name: string): string => {
  return `${name}单价(元)`
};

const headersOf = (subjects: readonly StudentSubjectColumn[]): string[] => {
  return [...BASE_HEADERS, ...subjects.map((s) => priceHeader(s.name))]
};

const cellText = (row: ExcelJS.Row | unknown[], index: number): string => {
  const cell = Array.isArray(row) ? row[index] : row.getCell(index + 1)
  if (!cell) return ''
  const value = Array.isArray(row) ? cell : (cell as ExcelJS.Cell).value
  if (value === null || value === undefined) return ''
  if (typeof value === 'object') {
    if ('text' in value && typeof value.text === 'string') return value.text.trim()
    if ('result' in value) return String(value.result ?? '').trim()
    if (value instanceof Date) return value.toISOString().slice(0, 10)
    if ('richText' in value && Array.isArray(value.richText)) {
      return value.richText.map((part: { text?: string }) => part.text ?? '').join('').trim()
    }
  }
  return String(value).trim()
};

const styleHeader = (worksheet: ExcelJS.Worksheet, headers: readonly string[]): void => {
  worksheet.columns = headers.map((title) => ({ header: title, key: title, width: Math.max(14, title.length * 2 + 4) }))
  const row = worksheet.getRow(1)
  row.height = 26
  row.font = { name: FONT_NAME, size: 11, bold: true, color: { argb: 'FFFFFFFF' } }
  row.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF2B62E6' } }
  row.alignment = { vertical: 'middle', horizontal: 'center' }
};

const buildWorkbook = async (
  headers: readonly string[],
  data: readonly (readonly string[])[],
  gradeLabels: readonly string[] = [],
): Promise<Blob> => {
  const workbook = new ExcelJS.Workbook()
  const sheet = workbook.addWorksheet('学生档案', { views: [{ state: 'frozen', ySplit: 1 }] })
  styleHeader(sheet, headers)
  for (const values of data) {
    const row = sheet.addRow(values)
    row.font = { name: FONT_NAME, size: 10 }
    row.alignment = { vertical: 'middle' }
  }
  const gradeIndex = headers.indexOf('年级')
  if (gradeIndex >= 0 && gradeLabels.length > 0) {
    const col = sheet.getColumn(gradeIndex + 1).letter
    const lastRow = Math.max(MAX_IMPORT_ROWS + 1, data.length + 1)
    dataValidationsOf(sheet).add(`${col}2:${col}${lastRow}`, {
      type: 'list',
      allowBlank: true,
      formulae: [`"${gradeLabels.join(',')}"`],
      showErrorMessage: true,
      errorStyle: 'stop',
      errorTitle: '年级无效',
      error: '请从下拉列表中选择年级',
    })
  }
  const buffer = await workbook.xlsx.writeBuffer()
  return new Blob([buffer], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  })
};

/** 按当前列表筛选结果导出学生档案（单价列与当前启用学科一致）。 */
export const buildStudentExportBlob = async (
  rows: readonly StudentListItemVO[],
  subjects: readonly StudentSubjectColumn[],
  gradeItems: readonly DictItem[],
  genderOptions: readonly Option[],
): Promise<Blob> => {
  const gradeLabel = (code: string) => gradeItems.find((item) => item.code === code)?.label ?? code
  const genderLabel = (code: string) => genderOptions.find((item) => item.value === code)?.label ?? code
  return buildWorkbook(
    headersOf(subjects),
    rows.map((s) => [
      s.name,
      genderLabel(s.gender),
      gradeLabel(s.gradeCode),
      s.parentName,
      s.parentPhone,
      s.school,
      s.address,
      s.remark,
      ...subjects.map((subject) => {
        const price = s.prices.find((p) => p.subjectId === subject.id)
        return price ? (price.unitPrice / 100).toFixed(2) : ''
      }),
    ]),
    gradeItems.filter((item) => item.enabled).map((item) => item.label),
  )
};

/** 下载导入模板（表头 + 1 行示例，年级列为启用年级下拉，不含真实数据）。 */
export const downloadStudentTemplate = async (
  subjects: readonly StudentSubjectColumn[],
  gradeLabels: readonly string[] = [],
): Promise<void> => {
  const blob = await buildWorkbook(
    headersOf(subjects),
    [
      ['张三', '男', '三年级', '张家长', '13800138000', '示例小学', '浙江省杭州市西湖区文三路100号', '', ...subjects.map(() => '200')],
    ],
    gradeLabels,
  )
  downloadBlob(blob, '学生导入模板.xlsx')
};

export interface StudentParseResult {
  rows: StudentCreateReq[]
  errors: string[]
}

const parseCsv = (text: string): string[][] => {
  const lines = text.replace(/^\uFEFF/, '').split(/\r?\n/).filter((line) => line.trim() !== '')
  return lines.map((line) => {
    const cells: string[] = []
    let current = ''
    let quoted = false
    for (let i = 0; i < line.length; i++) {
      const ch = line[i]
      if (ch === '"') {
        if (quoted && line[i + 1] === '"') {
          current += '"'
          i++
        } else {
          quoted = !quoted
        }
      } else if (ch === ',' && !quoted) {
        cells.push(current.trim())
        current = ''
      } else {
        current += ch
      }
    }
    cells.push(current.trim())
    return cells
  })
};

const yuanToCents = (text: string): number | null => {
  if (!text) return null
  const value = Number(text)
  if (!Number.isFinite(value) || value <= 0 || value > 99999) return null
  return Math.round(value * 100)
};

const genderCode = (text: string, genderOptions: readonly Option[]): string => {
  if (!text) return ''
  const hit = genderOptions.find((item) => item.value === text || item.label === text)
  return hit ? String(hit.value) : ''
};

const gradeCode = (text: string, gradeItems: readonly DictItem[]): string => {
  if (!text) return ''
  const hit = gradeItems.find((item) => item.code === text || item.label === text)
  return hit ? hit.code : text
};

const readFileBuffer = (file: File): Promise<ArrayBuffer> => {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(reader.result as ArrayBuffer)
    reader.onerror = () => reject(new Error('文件读取失败'))
    reader.readAsArrayBuffer(file)
  })
};

/** 解析 .xlsx / .csv 导入文件；返回结构化建档请求与行级解析错误。 */
export const parseStudentImportFile = async (
  file: File,
  subjects: readonly StudentSubjectColumn[],
  gradeItems: readonly DictItem[],
  genderOptions: readonly Option[],
): Promise<StudentParseResult> => {
  const buffer = await readFileBuffer(file)
  let table: (ExcelJS.Row | unknown[])[]
  if (file.name.toLowerCase().endsWith('.csv')) {
    table = parseCsv(new TextDecoder('utf-8').decode(buffer))
  } else {
    const workbook = new ExcelJS.Workbook()
    await workbook.xlsx.load(buffer)
    const sheet = workbook.worksheets[0]
    if (!sheet) return { rows: [], errors: ['文件中没有工作表'] }
    table = sheet.getRows(1, sheet.rowCount) ?? []
  }

  if (table.length === 0) return { rows: [], errors: ['文件为空'] }
  const header = table[0]
  const headers = headersOf(subjects)
  const indexOf = (title: string) =>
    Array.from({ length: headers.length }, (_, i) => i).find((i) => cellText(header, i) === title) ?? -1
  const col = {
    name: indexOf('姓名'),
    gender: indexOf('性别'),
    grade: indexOf('年级'),
    parentName: indexOf('家长联系人'),
    parentPhone: indexOf('家长电话'),
    school: indexOf('就读学校'),
    address: indexOf('家庭住址'),
    remark: indexOf('备注'),
    prices: subjects.map((s) => indexOf(priceHeader(s.name))),
  }

  const rows: StudentCreateReq[] = []
  const errors: string[] = []
  if (col.name < 0 || col.grade < 0) {
    return { rows: [], errors: ['表头缺少「姓名」或「年级」列，请下载导入模板'] }
  }
  const dataRows = table.slice(1)
  if (dataRows.length > MAX_IMPORT_ROWS) {
    return { rows: [], errors: [`单次最多导入 ${MAX_IMPORT_ROWS} 行，当前 ${dataRows.length} 行`] }
  }

  dataRows.forEach((raw, idx) => {
    const lineNo = idx + 2
    const name = cellText(raw, col.name)
    const grade = cellText(raw, col.grade)
    if (!name && !grade && col.prices.every((i) => i < 0 || !cellText(raw, i))) return
    if (!name) {
      errors.push(`第 ${lineNo} 行：姓名不能为空`)
      return
    }
    if (!grade) {
      errors.push(`第 ${lineNo} 行（${name}）：年级不能为空`)
      return
    }
    const prices: StudentCreateReq['prices'] = []
    let invalidPrice = false
    subjects.forEach((subject, sIdx) => {
      const idxCol = col.prices[sIdx]
      if (idxCol < 0) return
      const text = cellText(raw, idxCol)
      if (!text) return
      const cents = yuanToCents(text)
      if (cents === null) {
        invalidPrice = true
        errors.push(`第 ${lineNo} 行（${name}）：${priceHeader(subject.name)}须为 0.01–99999 的数字`)
        return
      }
      prices.push({ subjectId: subject.id, unitPrice: cents })
    })
    if (prices.length === 0 && !invalidPrice) {
      errors.push(`第 ${lineNo} 行（${name}）：请填写至少一科单价`)
      return
    }
    if (prices.length === 0) return
    const gender = genderCode(cellText(raw, col.gender), genderOptions)
    rows.push({
      name,
      gender,
      gradeCode: gradeCode(grade, gradeItems),
      parentName: col.parentName >= 0 ? cellText(raw, col.parentName) : '',
      parentPhone: col.parentPhone >= 0 ? cellText(raw, col.parentPhone) : '',
      school: col.school >= 0 ? cellText(raw, col.school) : '',
      address: col.address >= 0 ? cellText(raw, col.address) : '',
      remark: col.remark >= 0 ? cellText(raw, col.remark) : '',
      prices,
    })
  })
  return { rows, errors }
};
