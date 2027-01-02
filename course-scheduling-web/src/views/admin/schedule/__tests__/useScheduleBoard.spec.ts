import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { useEnumsStore } from '@/stores/enums'

const elMessage = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn(), info: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

import { useScheduleDraft } from '@/composables/useScheduleDraft'
import { makeConflict, makeCtx, makeGrid } from '@/composables/__tests__/fixtures'
import { conflictTooltip, toApiChange, useScheduleBoard } from '../useScheduleBoard'
import type { BoardChip, DragPayload } from '../useScheduleBoard'
import type { ScheduleGridVO } from '@/types/schedule'

const setup = (grid: ScheduleGridVO = makeGrid()) => {
  const draft = useScheduleDraft()
  draft.init(grid, makeCtx())
  const gridRef = ref<ScheduleGridVO | null>(grid)
  const subjectId = ref<number | null>(1)
  const loading = ref(false)
  const board = useScheduleBoard({ draft, grid: gridRef, subjectId, loading })
  return { draft, grid: gridRef, subjectId, board }
};

const dragEvent = () => {
  const setData = vi.fn()
  const event = {
    dataTransfer: { setData, effectAllowed: '' },
    preventDefault: vi.fn(),
  }
  return { event: event as unknown as DragEvent, setData, raw: event }
};

const emptyCellChip = (chips: BoardChip[]) => chips[0]

beforeEach(() => {
  setActivePinia(createPinia())
  useEnumsStore().dict.lessonStatus = [{ code: 'PENDING', label: '待上课' }]
  localStorage.clear()
  for (const fn of Object.values(elMessage)) fn.mockClear()
})

