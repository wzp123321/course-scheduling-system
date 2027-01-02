import { monthLabel } from '@/utils/date'
import {
  countConflictScheduleExportLessons,
  countDraftScheduleExportLessons,
  type ScheduleExportMatrix,
  type ScheduleExportMeta,
  type ScheduleExportStudent,
} from './scheduleExport'

export const SCHEDULE_IMAGE_WIDTH = 1120
const PAGE_PADDING = 36
const DATE_COLUMN_WIDTH = 158
const MIN_SLOT_WIDTH = 166
const MAX_SLOT_WIDTH = 300
const TABLE_TOP = PAGE_PADDING + 86
const HEADER_HEIGHT = 58
const MIN_ROW_HEIGHT = 44
const NAME_LINE_HEIGHT = 24
const ROW_VERTICAL_PADDING = 20
const FOOTER_GAP = 24
const FOOTER_HEIGHT = 40
const MAX_CANVAS_PIXEL_HEIGHT = 30000
const MAX_RENDER_SCALE = 2
const FONT_FAMILY = '"Microsoft YaHei", "PingFang SC", "Noto Sans SC", sans-serif'

const COLOR = {
  text: '#1d2939',
  secondary: '#667085',
  muted: '#98a2b3',
  primary: '#2f65d9',
  border: '#d9e2ef',
  rowLine: '#e8eef6',
  zebra: '#f7f9fc',
  dateFill: '#f1f5fb',
  draft: '#fff7e6',
  draftText: '#9a5b00',
  conflict: '#fde8e8',
  conflictText: '#b42318',
  white: '#ffffff',
} as const

export interface ScheduleImageLayout {
  width: number
  height: number
  tableX: number
  tableY: number
  tableWidth: number
  dateColumnWidth: number
  slotWidth: number
  headerHeight: number
  rowHeights: number[]
  bodyHeight: number
  footerTop: number
}

/**
 * 月历版式：日期是行、时间段是列，单元格留给自己需要显示的学生姓名。
 * 时段列过少时保持最大列宽并居中，时段过多时横向扩展，避免挤压姓名。
 */
export const planScheduleImageLayout = (matrix: ScheduleExportMatrix): ScheduleImageLayout => {
  const slotCount = matrix.slots.length
  const availableForSlots = SCHEDULE_IMAGE_WIDTH - PAGE_PADDING * 2 - DATE_COLUMN_WIDTH
  const slotWidth =
    slotCount === 0
      ? 0
      : Math.max(MIN_SLOT_WIDTH, Math.min(MAX_SLOT_WIDTH, availableForSlots / slotCount))
  const tableWidth = DATE_COLUMN_WIDTH + slotCount * slotWidth
  const width = Math.max(SCHEDULE_IMAGE_WIDTH, Math.ceil(tableWidth + PAGE_PADDING * 2))
  const tableX = Math.round((width - tableWidth) / 2)
  const rowHeights = matrix.days.map((day) => {
    const maxNames = Math.max(1, ...day.cells.map((cell) => cell.studentNames.length))
    return Math.max(MIN_ROW_HEIGHT, maxNames * NAME_LINE_HEIGHT + ROW_VERTICAL_PADDING)
  })
  const bodyHeight = rowHeights.reduce((sum, height) => sum + height, 0)
  const footerTop = TABLE_TOP + HEADER_HEIGHT + bodyHeight + FOOTER_GAP
  const height = footerTop + FOOTER_HEIGHT + PAGE_PADDING
  return {
    width,
    height,
    tableX,
    tableY: TABLE_TOP,
    tableWidth,
    dateColumnWidth: DATE_COLUMN_WIDTH,
    slotWidth,
    headerHeight: HEADER_HEIGHT,
    rowHeights,
    bodyHeight,
    footerTop,
  }
};

const roundedRect = (
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  width: number,
  height: number,
  radius: number,
): void => {
  const r = Math.min(radius, width / 2, height / 2)
  ctx.beginPath()
  ctx.moveTo(x + r, y)
  ctx.arcTo(x + width, y, x + width, y + height, r)
  ctx.arcTo(x + width, y + height, x, y + height, r)
  ctx.arcTo(x, y + height, x, y, r)
  ctx.arcTo(x, y, x + width, y, r)
  ctx.closePath()
};

const ellipsis = (ctx: CanvasRenderingContext2D, text: string, maxWidth: number): string => {
  if (maxWidth <= 0) return ''
  if (ctx.measureText(text).width <= maxWidth) return text
  const chars = Array.from(text)
  while (chars.length > 0 && ctx.measureText(`${chars.join('')}…`).width > maxWidth) chars.pop()
  return chars.length > 0 ? `${chars.join('')}…` : ''
};

const slotCaption = (slot: ScheduleExportMatrix['slots'][number]): string => {
  if (!slot.startTime || !slot.endTime) return ''
  return `${slot.startTime}-${slot.endTime}`
};

