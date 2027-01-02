import { computed, ref } from 'vue'
import type { Ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useEnumsStore } from '@/stores/enums'
import { isTimeOverlap } from '@/utils/time'
import { shortDate } from '@/utils/date'
import type { useScheduleDraft } from '@/composables/useScheduleDraft'
import type { SlotVO } from '@/types/slot'
import type {
  DeferredCardVO,
  DeferredPlacement,
  DraftChange,
  GridLessonVO,
  ScheduleChange,
  ScheduleConflictVO,
  ScheduleGridVO,
  ScheduleStudentVO,
} from '@/types/schedule'

/** 网格课次 chip 视图模型（frontend-design §4.6.6） */
export interface BoardChip {
  key: string
  kind: 'server' | 'moved' | 'added' | 'makeup'
  lessonId?: number
  clientId?: string
  studentId: number
  studentName: string
  subjectId: number
  subjectName: string
  status: string
  statusLabel: string
  pausedPending: boolean
  isMakeup: boolean
  billId: number | null
  movable: boolean
  reason?: string
  conflict?: ScheduleConflictVO
}

export interface BoardCellView {
  slotId: number
  /** `${date}#${slotId}` */
  key: string
  editable: boolean
  chips: BoardChip[]
}

export interface BoardDayView {
  date: string
  day: number
  weekdayLabel: string
  weekend: boolean
  editable: boolean
  cells: BoardCellView[]
}

export type DragPayload =
  | { kind: 'student'; studentId: number }
  | { kind: 'deferred'; originLessonId: number }
  | { kind: 'lesson'; source: 'server'; lessonId: number; originDate: string; originSlotId: number }
  | { kind: 'lesson'; source: 'draft'; clientId: string; changeType: 'ADD' | 'DEFER_MAKEUP' }

export interface DropResult {
  ok: boolean
  status?: 'applied' | 'reset' | 'noop'
  message?: string
}

interface Occupant {
  studentName: string
  subjectName: string
  slotStart: string
  slotEnd: string
}

type DraftApi = ReturnType<typeof useScheduleDraft>

interface BoardInput {
  draft: DraftApi
  grid: Ref<ScheduleGridVO | null>
  subjectId: Ref<number | null>
  loading: Ref<boolean>
}

/** 冲突悬浮文案：原因 + 占用者（前端设计 §4.6.10） */
export const conflictTooltip = (conflict: ScheduleConflictVO): string => {
  let text = conflict.reasonLabel || conflict.reason
  if (conflict.occupant) {
    const o = conflict.occupant
    text += `\n占用：${o.studentName} · ${o.slotName} ${o.slotStart}-${o.slotEnd}`
  }
  return text
};

/** 草稿变更 → 接口变更（四种草稿类型与契约字段完全一致） */
export const toApiChange = (change: DraftChange): ScheduleChange => {
  return change
};

const serverChipReason = (lesson: GridLessonVO, currentSubjectId: number | null, editable: boolean): string | undefined => {
  if (!editable) return '当前日期只读，不可编辑'
  if (lesson.subjectId !== currentSubjectId) return '其他学科课次，请在对应学科排课中调整'
  if (lesson.status === 'COMPLETED') return '已完成课次不可拖拽'
  if (lesson.status === 'PARTIAL') return '部分上课课次不可拖拽'
  if (lesson.pausedPending) return '暂停待排课次不可操作'
  return undefined
};

interface BaseLesson {
  lesson: GridLessonVO
  date: string
  slotId: number
}

type MoveChange = Extract<DraftChange, { type: 'MOVE' }>
type RemoveChange = Extract<DraftChange, { type: 'REMOVE' }>

const collectBaseLessons = (grid: ScheduleGridVO): Map<number, BaseLesson> => {
  const baseLessons = new Map<number, BaseLesson>()
  for (const day of grid.days) {
    for (const cell of day.cells) {
      if (cell.lesson) baseLessons.set(cell.lesson.id, { lesson: cell.lesson, date: day.date, slotId: cell.slotId })
    }
  }
  return baseLessons
};