describe('useScheduleBoard buildBoard 投影', () => {
  it('基线课次生成 server chip，日期/周末/可编辑标记正确', () => {
    const { board } = setup()
    const days = board.days.value
    expect(days).toHaveLength(2)
    expect(days[0]).toMatchObject({ date: '2027-02-06', weekend: true, editable: true })
    const chip = emptyCellChip(days[0].cells[0].chips)
    expect(chip).toMatchObject({
      key: 's-101',
      kind: 'server',
      lessonId: 101,
      studentId: 3,
      studentName: '张伟',
      movable: true,
      billId: null,
    })
    expect(chip.reason).toBeUndefined()
  })

  it('草稿 ADD 投影为 added chip（状态待上课、可移动）', () => {
    const { board, draft, grid } = setup()
    draft.addFromPool(3, '2027-02-07', 1)
    const chip = emptyCellChip(board.days.value[1].cells[0].chips)
    expect(chip).toMatchObject({
      kind: 'added',
      studentId: 3,
      studentName: '张伟',
      status: 'PENDING',
      statusLabel: '待上课',
      subjectName: '语文',
      movable: true,
      billId: null,
    })
    expect(chip.clientId).toBe(draft.changes.value[0].clientId)
    expect(grid.value?.subject.id).toBe(1)
  })

  it('草稿 MOVE：原格移除课次，目标格出现 moved chip', () => {
    const { board, draft } = setup()
    draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    expect(board.days.value[0].cells[0].chips).toEqual([])
    const chip = board.days.value[1].cells[1].chips[0]
    expect(chip).toMatchObject({ kind: 'moved', lessonId: 101, studentName: '张伟', movable: true })
    expect(chip.clientId).toBe(draft.changes.value[0].clientId)
  })

  it('草稿 REMOVE：原格不再渲染课次', () => {
    const { board, draft } = setup()
    draft.removeLesson(101)
    expect(board.days.value[0].cells[0].chips).toEqual([])
  })

  it('草稿 DEFER_MAKEUP：目标格出现 makeup chip 并生成 placement（含时段起止）', () => {
    const { board, draft } = setup()
    draft.makeupDeferred(88, '2027-02-07', 1)
    const chip = board.days.value[1].cells[0].chips[0]
    expect(chip).toMatchObject({ kind: 'makeup', isMakeup: true, studentName: '张伟', status: 'PENDING' })
    expect(board.placements.value[88]).toMatchObject({
      date: '2027-02-07',
      slotId: 1,
      slotName: '上午',
      slotStart: '09:00',
      slotEnd: '10:30',
    })
  })

  it('冲突标记传递到对应草稿 chip 与顺延落点', () => {
    const { board, draft } = setup()
    const add = draft.addFromPool(3, '2027-02-07', 1)
    draft.conflicts.value = { [add.clientId]: makeConflict(add.clientId) }
    expect(emptyCellChip(board.days.value[1].cells[0].chips).conflict).toEqual(makeConflict(add.clientId))

    const makeup = draft.makeupDeferred(88, '2027-02-07', 2)
    draft.conflicts.value = { [makeup.clientId]: makeConflict(makeup.clientId) }
    expect(board.placements.value[88].conflict?.clientId).toBe(makeup.clientId)
  })

  it('不可编辑日期 / 其他学科 / 已完成 / 部分上课 / 暂停待排的 server chip 给出不可移动原因', () => {
    const grid = makeGrid()
    grid.days[0].cells[1].lesson = {
      ...grid.days[0].cells[0].lesson!,
      id: 102,
      subjectId: 2,
      subjectName: '数学',
    }
    const completed = makeGrid()
    completed.days[0].cells[0].lesson!.status = 'COMPLETED'
    const partial = makeGrid()
    partial.days[0].cells[0].lesson!.status = 'PARTIAL'
    const paused = makeGrid()
    paused.days[0].cells[0].lesson!.pausedPending = true
    const readonlyGrid = makeGrid()
    readonlyGrid.days[0].editable = false

    const otherSubject = setup(grid).board
    expect(otherSubject.days.value[0].cells[1].chips[0]).toMatchObject({
      movable: false,
      reason: '其他学科课次，请在对应学科排课中调整',
    })

    const statusCases: Array<[ScheduleGridVO, string]> = [
      [completed, '已完成课次不可拖拽'],
      [partial, '部分上课课次不可拖拽'],
      [paused, '暂停待排课次不可操作'],
      [readonlyGrid, '当前日期只读，不可编辑'],
    ]
    for (const [caseGrid, reason] of statusCases) {
      const chip = emptyCellChip(setup(caseGrid).board.days.value[0].cells[0].chips)
      expect(chip).toMatchObject({ movable: false, reason })
    }
  })

  it('学生池/顺延区之外的无效 ADD / DEFER_MAKEUP 不渲染', () => {
    const { board, draft } = setup()
    const add = draft.changes.value
    add.push({ clientId: 'c-x', type: 'ADD', studentId: 99, date: '2027-02-07', slotId: 1 })
    add.push({ clientId: 'c-y', type: 'DEFER_MAKEUP', originLessonId: 999, date: '2027-02-07', slotId: 2 })
    expect(board.days.value[1].cells[0].chips).toEqual([])
    expect(board.days.value[1].cells[1].chips).toEqual([])
  })
})

describe('useScheduleBoard 工具函数', () => {
  it('conflictTooltip 拼接原因与占用者', () => {
    const base = makeConflict('c1')
    expect(conflictTooltip(base)).toBe('该格已有排课')
    expect(
      conflictTooltip({
        ...base,
        occupant: {
          studentId: 3,
          studentName: '张伟',
          lessonId: 101,
          lessonDate: '2027-02-06',
          slotId: 1,
          slotName: '上午',
          slotStart: '09:00',
          slotEnd: '10:30',
        },
      }),
    ).toBe('该格已有排课\n占用：张伟 · 上午 09:00-10:30')
  })

  it('toApiChange 原样返回草稿变更', () => {
    const change = { clientId: 'c1', type: 'ADD', studentId: 3, date: '2027-02-06', slotId: 1 } as const
    expect(toApiChange(change)).toBe(change)
  })
})

