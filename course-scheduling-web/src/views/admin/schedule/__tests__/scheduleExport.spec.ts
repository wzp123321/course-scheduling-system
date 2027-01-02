import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import { createPinia, setActivePinia } from 'pinia'

vi.mock('element-plus', () => ({
  ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn(), info: vi.fn() },
}))

import { useEnumsStore } from '@/stores/enums'
import { useScheduleDraft } from '@/composables/useScheduleDraft'
import { makeConflict, makeCtx, makeGrid } from '@/composables/__tests__/fixtures'
import { useScheduleBoard } from '../useScheduleBoard'
import {
  buildScheduleExportMatrix,
  buildScheduleExportStudents,
  countConflictScheduleExportLessons,
  countDraftScheduleExportLessons,
  countScheduleExportLessons,
  formatScheduleExportTime,
  pickScheduleExportStudents,
  scheduleExportFileBase,
  scheduleSheetNames,
  type ScheduleExportLesson,
  type ScheduleExportMatrix,
  type ScheduleExportStudent,
} from '../scheduleExport'
import { planScheduleImageLayout } from '../scheduleImage'
import type { ScheduleGridVO } from '@/types/schedule'

const setup = (grid: ScheduleGridVO = makeGrid()) => {
  const draft = useScheduleDraft()
  draft.init(grid, makeCtx())
  const gridRef = ref<ScheduleGridVO | null>(grid)
  const board = useScheduleBoard({ draft, grid: gridRef, subjectId: ref(1), loading: ref(false) })
  return { draft, grid: gridRef, board }
};

const makeExportStudent = (id: number, name: string, lessonCount: number): ScheduleExportStudent => {
  const lesson: ScheduleExportLesson = {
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
  }
  return {
    id,
    name,
    gradeLabel: '高一',
    lessons: Array.from({ length: lessonCount }, () => ({ ...lesson })),
  }
};

beforeEach(() => {
  setActivePinia(createPinia())
  useEnumsStore().dict.lessonStatus = [{ code: 'PENDING', label: '待上课' }]
  localStorage.clear()
})