const indexDraftChanges = (draft: DraftApi) => {
  const moves = new Map<number, MoveChange>()
  const removes = new Map<number, RemoveChange>()
  const changesByCell = new Map<string, DraftChange[]>()
  for (const change of draft.changes.value) {
    if (change.type === 'MOVE') {
      moves.set(change.lessonId, change)
      // 原格隐藏基线课次，目标格按 toDate/toSlotId 渲染 moved chip
      const cellKey = `${change.toDate}#${change.toSlotId}`
      changesByCell.set(cellKey, [...(changesByCell.get(cellKey) ?? []), change])
    } else if (change.type === 'REMOVE') removes.set(change.lessonId, change)
    else {
      const cellKey = `${change.date}#${change.slotId}`
      changesByCell.set(cellKey, [...(changesByCell.get(cellKey) ?? []), change])
    }
  }
  return { moves, removes, changesByCell }
};

interface ChipContext {
  grid: ScheduleGridVO
  currentSubjectId: number | null
  pendingLabel: string
  conflicts: DraftApi['conflicts']['value']
  studentMap: Map<number, ScheduleStudentVO>
  deferredMap: Map<number, DeferredCardVO>
  baseLessons: Map<number, BaseLesson>
  moves: Map<number, MoveChange>
  removes: Map<number, RemoveChange>
  changesByCell: Map<string, DraftChange[]>
}

const buildCellChips = (
  date: string,
  cell: ScheduleGridVO['days'][number]['cells'][number],
  dayEditable: boolean,
  ctx: ChipContext,
): BoardChip[] => {
  const cellKey = `${date}#${cell.slotId}`
  const chips: BoardChip[] = []
  const conflicts = ctx.conflicts

  const base = cell.lesson
  if (base && !ctx.removes.has(base.id) && !ctx.moves.has(base.id)) {
    const removeChange = ctx.removes.get(base.id)
    const reason = serverChipReason(base, ctx.currentSubjectId, dayEditable)
    chips.push({
      key: `s-${base.id}`,
      kind: 'server',
      lessonId: base.id,
      clientId: removeChange?.clientId,
      studentId: base.studentId,
      studentName: base.studentName,
      subjectId: base.subjectId,
      subjectName: base.subjectName,
      status: base.status,
      statusLabel: base.statusLabel,
      pausedPending: base.pausedPending,
      isMakeup: base.isMakeup,
      billId: base.billId,
      movable: dayEditable && !reason,
      reason,
      conflict: removeChange ? conflicts[removeChange.clientId] : undefined,
    })
  }

  for (const change of ctx.changesByCell.get(cellKey) ?? []) {
    const conflict = conflicts[change.clientId]
    if (change.type === 'ADD') {
      const student = ctx.studentMap.get(change.studentId)
      if (!student) continue
      chips.push({
        key: `c-${change.clientId}`,
        kind: 'added',
        clientId: change.clientId,
        studentId: student.id,
        studentName: student.name,
        subjectId: ctx.grid.subject.id,
        subjectName: ctx.grid.subject.name,
        status: 'PENDING',
        statusLabel: ctx.pendingLabel,
        pausedPending: false,
        isMakeup: false,
        billId: null,
        movable: dayEditable,
        conflict,
      })
    } else if (change.type === 'DEFER_MAKEUP') {
      const card = ctx.deferredMap.get(change.originLessonId)
      if (!card) continue
      chips.push({
        key: `c-${change.clientId}`,
        kind: 'makeup',
        clientId: change.clientId,
        studentId: card.studentId,
        studentName: card.studentName,
        subjectId: ctx.currentSubjectId ?? card.subjectId,
        subjectName: ctx.grid.subject.name,
        status: 'PENDING',
        statusLabel: ctx.pendingLabel,
        pausedPending: false,
        isMakeup: true,
        billId: null,
        movable: dayEditable,
        conflict,
      })
    } else if (change.type === 'MOVE') {
      const baseLesson = ctx.baseLessons.get(change.lessonId)
      if (!baseLesson) continue
      const lesson = baseLesson.lesson
      chips.push({
        key: `c-${change.clientId}`,
        kind: 'moved',
        lessonId: lesson.id,
        clientId: change.clientId,
        studentId: lesson.studentId,
        studentName: lesson.studentName,
        subjectId: lesson.subjectId,
        subjectName: lesson.subjectName,
        status: lesson.status,
        statusLabel: lesson.statusLabel,
        pausedPending: lesson.pausedPending,
        isMakeup: lesson.isMakeup,
        billId: lesson.billId,
        movable: dayEditable,
        conflict,
      })
    }
  }
  return chips
};