describe('useScheduleBoard checkDrop 校验', () => {
  it('网格未加载 / 整月只读时拒绝', () => {
    const draft = useScheduleDraft()
    const board = useScheduleBoard({
      draft,
      grid: ref(null),
      subjectId: ref(1),
      loading: ref(false),
    })
    expect(board.checkDrop({ kind: 'student', studentId: 3 }, '2027-02-06', 1)).toEqual({
      ok: false,
      message: '排课数据尚未加载',
    })

    const readonly = setup(makeGrid({ editable: false })).board
    expect(readonly.checkDrop({ kind: 'student', studentId: 3 }, '2027-02-06', 1)).toEqual({
      ok: false,
      message: '当前月份只读，不可编辑',
    })
  })

  it('过去日期与不可编辑日期、时段不存在时拒绝', () => {
    const { board } = setup()
    expect(board.checkDrop({ kind: 'student', studentId: 3 }, '2027-01-31', 1)).toEqual({
      ok: false,
      message: '已过去的日期不可排课，仅当月今天及之后可编辑',
    })

    const readonlyDay = makeGrid()
    readonlyDay.days[1].editable = false
    expect(setup(readonlyDay).board.checkDrop({ kind: 'student', studentId: 3 }, '2027-02-07', 1)).toEqual({
      ok: false,
      message: '当前日期只读，不可编辑',
    })

    expect(setup().board.checkDrop({ kind: 'student', studentId: 3 }, '2027-02-07', 999)).toEqual({
      ok: false,
      message: '时段模板不存在',
    })
  })

  it('拖回原格为 noop；顺延拖回已落点为 noop', () => {
    const { board, draft } = setup()
    const serverPayload: DragPayload = {
      kind: 'lesson',
      source: 'server',
      lessonId: 101,
      originDate: '2027-02-06',
      originSlotId: 1,
    }
    expect(board.checkDrop(serverPayload, '2027-02-06', 1)).toEqual({ ok: true, status: 'noop' })

    draft.makeupDeferred(88, '2027-02-07', 1)
    expect(board.checkDrop({ kind: 'deferred', originLessonId: 88 }, '2027-02-07', 1)).toEqual({
      ok: true,
      status: 'noop',
    })
    expect(board.checkDrop({ kind: 'deferred', originLessonId: 88 }, '2027-02-07', 2)).toEqual({
      ok: true,
      status: 'applied',
    })
  })

  it('目标格已有课次时按占用者提示（跨学科同样占用）', () => {
    const { board } = setup()
    const result = board.checkDrop({ kind: 'student', studentId: 4 }, '2027-02-06', 1)
    expect(result.ok).toBe(false)
    expect(result.message).toContain('该格已有排课：张伟（语文 · 09:00-10:30）')
  })

  it('同学生同日时间重叠被拒绝；不同学生允许', () => {
    const grid = makeGrid()
    grid.slots[1] = { ...grid.slots[1], startTime: '09:30', endTime: '11:00' }
    const { board } = setup(grid)

    const overlap = board.checkDrop({ kind: 'student', studentId: 3 }, '2027-02-06', 2)
    expect(overlap.ok).toBe(false)
    expect(overlap.message).toBe('时间冲突：张伟 当日 09:00-10:30 已有语文课，请调整时段')

    expect(board.checkDrop({ kind: 'student', studentId: 4 }, '2027-02-06', 2)).toEqual({
      ok: true,
      status: 'applied',
    })
  })

  it('拖动自身课次时排除自身占用与自身时间重叠', () => {
    const grid = makeGrid()
    // 目标 slot2 与源 slot1 时间重叠，但当日唯一课次就是被拖动的自身
    grid.slots[1] = { ...grid.slots[1], startTime: '09:30', endTime: '11:00' }
    const { board } = setup(grid)
    const payload: DragPayload = {
      kind: 'lesson',
      source: 'server',
      lessonId: 101,
      originDate: '2027-02-06',
      originSlotId: 1,
    }
    expect(board.checkDrop(payload, '2027-02-06', 2)).toEqual({ ok: true, status: 'applied' })
  })

  it('无法识别拖拽对象时拒绝', () => {
    const { board } = setup()
    expect(
      board.checkDrop({ kind: 'lesson', source: 'server', lessonId: 9999, originDate: '2027-02-06', originSlotId: 1 }, '2027-02-07', 1),
    ).toEqual({ ok: false, message: '无法识别拖拽对象，请重试' })
  })
})