const drawPageHeader = (
  ctx: CanvasRenderingContext2D,
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
  layout: ScheduleImageLayout,
): void => {
  const { width, tableX, tableWidth } = layout
  ctx.fillStyle = COLOR.white
  ctx.fillRect(0, 0, width, layout.height)
  ctx.fillStyle = COLOR.primary
  ctx.fillRect(0, 0, width, 7)
  ctx.textBaseline = 'middle'
  ctx.textAlign = 'left'

  // 标题区不属于表格内容：表格第一列仍是日期，第一行仍是时段。
  ctx.fillStyle = COLOR.text
  ctx.font = `700 30px ${FONT_FAMILY}`
  ctx.fillText(`${monthLabel(meta.month)}排课表`, tableX, 53)
  ctx.fillStyle = COLOR.secondary
  ctx.font = `400 13px ${FONT_FAMILY}`
  ctx.textAlign = 'right'
  ctx.fillText(`共 ${matrix.days.length} 天 · ${matrix.slots.length} 个时段`, tableX + tableWidth, 55)

  ctx.textAlign = 'left'
  const names = students.map((student) => student.name).join('、')
  const totalLessons = students.reduce((total, student) => total + student.lessons.length, 0)
  const subtitle = `学科：${meta.subjectName}　所选学生（${students.length}人）：${names}　共 ${totalLessons} 节`
  ctx.fillStyle = COLOR.secondary
  ctx.font = `400 14px ${FONT_FAMILY}`
  ctx.fillText(ellipsis(ctx, subtitle, tableWidth), tableX, 83)
};

const drawTableHeader = (ctx: CanvasRenderingContext2D, matrix: ScheduleExportMatrix, layout: ScheduleImageLayout): void => {
  const { tableX, tableY, tableWidth, dateColumnWidth, slotWidth, headerHeight } = layout
  ctx.fillStyle = COLOR.primary
  roundedRect(ctx, tableX, tableY, tableWidth, headerHeight, 10)
  ctx.fill()
  ctx.fillStyle = COLOR.white
  ctx.textAlign = 'center'
  ctx.font = `700 17px ${FONT_FAMILY}`
  ctx.fillText('日期', tableX + dateColumnWidth / 2, tableY + headerHeight / 2)
  matrix.slots.forEach((slot, slotIndex) => {
    const centerX = tableX + dateColumnWidth + slotWidth * (slotIndex + 0.5)
    const timeRange = slotCaption(slot)
    if (timeRange) {
      ctx.fillStyle = COLOR.white
      ctx.font = `700 16px ${FONT_FAMILY}`
      ctx.fillText(ellipsis(ctx, slot.name, slotWidth - 16), centerX, tableY + 21)
      ctx.font = `400 12px ${FONT_FAMILY}`
      ctx.fillText(ellipsis(ctx, timeRange, slotWidth - 16), centerX, tableY + 41)
    } else {
      ctx.font = `700 16px ${FONT_FAMILY}`
      ctx.fillText(ellipsis(ctx, slot.name, slotWidth - 16), centerX, tableY + headerHeight / 2)
    }
  })
};

const drawTableBody = (ctx: CanvasRenderingContext2D, matrix: ScheduleExportMatrix, layout: ScheduleImageLayout): void => {
  const { tableX, tableY, dateColumnWidth, slotWidth, headerHeight, rowHeights } = layout
  let rowTop = tableY + headerHeight
  matrix.days.forEach((day, dayIndex) => {
    const rowHeight = rowHeights[dayIndex]
    const centerY = rowTop + rowHeight / 2

    ctx.fillStyle = COLOR.dateFill
    ctx.fillRect(tableX, rowTop, dateColumnWidth, rowHeight)
    ctx.fillStyle = COLOR.text
    ctx.textAlign = 'center'
    ctx.font = `700 14px ${FONT_FAMILY}`
    ctx.fillText(ellipsis(ctx, day.date, dateColumnWidth - 20), tableX + dateColumnWidth / 2, centerY - 8)
    ctx.fillStyle = COLOR.secondary
    ctx.font = `400 12px ${FONT_FAMILY}`
    ctx.fillText(ellipsis(ctx, day.weekdayLabel, dateColumnWidth - 20), tableX + dateColumnWidth / 2, centerY + 11)

    day.cells.forEach((cell, slotIndex) => {
      const cellX = tableX + dateColumnWidth + slotWidth * slotIndex
      const fill = cell.conflict
        ? COLOR.conflict
        : cell.draft
          ? COLOR.draft
          : dayIndex % 2 === 1
            ? COLOR.zebra
            : COLOR.white
      ctx.fillStyle = fill
      ctx.fillRect(cellX, rowTop, slotWidth, rowHeight)
      if (cell.studentNames.length === 0) return
      ctx.textAlign = 'center'
      ctx.fillStyle = cell.conflict ? COLOR.conflictText : cell.draft ? COLOR.draftText : COLOR.text
      ctx.font = `600 16.5px ${FONT_FAMILY}`
      const firstCenterY = centerY - ((cell.studentNames.length - 1) * NAME_LINE_HEIGHT) / 2
      cell.studentNames.forEach((name, nameIndex) => {
        ctx.fillText(
          ellipsis(ctx, name, slotWidth - 20),
          cellX + slotWidth / 2,
          firstCenterY + nameIndex * NAME_LINE_HEIGHT,
        )
      })
    })
    rowTop += rowHeight
  })
};