const buildDeferredPlacements = (
  draft: DraftApi,
  deferredMap: Map<number, DeferredCardVO>,
  slotMap: Map<number, SlotVO>,
  conflicts: DraftApi['conflicts']['value'],
): Record<number, DeferredPlacement> => {
  const placements: Record<number, DeferredPlacement> = {}
  for (const change of draft.changes.value) {
    if (change.type !== 'DEFER_MAKEUP') continue
    const card = deferredMap.get(change.originLessonId)
    const slot = slotMap.get(change.slotId)
    if (!card || !slot) continue
    placements[change.originLessonId] = {
      clientId: change.clientId,
      date: change.date,
      slotId: change.slotId,
      slotName: slot.name,
      slotStart: slot.startTime,
      slotEnd: slot.endTime,
      conflict: conflicts[change.clientId],
    }
  }
  return placements
};

/** 投影棋盘：base + 草稿叠加（纯计算，便于复用与排错） */
export const buildBoard = (
  grid: ScheduleGridVO,
  draft: DraftApi,
  currentSubjectId: number | null,
  pendingLabel: string,
): { days: BoardDayView[]; placements: Record<number, DeferredPlacement> } => {
  const slotMap = new Map<number, SlotVO>(grid.slots.map((s) => [s.id, s]))
  const studentMap = new Map<number, ScheduleStudentVO>(grid.students.map((s) => [s.id, s]))
  const deferredMap = new Map<number, DeferredCardVO>(grid.deferred.map((c) => [c.originLessonId, c]))
  const baseLessons = collectBaseLessons(grid)
  const { moves, removes, changesByCell } = indexDraftChanges(draft)
  const ctx: ChipContext = {
    grid,
    currentSubjectId,
    pendingLabel,
    conflicts: draft.conflicts.value,
    studentMap,
    deferredMap,
    baseLessons,
    moves,
    removes,
    changesByCell,
  }

  const days: BoardDayView[] = grid.days.map((day) => {
    const dayEditable = grid.editable && day.editable
    return {
      date: day.date,
      day: day.day,
      weekdayLabel: day.weekdayLabel,
      weekend: day.weekday === 7 || day.weekday === 6,
      editable: day.editable,
      cells: day.cells.map((cell) => ({
        slotId: cell.slotId,
        key: `${day.date}#${cell.slotId}`,
        editable: dayEditable,
        chips: buildCellChips(day.date, cell, dayEditable, ctx),
      })),
    }
  })

  return { days, placements: buildDeferredPlacements(draft, deferredMap, slotMap, ctx.conflicts) };
};