describe('useScheduleBoard 拖拽事件', () => {
  it('学生 / 顺延卡片拖拽开始写入 payload 与 dataTransfer', () => {
    const { board, grid } = setup()
    const studentEvent = dragEvent()
    board.onStudentDragStart(studentEvent.event, grid.value!.students[0])
    expect(board.dragPayload.value).toEqual({ kind: 'student', studentId: 3 })
    expect(studentEvent.setData).toHaveBeenCalledWith('text/plain', 'student:3')
    expect(studentEvent.raw.dataTransfer.effectAllowed).toBe('copy')

    board.clearDrag()
    const deferredEvent = dragEvent()
    board.onDeferredDragStart(deferredEvent.event, grid.value!.deferred[0])
    expect(board.dragPayload.value).toEqual({ kind: 'deferred', originLessonId: 88 })
    expect(deferredEvent.raw.dataTransfer.effectAllowed).toBe('copy')
  })

  it('其他学科的顺延卡片不可拖拽', () => {
    const { board, grid } = setup()
    const other = { ...grid.value!.deferred[0], subjectId: 2 }
    const { event, raw } = dragEvent()
    board.onDeferredDragStart(event, other)
    expect(raw.preventDefault).toHaveBeenCalledTimes(1)
    expect(board.dragPayload.value).toBeNull()
  })

  it('不可移动 chip 不产生 payload，可移动 chip 生成对应来源', () => {
    const { board } = setup()
    const chip = board.days.value[0].cells[0].chips[0]
    const { event, raw } = dragEvent()
    board.onChipDragStart(event, { ...chip, movable: false }, board.days.value[0], board.days.value[0].cells[0])
    expect(raw.preventDefault).toHaveBeenCalledTimes(1)
    expect(board.dragPayload.value).toBeNull()

    const serverEvent = dragEvent()
    board.onChipDragStart(serverEvent.event, chip, board.days.value[0], board.days.value[0].cells[0])
    expect(board.dragPayload.value).toEqual({
      kind: 'lesson',
      source: 'server',
      lessonId: 101,
      originDate: '2027-02-06',
      originSlotId: 1,
    })
    expect(serverEvent.setData).toHaveBeenCalledWith('text/plain', 'lesson:101')
    expect(serverEvent.raw.dataTransfer.effectAllowed).toBe('move')
  })

  it('草稿 ADD chip 拖拽生成 draft 来源 payload', () => {
    const { board, draft } = setup()
    draft.addFromPool(3, '2027-02-07', 1)
    const chip = board.days.value[1].cells[0].chips[0]
    const { event, raw } = dragEvent()
    board.onChipDragStart(event, chip, board.days.value[1], board.days.value[1].cells[0])
    expect(board.dragPayload.value).toEqual({
      kind: 'lesson',
      source: 'draft',
      clientId: chip.clientId,
      changeType: 'ADD',
    })
    expect(raw.dataTransfer.setData).toHaveBeenCalledWith('text/plain', `draft:${chip.clientId}`)
    expect(raw.dataTransfer.effectAllowed).toBe('move')
  })

  it('onCellDragOver / Leave 维护高亮格，无 payload 时 dropEffect=none', () => {
    const { board } = setup()
    const over = { dataTransfer: { dropEffect: '' } } as unknown as DragEvent
    board.onCellDragOver('2027-02-07', 2, over)
    expect(board.dragOverKey.value).toBe('')

    board.dragPayload.value = { kind: 'student', studentId: 3 }
    board.onCellDragOver('2027-02-07', 2, over)
    expect(board.dragOverKey.value).toBe('2027-02-07#2')
    expect((over.dataTransfer as DataTransfer).dropEffect).toBe('copy')

    board.onCellDragLeave('2027-02-06', 1)
    expect(board.dragOverKey.value).toBe('2027-02-07#2')
    board.onCellDragLeave('2027-02-07', 2)
    expect(board.dragOverKey.value).toBe('')
  })

  it('onCellDragOver 按来源协商 dropEffect：课次 move、学生池/顺延 copy', () => {
    const { board, draft, grid } = setup()
    const dragover = () => ({ dataTransfer: { dropEffect: '' } }) as unknown as DragEvent
    const dropEffectOf = (e: DragEvent) => (e.dataTransfer as DataTransfer).dropEffect

    board.onStudentDragStart(dragEvent().event, grid.value!.students[0])
    let over = dragover()
    board.onCellDragOver('2027-02-07', 1, over)
    expect(dropEffectOf(over)).toBe('copy')

    board.clearDrag()
    board.onDeferredDragStart(dragEvent().event, grid.value!.deferred[0])
    over = dragover()
    board.onCellDragOver('2027-02-07', 1, over)
    expect(dropEffectOf(over)).toBe('copy')

    board.clearDrag()
    board.onChipDragStart(dragEvent().event, board.days.value[0].cells[0].chips[0], board.days.value[0], board.days.value[0].cells[0])
    over = dragover()
    board.onCellDragOver('2027-02-07', 1, over)
    expect(dropEffectOf(over)).toBe('move')
    expect(board.dragOverKey.value).toBe('2027-02-07#1')

    draft.addFromPool(3, '2027-02-07', 1)
    const addChip = board.days.value[1].cells[0].chips.find((chip) => chip.kind === 'added')!
    board.clearDrag()
    board.onChipDragStart(dragEvent().event, addChip, board.days.value[1], board.days.value[1].cells[0])
    over = dragover()
    board.onCellDragOver('2027-02-07', 2, over)
    expect(dropEffectOf(over)).toBe('move')
  })

  it('不可编辑日期 / 无拖拽来源时 dropEffect=none 且不更新高亮', () => {
    const grid = makeGrid()
    grid.days[1].editable = false
    const { board, grid: gridRef } = setup(grid)
    board.onChipDragStart(
      dragEvent().event,
      board.days.value[0].cells[0].chips[0],
      board.days.value[0],
      board.days.value[0].cells[0],
    )

    const noTarget = { dataTransfer: { dropEffect: '' } } as unknown as DragEvent
    board.onCellDragOver('2027-02-07', 1, noTarget)
    expect((noTarget.dataTransfer as DataTransfer).dropEffect).toBe('none')
    expect(board.dragOverKey.value).toBe('')

    board.clearDrag()
    const noSource = { dataTransfer: { dropEffect: '' } } as unknown as DragEvent
    board.onCellDragOver('2027-02-06', 1, noSource)
    expect((noSource.dataTransfer as DataTransfer).dropEffect).toBe('none')
    expect(gridRef.value?.days[1].editable).toBe(false)
  })

  it('课次完整链路：dragstart(move) → dragover(move) → drop → dragend 清理', () => {
    const { board, draft } = setup()
    const start = dragEvent()
    board.onChipDragStart(start.event, board.days.value[0].cells[0].chips[0], board.days.value[0], board.days.value[0].cells[0])
    expect(start.raw.dataTransfer.effectAllowed).toBe('move')

    const over = { dataTransfer: { dropEffect: '' } } as unknown as DragEvent
    board.onCellDragOver('2027-02-07', 1, over)
    expect((over.dataTransfer as DataTransfer).dropEffect).toBe('move')
    expect(board.dragOverKey.value).toBe('2027-02-07#1')

    board.onCellDrop('2027-02-07', 1)
    expect(draft.changes.value[0]).toMatchObject({ type: 'MOVE', lessonId: 101, toDate: '2027-02-07', toSlotId: 1 })
    expect(board.dragPayload.value).toBeNull()
    expect(board.dragOverKey.value).toBe('')
    board.onDragEnd()
    expect(board.dragging.value).toBe(false)
  })
})