const drawTableGrid = (ctx: CanvasRenderingContext2D, matrix: ScheduleExportMatrix, layout: ScheduleImageLayout): void => {
  const { tableX, tableY, tableWidth, dateColumnWidth, slotWidth, headerHeight, rowHeights } = layout
  ctx.strokeStyle = COLOR.rowLine
  ctx.lineWidth = 1
  ctx.beginPath()
  let lineY = tableY + headerHeight
  for (let index = 0; index < matrix.days.length - 1; index += 1) {
    lineY += rowHeights[index]
    ctx.moveTo(tableX + 1, lineY + 0.5)
    ctx.lineTo(tableX + tableWidth - 1, lineY + 0.5)
  }
  for (let index = 0; index <= matrix.slots.length; index += 1) {
    const x = tableX + dateColumnWidth + slotWidth * index + 0.5
    ctx.moveTo(x, tableY + headerHeight)
    ctx.lineTo(x, tableY + headerHeight + layout.bodyHeight)
  }
  ctx.stroke()
  ctx.strokeStyle = COLOR.border
  ctx.lineWidth = 1.4
  ctx.strokeRect(tableX, tableY, tableWidth, headerHeight + layout.bodyHeight)
};

const drawPageFooter = (
  ctx: CanvasRenderingContext2D,
  layout: ScheduleImageLayout,
  meta: ScheduleExportMeta,
  totalLessons: number,
  draftCount: number,
  conflictCount: number,
): void => {
  const { tableX, tableWidth, footerTop } = layout
  ctx.strokeStyle = COLOR.rowLine
  ctx.lineWidth = 1
  ctx.beginPath()
  ctx.moveTo(tableX, footerTop - 7)
  ctx.lineTo(tableX + tableWidth, footerTop - 7)
  ctx.stroke()

  ctx.textBaseline = 'middle'
  ctx.textAlign = 'left'
  ctx.fillStyle = COLOR.secondary
  ctx.font = `400 12.5px ${FONT_FAMILY}`
  const exportTime = `导出时间：${meta.generatedAt}`
  ctx.textAlign = 'right'
  ctx.fillText(exportTime, tableX + tableWidth, footerTop + 12)
  const timeWidth = ctx.measureText(exportTime).width
  ctx.textAlign = 'left'
  let scopeText = `仅包含所选学生的排课　共 ${totalLessons} 节`
  ctx.fillStyle = draftCount > 0 ? COLOR.draftText : COLOR.secondary
  if (draftCount > 0) {
    scopeText += `　含 ${draftCount} 项未保存草稿${conflictCount ? `（${conflictCount} 项冲突）` : ''}`
  }
  ctx.fillText(ellipsis(ctx, scopeText, tableWidth - timeWidth - 28), tableX, footerTop + 12)
};

const drawPage = (
  ctx: CanvasRenderingContext2D,
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
  layout: ScheduleImageLayout,
): void => {
  const totalLessons = students.reduce((total, student) => total + student.lessons.length, 0)
  const draftCount = countDraftScheduleExportLessons(students)
  const conflictCount = countConflictScheduleExportLessons(students)
  drawPageHeader(ctx, students, matrix, meta, layout)
  drawTableHeader(ctx, matrix, layout)
  drawTableBody(ctx, matrix, layout)
  drawTableGrid(ctx, matrix, layout)
  drawPageFooter(ctx, layout, meta, totalLessons, draftCount, conflictCount)
};

const toPngBlob = (canvas: HTMLCanvasElement): Promise<Blob> => {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => {
      if (blob) resolve(blob)
      else reject(new Error('排课图片生成失败，请重试或改用 Excel 导出'))
    }, 'image/png')
  })
};

/** 为所选学生生成一张完整的月历课表图片：行是日期，列是时段，单元格是学生。 */
export const renderScheduleImage = async (
  students: readonly ScheduleExportStudent[],
  matrix: ScheduleExportMatrix,
  meta: ScheduleExportMeta,
): Promise<Blob> => {
  const layout = planScheduleImageLayout(matrix)
  if (layout.height > MAX_CANVAS_PIXEL_HEIGHT) {
    throw new Error('排课内容过多，图片过大，请改用 Excel 导出')
  }
  const scale = Math.min(MAX_RENDER_SCALE, MAX_CANVAS_PIXEL_HEIGHT / layout.height)
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(layout.width * scale)
  canvas.height = Math.round(layout.height * scale)
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('当前浏览器不支持图片生成，请改用 Excel 导出')
  ctx.scale(scale, scale)
  drawPage(ctx, students, matrix, meta, layout)
  return toPngBlob(canvas)
};