describe('scheduleExport 学生范围与草稿投影', () => {
  it('学生清单包含无课学生和网格中的跨学科学生；按勾选只保留选中学生', () => {
    const grid = makeGrid()
    grid.students.push({ id: 4, name: '李四', gradeCode: 'SENIOR_2', gradeLabel: '高二', unitPrice: 18000 })
    grid.days[0].cells[1].lesson = {
      ...grid.days[0].cells[0].lesson!,
      id: 102,
      studentId: 5,
      studentName: '王芳',
      subjectId: 2,
      subjectName: '数学',
      slotStart: '14:00',
      slotEnd: '15:30',
    }
    const { board } = setup(grid)
    const roster = buildScheduleExportStudents(grid, board.days.value)

    expect(roster.map((student) => [student.id, student.name, student.lessons.length])).toEqual([
      [3, '张伟', 1],
      [4, '李四', 0],
      [5, '王芳', 1],
    ])
    expect(roster[2].lessons[0]).toMatchObject({
      date: '2027-02-06',
      weekdayLabel: '周六',
      slotName: '下午',
      slotStart: '14:00',
      slotEnd: '15:30',
      subjectName: '数学',
      statusLabel: '待上课',
      kind: 'regular',
      draft: false,
    })

    const onlyZhang = pickScheduleExportStudents(roster, [3])
    expect(onlyZhang.map((student) => student.name)).toEqual(['张伟'])
    expect(onlyZhang.flatMap((student) => student.lessons.map((lesson) => lesson.subjectName))).toEqual(['语文'])

    const pickedInOrder = pickScheduleExportStudents(roster, [5, 4, 999, 5])
    expect(pickedInOrder.map((student) => student.id)).toEqual([5, 4])
    expect(countScheduleExportLessons(pickedInOrder)).toBe(1)
  })

  it('导出当前棋盘投影：调课、顺延补课、新增与冲突标记，原格不再导出调走课次', () => {
    const grid = makeGrid()
    grid.students.push({ id: 4, name: '李四', gradeCode: 'SENIOR_2', gradeLabel: '高二', unitPrice: 18000 })
    const { draft, board } = setup(grid)
    draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    draft.makeupDeferred(88, '2027-02-06', 2)
    const added = draft.addFromPool(4, '2027-02-07', 1)
    draft.conflicts.value = { [added.clientId]: makeConflict(added.clientId) }

    const roster = buildScheduleExportStudents(grid, board.days.value)
    const zhang = roster.find((student) => student.id === 3)!
    expect(zhang.lessons.map((lesson) => [lesson.date, lesson.slotName, lesson.kind, lesson.draft])).toEqual([
      ['2027-02-06', '下午', 'makeup', true],
      ['2027-02-07', '下午', 'moved', true],
    ])
    expect(zhang.lessons.every((lesson) => lesson.note === '未保存草稿')).toBe(true)

    const li = roster.find((student) => student.id === 4)!
    expect(li.lessons).toHaveLength(1)
    expect(li.lessons[0]).toMatchObject({
      date: '2027-02-07',
      slotName: '上午',
      kind: 'added',
      kindLabel: '新增',
      draft: true,
      conflict: true,
      note: '未保存草稿（有冲突）',
    })
    expect(countScheduleExportLessons(roster)).toBe(3)
    expect(countDraftScheduleExportLessons(roster)).toBe(3)
    expect(countConflictScheduleExportLessons(roster)).toBe(1)

    const matrix = buildScheduleExportMatrix(grid, board.days.value, [3, 4])
    expect(matrix.days.map((day) => day.cells.map((cell) => cell.studentNames))).toEqual([
      [[], ['张伟']],
      [['李四'], ['张伟']],
    ])
    expect(matrix.days[0].cells[1]).toMatchObject({ draft: true, conflict: false })
    expect(matrix.days[1].cells[0]).toMatchObject({ draft: true, conflict: true })
  })

  it('REMOVE 草稿后的课次不会出现在导出结果中', () => {
    const grid = makeGrid()
    const { draft, board } = setup(grid)
    draft.removeLesson(101)
    const roster = buildScheduleExportStudents(grid, board.days.value)
    expect(roster).toHaveLength(1)
    expect(roster[0].lessons).toEqual([])
    const matrix = buildScheduleExportMatrix(grid, board.days.value, [3])
    expect(matrix.days.flatMap((day) => day.cells.flatMap((cell) => cell.studentNames))).toEqual([])
  })
})

describe('scheduleExport 月历矩阵', () => {
  it('日期是行、时间段是列；只把勾选学生姓名放进对应单元格，未勾选学生不出现', () => {
    const grid = makeGrid()
    grid.students.push({ id: 4, name: '李四', gradeCode: 'SENIOR_2', gradeLabel: '高二', unitPrice: 18000 })
    grid.days[0].cells[1].lesson = {
      ...grid.days[0].cells[0].lesson!,
      id: 102,
      studentId: 4,
      studentName: '李四',
      slotStart: '14:00',
      slotEnd: '15:30',
    }
    const { board } = setup(grid)

    const onlyZhang = buildScheduleExportMatrix(grid, board.days.value, [3])
    expect(onlyZhang.slots.map((slot) => [slot.name, slot.startTime, slot.endTime])).toEqual([
      ['上午', '09:00', '10:30'],
      ['下午', '14:00', '15:30'],
    ])
    expect(onlyZhang.days.map((day) => [day.date, day.weekdayLabel])).toEqual([
      ['2027-02-06', '周六'],
      ['2027-02-07', '周日'],
    ])
    expect(onlyZhang.days.map((day) => day.cells.map((cell) => cell.studentNames))).toEqual([
      [['张伟'], []],
      [[], []],
    ])
    expect(JSON.stringify(onlyZhang)).not.toContain('李四')

    const both = buildScheduleExportMatrix(grid, board.days.value, [3, 4])
    expect(both.days[0].cells.map((cell) => cell.studentNames)).toEqual([['张伟'], ['李四']])
  })

  it('同一格里的多个选中学生都显示；草稿与冲突只标记选中学生的课次', () => {
    const grid = makeGrid()
    grid.students.push({ id: 4, name: '李四', gradeCode: 'SENIOR_2', gradeLabel: '高二', unitPrice: 18000 })
    const { draft, board } = setup(grid)
    const added = draft.addFromPool(4, '2027-02-06', 1)
    draft.conflicts.value = { [added.clientId]: makeConflict(added.clientId) }

    const both = buildScheduleExportMatrix(grid, board.days.value, [3, 4])
    expect(both.days[0].cells[0]).toEqual({
      studentNames: ['张伟', '李四'],
      draft: true,
      conflict: true,
    })
    expect(both.days[0].cells[1].studentNames).toEqual([])
    expect(both.days[1].cells.flatMap((cell) => cell.studentNames)).toEqual([])

    const onlyZhang = buildScheduleExportMatrix(grid, board.days.value, [3])
    expect(onlyZhang.days[0].cells[0]).toEqual({
      studentNames: ['张伟'],
      draft: false,
      conflict: false,
    })
    expect(JSON.stringify(onlyZhang)).not.toContain('李四')
  })
})