describe('useScheduleBoard 落点与取消', () => {
  it('学生落点：新增草稿变更、提示成功并清空拖拽状态', () => {
    const { board, draft, grid } = setup()
    board.onStudentDragStart(dragEvent().event, grid.value!.students[0])
    board.onCellDrop('2027-02-07', 2)

    expect(draft.changes.value).toHaveLength(1)
    expect(draft.changes.value[0]).toMatchObject({ type: 'ADD', studentId: 3, date: '2027-02-07', slotId: 2 })
    expect(elMessage.success).toHaveBeenCalledWith('已排入：张伟 · 2月7日 下午（待保存）')
    expect(board.dragPayload.value).toBeNull()
  })

  it('非法落点：提示 warning，不产生变更', () => {
    const { board, draft, grid } = setup()
    board.onStudentDragStart(dragEvent().event, grid.value!.students[0])
    board.onCellDrop('2027-02-06', 1)
    expect(draft.changes.value).toEqual([])
    expect(elMessage.warning).toHaveBeenCalledWith(expect.stringContaining('该格已有排课'))
  })

  it('顺延卡片落点生成 DEFER_MAKEUP', () => {
    const { board, draft, grid } = setup()
    board.onDeferredDragStart(dragEvent().event, grid.value!.deferred[0])
    board.onCellDrop('2027-02-07', 1)
    expect(draft.changes.value[0]).toMatchObject({
      type: 'DEFER_MAKEUP',
      originLessonId: 88,
      date: '2027-02-07',
      slotId: 1,
    })
    expect(elMessage.success).toHaveBeenCalledWith('已排入顺延课：张伟，保存时确认')
  })

  it('服务端课次落点生成 MOVE 并清空拖拽状态', () => {
    const { board, draft } = setup()
    board.onChipDragStart(dragEvent().event, board.days.value[0].cells[0].chips[0], board.days.value[0], board.days.value[0].cells[0])
    board.onCellDrop('2027-02-07', 1)

    expect(draft.changes.value[0]).toMatchObject({ type: 'MOVE', lessonId: 101, toDate: '2027-02-07', toSlotId: 1 })
    expect(board.dragPayload.value).toBeNull()
    expect(elMessage.success).toHaveBeenCalledTimes(1)
  })

  it('服务端课次调课成功提示带学生姓名', () => {
    const { board } = setup()
    board.onChipDragStart(dragEvent().event, board.days.value[0].cells[0].chips[0], board.days.value[0], board.days.value[0].cells[0])
    board.onCellDrop('2027-02-07', 1)
    expect(elMessage.success).toHaveBeenCalledWith('已调课：张伟 → 2月7日 上午（待保存）')
  })

  it('已移动课次拖回原时段：MOVE 抵消并提示已恢复原位', () => {
    const { board, draft } = setup()
    board.onChipDragStart(dragEvent().event, board.days.value[0].cells[0].chips[0], board.days.value[0], board.days.value[0].cells[0])
    board.onCellDrop('2027-02-07', 1)
    expect(draft.changes.value[0]).toMatchObject({ type: 'MOVE', lessonId: 101 })

    const movedChip = board.days.value[1].cells[0].chips[0]
    expect(movedChip.kind).toBe('moved')
    board.onChipDragStart(dragEvent().event, movedChip, board.days.value[1], board.days.value[1].cells[0])
    board.onCellDrop('2027-02-06', 1)

    expect(draft.changes.value).toEqual([])
    expect(draft.dirty.value).toBe(false)
    expect(elMessage.success).toHaveBeenLastCalledWith('已恢复原位')
  })

  it('草稿 ADD 课次二次移动更新原变更', () => {
    const { board, draft } = setup()
    draft.addFromPool(3, '2027-02-07', 1)
    const chip = board.days.value[1].cells[0].chips[0]
    board.onChipDragStart(dragEvent().event, chip, board.days.value[1], board.days.value[1].cells[0])
    board.onCellDrop('2027-02-07', 2)
    expect(draft.changes.value).toHaveLength(1)
    expect(draft.changes.value[0]).toMatchObject({ date: '2027-02-07', slotId: 2 })
    expect(elMessage.success).toHaveBeenCalledWith('已调课：张伟 → 2月7日 下午（待保存）')
  })

  it('已计费课次取消被拒绝并提示改调课/顺延', () => {
    const grid = makeGrid()
    grid.days[0].cells[0].lesson!.billId = 30
    const { board, draft } = setup(grid)
    board.onRemoveChip(board.days.value[0].cells[0].chips[0])
    expect(draft.changes.value).toEqual([])
    expect(elMessage.warning).toHaveBeenCalledWith('已计费课次不可取消，请改调课或顺延')
  })

  it('未计费服务端课次取消生成 REMOVE；草稿课次取消走 removeVirtual', () => {
    const { board, draft } = setup()
    board.onRemoveChip(board.days.value[0].cells[0].chips[0])
    expect(draft.changes.value[0]).toMatchObject({ type: 'REMOVE', lessonId: 101 })
    expect(elMessage.success).toHaveBeenCalledWith('已取消排课：张伟 · 2月6日')

    draft.addFromPool(3, '2027-02-07', 1)
    const addedChip = board.days.value[1].cells[0].chips.find((c) => c.kind === 'added')!
    board.onRemoveChip(addedChip)
    expect(draft.changes.value.map((c) => c.type)).toEqual(['REMOVE'])
    expect(elMessage.success).toHaveBeenCalledWith('已取消排课：张伟 · 2月7日')
  })

  it('onCancelZoneDrop 取消拖拽中的服务端课次；空拖拽无副作用', () => {
    const { board, draft } = setup()
    board.onCancelZoneDrop()
    expect(draft.changes.value).toEqual([])

    board.onChipDragStart(dragEvent().event, board.days.value[0].cells[0].chips[0], board.days.value[0], board.days.value[0].cells[0])
    board.onCancelZoneDrop()
    expect(draft.changes.value[0]).toMatchObject({ type: 'REMOVE', lessonId: 101 })
    expect(board.dragPayload.value).toBeNull()
  })
})

