import { monthLabel } from '@/utils/date'
import { downloadBlob } from '@/utils/download'
import { createScheduleExcelBlob } from './scheduleExcel'
import { renderScheduleImage } from './scheduleImage'
import { createScheduleTemplateBlob, type ScheduleTemplateInput } from './scheduleTemplate'
import {
  scheduleExportFileBase,
  type ScheduleExportFormat,
  type ScheduleExportMatrix,
  type ScheduleExportMeta,
  type ScheduleExportStudent,
} from './scheduleExport'

/**
 * 生成并下载所选学生的月历课表。
 * Excel 与图片均为同一套「日期 × 时间段」网格，单元格只出现所选学生。
 * 两种格式都只生成 1 个文件，返回生成的文件数供页面提示。
 */
export const exportScheduleFiles = async (
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
  format: ScheduleExportFormat,
): Promise<number> => {
  if (students.length === 0) throw new Error('请选择要导出的学生')
  const baseName = scheduleExportFileBase(students, meta)
  if (format === 'xlsx') {
    const blob = await createScheduleExcelBlob(students, matrix, meta)
    downloadBlob(blob, `${baseName}.xlsx`)
    return 1
  }

  const blob = await renderScheduleImage(students, matrix, meta)
  downloadBlob(blob, `${baseName}.png`)
  return 1
};

/** 生成并下载空白排课模板（日期 × 时段，单元格留空）。 */
export const exportScheduleTemplate = async (input: ScheduleTemplateInput): Promise<void> => {
  const blob = await createScheduleTemplateBlob(input)
  downloadBlob(blob, `排课模板_${monthLabel(input.month).replace(/\s+/g, '')}.xlsx`)
};