describe('scheduleExport 文件名、工作表名与月历版式', () => {
  it('文件名使用月份、首位学生人数和本地时间戳，并清理非法字符', () => {
    expect(
      scheduleExportFileBase([makeExportStudent(1, '张/伟', 0), makeExportStudent(2, '李四', 0)], {
        month: '2027-02',
        subjectName: '语文',
        generatedAt: '2027-02-01 09:05',
      }),
    ).toBe('排课表_2027年2月_张_伟等2人_语文_202702010905')
    expect(formatScheduleExportTime(new Date(2027, 1, 3, 4, 5))).toBe('2027-02-03 04:05')
  })

  it('Excel 工作表名不超过 31 字符、清理非法字符并给重名追加序号', () => {
    const longName = '甲'.repeat(40)
    const names = scheduleSheetNames(['张三/一', '张三/一', longName, longName, '  '])
    expect(names).toHaveLength(5)
    expect(new Set(names.map((name) => name.toLocaleLowerCase())).size).toBe(5)
    for (const name of names) {
      expect(name.length).toBeLessThanOrEqual(31)
      expect(name).not.toMatch(/[\\/?*[\]:]/)
      expect(name.length).toBeGreaterThan(0)
    }
    expect(names[0]).toBe('张三_一')
    expect(names[1]).toBe('张三_一(2)')
    expect(names[2]).toBe(longName.slice(0, 31))
  })

  it('图片按日期行、时段列排版，同一格学生越多该行越高；时段多时横向扩展', () => {
    const cell = (studentNames: string[]) => ({ studentNames, draft: false, conflict: false })
    const matrix: ScheduleExportMatrix = {
      slots: [{ id: 1, name: '上午', startTime: '09:00', endTime: '10:30' }],
      days: [
        { date: '2027-02-06', weekdayLabel: '周六', cells: [cell(['张伟', '李四', '王芳'])] },
        { date: '2027-02-07', weekdayLabel: '周日', cells: [cell([])] },
        { date: '2027-02-08', weekdayLabel: '周一', cells: [cell(['张伟'])] },
      ],
    }
    const layout = planScheduleImageLayout(matrix)
    expect(layout.width).toBe(1120)
    expect(layout.dateColumnWidth).toBe(158)
    expect(layout.slotWidth).toBe(300)
    expect(layout.rowHeights).toEqual([92, 44, 44])
    expect(layout.tableX).toBe(331)
    expect(layout.height).toBeGreaterThan(layout.tableY + layout.headerHeight + layout.bodyHeight)

    const manySlots: ScheduleExportMatrix = {
      slots: Array.from({ length: 8 }, (_, index) => ({
        id: index + 1,
        name: `时段${index + 1}`,
        startTime: '08:00',
        endTime: '09:00',
      })),
      days: matrix.days,
    }
    const wide = planScheduleImageLayout(manySlots)
    expect(wide.width).toBe(1558)
    expect(wide.slotWidth).toBe(166)
    expect(wide.tableX).toBe(36)
  })
})