describe('useScheduleBoard 非拖拽点选', () => {
  it('点击学生选中后点击格子排入，再次点击学生取消选择', () => {
    const { board, draft, grid } = setup()

    board.onStudentPick(grid.value!.students[0])
    expect(board.pickedKey.value).toBe('student:3')
    expect(board.pickTip.value).toContain('张伟')

    board.onCellClick('2027-02-07', 2)
    expect(draft.changes.value).toEqual([
      expect.objectContaining({ type: 'ADD', studentId: 3, date: '2027-02-07', slotId: 2 }),
    ])
    expect(board.pickedKey.value).toBe('')

    board.onStudentPick(grid.value!.students[0])
    board.onStudentPick(grid.value!.students[0])
    expect(board.dragPayload.value).toBeNull()
  })

  it('点击课次选中后点击目标格调课，未选来源点击格子无操作', () => {
    const { board, draft } = setup()

    board.onCellClick('2027-02-07', 1)
    expect(draft.changes.value).toEqual([])

    const day = board.days.value[0]
    const cell = day.cells[0]
    board.onChipPick(cell.chips[0], day, cell)
    expect(board.pickedKey.value).toBe('server:101')
    board.onCellClick('2027-02-07', 1)

    expect(draft.changes.value).toEqual([
      expect.objectContaining({ type: 'MOVE', lessonId: 101, toDate: '2027-02-07', toSlotId: 1 }),
    ])
  })

  it('点击顺延卡片可补入格子，其他学科卡片提示不可补', () => {
    const { board, draft, grid } = setup()
    board.onDeferredPick(grid.value!.deferred[0])
    expect(board.pickedKey.value).toBe('deferred:88')
    board.onCellClick('2027-02-07', 1)
    expect(draft.changes.value[0]).toMatchObject({ type: 'DEFER_MAKEUP', originLessonId: 88 })

    const other = { ...grid.value!.deferred[0], subjectId: 2, subjectName: '数学' }
    board.onDeferredPick(other)
    expect(board.dragPayload.value).toBeNull()
    expect(elMessage.warning).toHaveBeenCalledWith('其他学科顺延课，请在「数学」排课中补课')
  })
})