/** 拖拽编排与即时校验（frontend-design §4.6.7 事件矩阵） */
export const useScheduleBoard = ({ draft, grid, subjectId, loading: _loading }: BoardInput) => {
  const enums = useEnumsStore()
  const dragPayload = ref<DragPayload | null>(null)
  const dragOverKey = ref('')

  const board = computed(() =>
    grid.value
      ? buildBoard(grid.value, draft, subjectId.value, enums.labelOf('lessonStatus', 'PENDING'))
      : { days: [], placements: {} },
  )
  const days = computed(() => board.value.days)
  const placements = computed(() => board.value.placements)
  const dragging = computed(() => dragPayload.value !== null)
  const conflictCount = computed(() => draft.conflictCount.value)
  const pickedKey = computed(() => {
    const payload = dragPayload.value
    if (!payload) return ''
    if (payload.kind === 'student') return `student:${payload.studentId}`
    if (payload.kind === 'deferred') return `deferred:${payload.originLessonId}`
    return payload.source === 'server' ? `server:${payload.lessonId}` : `draft:${payload.clientId}`
  })
  const pickTip = computed(() => {
    const payload = dragPayload.value
    const g = grid.value
    if (!payload || !g) return ''
    if (payload.kind === 'student') {
      const student = g.students.find((s) => s.id === payload.studentId)
      return `已选学生 ${student?.name ?? ''}：点击可编辑格子排入，再次点击学生取消`
    }
    if (payload.kind === 'deferred') {
      const card = g.deferred.find((c) => c.originLessonId === payload.originLessonId)
      return `已选顺延课 ${card?.studentName ?? ''}：点击可编辑格子补入，保存时确认`
    }
    const chip = days.value.flatMap((d) => d.cells.flatMap((c) => c.chips))
      .find((c) => (payload.source === 'server' ? c.lessonId === payload.lessonId : c.clientId === payload.clientId))
    return `已选课次 ${chip?.studentName ?? ''}：点击目标格子调课，再次点击课次取消`
  })

  const slotOf = (slotId: number): SlotVO | undefined => {
    return grid.value?.slots.find((s) => s.id === slotId)
  };

  const findChip = (date: string, slotId: number): BoardCellView | undefined => {
    const day = days.value.find((d) => d.date === date)
    return day?.cells.find((c) => c.slotId === slotId)
  };

  const excluded = (chip: BoardChip, exclude?: { lessonId?: number; clientId?: string }): boolean => {
    if (!exclude) return false
    if (exclude.lessonId !== undefined && chip.lessonId === exclude.lessonId) return true
    if (exclude.clientId !== undefined && chip.clientId === exclude.clientId) return true
    return false
  };

  /** 一格一人：投影棋盘该格仍有 chip 即占用（跨学科同样占用） */
  const checkCellOccupied = (date: string, slotId: number, exclude?: { lessonId?: number; clientId?: string }): Occupant | null => {
    const cell = findChip(date, slotId)
    if (!cell) return null
    const slot = slotOf(slotId)
    const chip = cell.chips.find((c) => !excluded(c, exclude))
    if (!chip) return null
    return {
      studentName: chip.studentName,
      subjectName: chip.subjectName,
      slotStart: slot?.startTime ?? '',
      slotEnd: slot?.endTime ?? '',
    }
  };

  /** 同学生同日时间重叠：按当前时段模板起止时间、半开区间判定 */
  const checkStudentOverlap = (
    studentId: number,
    date: string,
    slot: SlotVO,
    exclude?: { lessonId?: number; clientId?: string },
  ): Occupant | null => {
    const day = days.value.find((d) => d.date === date)
    if (!day) return null
    for (const cell of day.cells) {
      const cellSlot = slotOf(cell.slotId)
      if (!cellSlot) continue
      for (const chip of cell.chips) {
        if (chip.studentId !== studentId || excluded(chip, exclude)) continue
        if (isTimeOverlap(slot.startTime, slot.endTime, cellSlot.startTime, cellSlot.endTime)) {
          return {
            studentName: chip.studentName,
            subjectName: chip.subjectName,
            slotStart: cellSlot.startTime,
            slotEnd: cellSlot.endTime,
          }
        }
      }
    }
    return null
  };

  /** 在网格基线中定位课次原始日期 / 时段（调课回原位时用于抵消 MOVE） */
  const baseLessonOf = (lessonId: number): { lesson: GridLessonVO; date: string; slotId: number } | null => {
    for (const day of grid.value?.days ?? []) {
      for (const cell of day.cells) {
        if (cell.lesson?.id === lessonId) return { lesson: cell.lesson, date: day.date, slotId: cell.slotId }
      }
    }
    return null
  };

  const payloadStudentId = (payload: DragPayload): number | null => {
    if (payload.kind === 'student') return payload.studentId
    if (payload.kind === 'deferred') return grid.value?.deferred.find((c) => c.originLessonId === payload.originLessonId)?.studentId ?? null
    if (payload.source === 'server') return baseLessonOf(payload.lessonId)?.lesson.studentId ?? null
    const change = draft.changes.value.find((c) => c.clientId === payload.clientId)
    if (!change) return null
    if (change.type === 'ADD') return change.studentId
    if (change.type === 'DEFER_MAKEUP') return grid.value?.deferred.find((c) => c.originLessonId === change.originLessonId)?.studentId ?? null
    return null
  };

  const checkDrop = (payload: DragPayload, date: string, slotId: number): DropResult => {
    const g = grid.value
    if (!g) return { ok: false, message: '排课数据尚未加载' }
    if (!g.editable) return { ok: false, message: '当前月份只读，不可编辑' }
    const day = g.days.find((d) => d.date === date)
    if (!day || !day.editable) {
      return {
        ok: false,
        message: date < g.today ? '已过去的日期不可排课，仅当月今天及之后可编辑' : '当前日期只读，不可编辑',
      }
    }
    const slot = slotOf(slotId)
    if (!slot) return { ok: false, message: '时段模板不存在' }

    if (
      payload.kind === 'lesson' &&
      payload.source === 'server' &&
      payload.originDate === date &&
      payload.originSlotId === slotId
    ) {
      return { ok: true, status: 'noop' }
    }
    if (payload.kind === 'deferred') {
      const placement = placements.value[payload.originLessonId]
      if (placement && placement.date === date && placement.slotId === slotId) return { ok: true, status: 'noop' }
    }

    const exclude =
      payload.kind === 'lesson' && payload.source === 'server'
        ? { lessonId: payload.lessonId }
        : payload.kind === 'lesson' && payload.source === 'draft'
          ? { clientId: payload.clientId }
          : undefined

    const occupied = checkCellOccupied(date, slotId, exclude)
    if (occupied) {
      return {
        ok: false,
        message: `该格已有排课：${occupied.studentName}（${occupied.subjectName} · ${occupied.slotStart}-${occupied.slotEnd}），请先调整`,
      }
    }
    const studentId = payloadStudentId(payload)
    if (studentId === null) return { ok: false, message: '无法识别拖拽对象，请重试' }
    const overlap = checkStudentOverlap(studentId, date, slot, exclude)
    if (overlap) {
      return {
        ok: false,
        message: `时间冲突：${overlap.studentName} 当日 ${overlap.slotStart}-${overlap.slotEnd} 已有${overlap.subjectName}课，请调整时段`,
      }
    }
    return { ok: true, status: 'applied' }
  };

  const clearDrag = (): void => {
    dragPayload.value = null
    dragOverKey.value = ''
  };

  const setTransfer = (e: DragEvent, label: string, effect: 'copy' | 'move'): void => {
    if (e.dataTransfer) {
      e.dataTransfer.setData('text/plain', label)
      e.dataTransfer.effectAllowed = effect
    }
  };

  const onStudentDragStart = (e: DragEvent, student: ScheduleStudentVO): void => {
    dragPayload.value = { kind: 'student', studentId: student.id }
    setTransfer(e, `student:${student.id}`, 'copy')
  };

  const togglePick = (payload: DragPayload): void => {
    const key = payload.kind === 'student'
      ? `student:${payload.studentId}`
      : payload.kind === 'deferred'
        ? `deferred:${payload.originLessonId}`
        : payload.source === 'server'
          ? `server:${payload.lessonId}`
          : `draft:${payload.clientId}`
    dragPayload.value = pickedKey.value === key ? null : payload
    dragOverKey.value = ''
  };

  const onStudentPick = (student: ScheduleStudentVO): void => {
    togglePick({ kind: 'student', studentId: student.id })
  };

  const onDeferredPick = (card: DeferredCardVO): void => {
    if (card.subjectId !== subjectId.value) {
      ElMessage.warning(`其他学科顺延课，请在「${card.subjectName}」排课中补课`)
      return
    }
    togglePick({ kind: 'deferred', originLessonId: card.originLessonId })
  };

  const onDeferredDragStart = (e: DragEvent, card: DeferredCardVO): void => {
    if (card.subjectId !== subjectId.value) {
      e.preventDefault()
      return
    }
    dragPayload.value = { kind: 'deferred', originLessonId: card.originLessonId }
    setTransfer(e, `deferred:${card.originLessonId}`, 'copy')
  };

  const onChipDragStart = (e: DragEvent, chip: BoardChip, day: BoardDayView, cell: BoardCellView): void => {
    if (!chip.movable) {
      e.preventDefault()
      return
    }
    if (chip.kind === 'server' || chip.kind === 'moved') {
      if (chip.lessonId === undefined) {
        e.preventDefault()
        return
      }
      dragPayload.value = {
        kind: 'lesson',
        source: 'server',
        lessonId: chip.lessonId,
        originDate: day.date,
        originSlotId: cell.slotId,
      }
      setTransfer(e, `lesson:${chip.lessonId}`, 'move')
    } else if (chip.kind === 'added' || chip.kind === 'makeup') {
      if (!chip.clientId) {
        e.preventDefault()
        return
      }
      dragPayload.value = {
        kind: 'lesson',
        source: 'draft',
        clientId: chip.clientId,
        changeType: chip.kind === 'added' ? 'ADD' : 'DEFER_MAKEUP',
      }
      setTransfer(e, `draft:${chip.clientId}`, 'move')
    }
  };

  const payloadOfChip = (chip: BoardChip, day: BoardDayView, cell: BoardCellView): DragPayload | null => {
    if (!chip.movable) return null
    if (chip.kind === 'server' || chip.kind === 'moved') {
      if (chip.lessonId === undefined) return null
      return {
        kind: 'lesson',
        source: 'server',
        lessonId: chip.lessonId,
        originDate: day.date,
        originSlotId: cell.slotId,
      }
    }
    if (chip.kind === 'added' || chip.kind === 'makeup') {
      if (!chip.clientId) return null
      return {
        kind: 'lesson',
        source: 'draft',
        clientId: chip.clientId,
        changeType: chip.kind === 'added' ? 'ADD' : 'DEFER_MAKEUP',
      }
    }
    return null
  };

  const onChipPick = (chip: BoardChip, day: BoardDayView, cell: BoardCellView): void => {
    const payload = payloadOfChip(chip, day, cell)
    if (!payload) {
      if (chip.reason) ElMessage.warning(chip.reason)
      return
    }
    togglePick(payload)
  };

  const onCellDragOver = (date: string, slotId: number, e?: DragEvent): void => {
    const day = grid.value?.days.find((d) => d.date === date)
    if (!dragPayload.value || !day?.editable) {
      if (e?.dataTransfer) e.dataTransfer.dropEffect = 'none'
      return
    }
    // 与 dragstart 的 effectAllowed 协商：课次（服务端/草稿）为 move，学生池/顺延为 copy；
    // 若 dropEffect 与 effectAllowed 不兼容，浏览器会取消 drop（drop 事件不触发）。
    if (e?.dataTransfer) {
      e.dataTransfer.dropEffect = dragPayload.value.kind === 'lesson' ? 'move' : 'copy'
    }
    dragOverKey.value = `${date}#${slotId}`
  };

  const onCellDragLeave = (date: string, slotId: number): void => {
    if (dragOverKey.value === `${date}#${slotId}`) dragOverKey.value = ''
  };

  const cancelLesson = (chip: BoardChip, date: string): void => {
    if (chip.kind === 'server' || chip.kind === 'moved') {
      if (chip.lessonId === undefined) return
      if (chip.billId !== null) {
        ElMessage.warning('已计费课次不可取消，请改调课或顺延')
        return
      }
      draft.removeLesson(chip.lessonId)
      ElMessage.success(`已取消排课：${chip.studentName} · ${shortDate(date)}`)
      return
    }
    if (!chip.clientId) return
    draft.removeVirtual(chip.clientId)
    if (chip.kind === 'makeup') ElMessage.success('已取消排入，顺延课仍挂在待补区')
    else ElMessage.success(`已取消排课：${chip.studentName} · ${shortDate(date)}`)
  };

  const onCellDrop = (date: string, slotId: number): void => {
    const payload = dragPayload.value
    clearDrag()
    if (!payload) return
    const result = checkDrop(payload, date, slotId)
    if (!result.ok) {
      ElMessage.warning(result.message ?? '当前操作不允许')
      return
    }
    if (result.status === 'noop') return
    const slot = slotOf(slotId)
    const slotName = slot?.name ?? ''
    if (payload.kind === 'student') {
      const change = draft.addFromPool(payload.studentId, date, slotId)
      const student = grid.value?.students.find((s) => s.id === change.studentId)
      ElMessage.success(`已排入：${student?.name ?? ''} · ${shortDate(date)} ${slotName}（待保存）`)
    } else if (payload.kind === 'deferred') {
      const card = grid.value?.deferred.find((c) => c.originLessonId === payload.originLessonId)
      draft.makeupDeferred(payload.originLessonId, date, slotId)
      ElMessage.success(`已排入顺延课：${card?.studentName ?? ''}，保存时确认`)
    } else if (payload.source === 'server') {
      // 以基线位置判断是否回到原位（moved chip 的 origin 是当前位置，不能代表基线）
      const base = baseLessonOf(payload.lessonId)
      const originDate = base?.date ?? payload.originDate
      const originSlotId = base?.slotId ?? payload.originSlotId
      const outcome = draft.moveLesson(
        { id: payload.lessonId, lessonDate: originDate, slotId: originSlotId },
        date,
        slotId,
      )
      ElMessage.success(
        outcome === 'reset'
          ? '已恢复原位'
          : `已调课：${base?.lesson.studentName ?? ''} → ${shortDate(date)} ${slotName}（待保存）`,
      )
    } else {
      const change = draft.changes.value.find((c) => c.clientId === payload.clientId)
      draft.moveVirtual(payload.clientId, date, slotId)
      let name = ''
      if (change?.type === 'ADD') name = grid.value?.students.find((s) => s.id === change.studentId)?.name ?? ''
      else if (change?.type === 'DEFER_MAKEUP') {
        name = grid.value?.deferred.find((c) => c.originLessonId === change.originLessonId)?.studentName ?? ''
      }
      ElMessage.success(`已调课：${name} → ${shortDate(date)} ${slotName}（待保存）`)
    }
  };

  const onCellClick = (date: string, slotId: number): void => {
    if (!dragPayload.value) return
    onCellDrop(date, slotId)
  };

  const findChipLocation = (chip: BoardChip): string => {
    for (const day of days.value) {
      if (day.cells.some((c) => c.chips.some((x) => x.key === chip.key))) return day.date
    }
    return ''
  };

  const onCancelZoneDrop = (): void => {
    const payload = dragPayload.value
    clearDrag()
    if (!payload || payload.kind !== 'lesson') return
    const chip = days.value
      .flatMap((d) => d.cells.flatMap((c) => c.chips))
      .find((c) => (payload.source === 'server' ? c.lessonId === payload.lessonId : c.clientId === payload.clientId))
    if (!chip) return
    cancelLesson(chip, findChipLocation(chip))
  };

  const onRemoveChip = (chip: BoardChip): void => {
    cancelLesson(chip, findChipLocation(chip))
  };

  return {
    dragPayload,
    dragOverKey,
    days,
    placements,
    conflictCount,
    dragging,
    pickedKey,
    pickTip,
    checkDrop,
    onStudentDragStart,
    onDeferredDragStart,
    onChipDragStart,
    onStudentPick,
    onDeferredPick,
    onChipPick,
    onCellClick,
    onDragEnd: clearDrag,
    onCellDragOver,
    onCellDragLeave,
    onCellDrop,
    onCancelZoneDrop,
    onRemoveChip,
    clearDrag,
  }
};
