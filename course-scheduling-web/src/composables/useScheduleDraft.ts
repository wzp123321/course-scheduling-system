import { computed, ref } from 'vue'
import type {
  DraftBaseSnapshot,
  DraftChange,
  DraftContext,
  DraftLessonSnapshot,
  DraftRestoreResult,
  ScheduleAddChange,
  ScheduleDeferMakeupChange,
  ScheduleDraft,
  ScheduleGridVO,
  ScheduleMoveChange,
  ScheduleRemoveChange,
  ScheduleConflictVO,
  ScheduleSaveResultVO,
} from '@/types/schedule'

/** 草稿存储 schema 版本；不兼容版本直接丢弃（frontend-design §4.6.8） */
export const DRAFT_SCHEMA_VERSION = 1

/** clientId 自增序号：与时间戳组合，保证请求内唯一且 1–64 字符 */
let seq = 0

const nextClientId = (): string => {
  return `c-${Date.now().toString(36)}-${(++seq).toString(36)}`
};

/** localStorage key：draft:{teacherId}:{month}:{subjectId} */
export const draftStorageKey = (ctx: DraftContext): string => {
  return `draft:${ctx.teacherId}:${ctx.month}:${ctx.subjectId}`
};

/** 从网格提取基线指纹：课次五元组按 id 升序、顺延 id 升序；与 days/cells 顺序无关 */
export const computeGridSnapshot = (grid: ScheduleGridVO): DraftBaseSnapshot => {
  const lessons: DraftLessonSnapshot[] = []
  for (const day of grid.days ?? []) {
    for (const cell of day.cells ?? []) {
      const lesson = cell.lesson
      if (!lesson) continue
      // 契约 GridLessonVO 不含 lessonDate / slotId：日期与时段取所在 day / cell 的位置
      lessons.push([lesson.id, lesson.status, day.date, cell.slotId, lesson.billId ?? null])
    }
  }
  lessons.sort((a, b) => a[0] - b[0])

  const deferredIds = (grid.deferred ?? []).map((card) => card.originLessonId).sort((a, b) => a - b)
  return { lessons, deferredIds }
};

/** 结构深比较（JSON 序列化即可，元组顺序固定） */
export const isSameSnapshot = (a: DraftBaseSnapshot, b: DraftBaseSnapshot): boolean => {
  return JSON.stringify(a) === JSON.stringify(b)
};

const isDraftChange = (value: unknown): value is DraftChange => {
  if (!value || typeof value !== 'object') return false
  const c = value as Record<string, unknown>
  if (typeof c.clientId !== 'string' || !c.clientId) return false
  switch (c.type) {
    case 'ADD':
      return typeof c.studentId === 'number' && typeof c.date === 'string' && typeof c.slotId === 'number'
    case 'MOVE':
      return typeof c.lessonId === 'number' && typeof c.toDate === 'string' && typeof c.toSlotId === 'number'
    case 'REMOVE':
      return typeof c.lessonId === 'number'
    case 'DEFER_MAKEUP':
      return typeof c.originLessonId === 'number' && typeof c.date === 'string' && typeof c.slotId === 'number'
    default:
      return false
  }
};

/** 解析并校验存储草稿；任何不兼容 / 损坏数据返回 null（调用方清除该 key） */
export const parseStoredDraft = (raw: string | null, ctx: DraftContext): ScheduleDraft | null => {
  if (!raw) return null
  let parsed: unknown
  try {
    parsed = JSON.parse(raw)
  } catch {
    return null
  }
  if (!parsed || typeof parsed !== 'object') return null
  const data = parsed as Record<string, unknown>
  if (data.schemaVersion !== DRAFT_SCHEMA_VERSION) return null
  if (data.teacherId !== ctx.teacherId || data.month !== ctx.month || data.subjectId !== ctx.subjectId) return null
  if (!Array.isArray(data.changes)) return null
  const base = data.baseSnapshot
  if (!base || typeof base !== 'object' || !Array.isArray((base as DraftBaseSnapshot).lessons) || !Array.isArray((base as DraftBaseSnapshot).deferredIds)) {
    return null
  }
  return {
    schemaVersion: DRAFT_SCHEMA_VERSION,
    teacherId: ctx.teacherId,
    month: ctx.month,
    subjectId: ctx.subjectId,
    changes: data.changes.filter(isDraftChange),
    baseSnapshot: base as DraftBaseSnapshot,
    updatedAt: typeof data.updatedAt === 'string' ? data.updatedAt : '',
  }
};

/**
 * 逐条校验草稿可重放性，丢弃失效项。
 * 同一 lessonId 的 MOVE/REMOVE 异常并存时保留队列中最后一条；其余保持原顺序。
 */
export const reconcileDraft = (
  draft: ScheduleDraft,
  grid: ScheduleGridVO,
  _ctx: DraftContext,
): { changes: DraftChange[]; dropped: DraftChange[] } => {
  const changes: DraftChange[] = []
  const dropped: DraftChange[] = []
  if (grid.editable === false) return { changes: [], dropped: [...draft.changes] }

  const dayEditable = new Map<string, boolean>()
  for (const day of grid.days ?? []) dayEditable.set(day.date, day.editable === true)

  const studentIds = new Set((grid.students ?? []).map((s) => s.id))
  const deferredIds = new Set((grid.deferred ?? []).map((c) => c.originLessonId))

  interface BaseLesson {
    status: string
    pausedPending: boolean
    date: string
  }
  const baseLessons = new Map<number, BaseLesson>()
  for (const day of grid.days ?? []) {
    for (const cell of day.cells ?? []) {
      const lesson = cell.lesson
      if (!lesson) continue
      baseLessons.set(lesson.id, {
        status: lesson.status,
        pausedPending: lesson.pausedPending === true,
        date: day.date,
      })
    }
  }

  const movableLesson = (id: number): boolean => {
    const lesson = baseLessons.get(id)
    if (!lesson) return false
    if (lesson.status !== 'PENDING' || lesson.pausedPending) return false
    return dayEditable.get(lesson.date) === true
  }

  for (const change of draft.changes) {
    let keep = false
    switch (change.type) {
      case 'ADD':
        keep = dayEditable.get(change.date) === true && studentIds.has(change.studentId)
        break
      case 'MOVE':
        keep = dayEditable.get(change.toDate) === true && movableLesson(change.lessonId)
        break
      case 'REMOVE':
        keep = movableLesson(change.lessonId)
        break
      case 'DEFER_MAKEUP':
        keep = dayEditable.get(change.date) === true && deferredIds.has(change.originLessonId)
        break
    }
    if (keep) changes.push(change)
    else dropped.push(change)
  }

  // 异常并存数据：同一课次的 MOVE/REMOVE 仅保留最后一条；同一顺延记录仅保留最后一条
  const lastIndex = new Map<string, number>()
  changes.forEach((change, index) => {
    const key =
      change.type === 'MOVE' || change.type === 'REMOVE'
        ? `lesson:${change.lessonId}`
        : change.type === 'DEFER_MAKEUP'
          ? `deferred:${change.originLessonId}`
          : `client:${change.clientId}`
    lastIndex.set(key, index)
  })
  const kept = changes.filter((change, index) => {
    const key =
      change.type === 'MOVE' || change.type === 'REMOVE'
        ? `lesson:${change.lessonId}`
        : change.type === 'DEFER_MAKEUP'
          ? `deferred:${change.originLessonId}`
          : `client:${change.clientId}`
    return lastIndex.get(key) === index
  })
  for (const change of changes) {
    if (!kept.includes(change)) dropped.push(change)
  }
  return { changes: kept, dropped }
};

/** 无变更时移除草稿；否则写入完整结构（含最新基线与时间戳） */
export const useScheduleDraft = () => {
  const ctx = ref<DraftContext | null>(null)
  const changes = ref<DraftChange[]>([])
  const conflicts = ref<Record<string, ScheduleConflictVO>>({})
  const restored = ref(false)
  const staleWarning = ref<string | null>(null)
  const key = computed(() => (ctx.value ? draftStorageKey(ctx.value) : ''))
  const dirty = computed(() => changes.value.length > 0)
  const conflictCount = computed(() => Object.keys(conflicts.value).length)

  let baseSnapshot: DraftBaseSnapshot = { lessons: [], deferredIds: [] }

  type ConflictMap = Record<string, ScheduleConflictVO>

  const removeStore = (): void => {
    if (key.value) localStorage.removeItem(key.value)
  };

  const persist = (): void => {
    if (!key.value) return
    if (changes.value.length === 0) {
      removeStore()
      return
    }
    const value: ScheduleDraft = {
      schemaVersion: DRAFT_SCHEMA_VERSION,
      ...(ctx.value as DraftContext),
      changes: changes.value,
      baseSnapshot,
      updatedAt: new Date().toISOString(),
    }
    localStorage.setItem(key.value, JSON.stringify(value))
  };

  const resetState = (): void => {
    changes.value = []
    conflicts.value = {}
    restored.value = false
    staleWarning.value = null
  };

  const init = (grid: ScheduleGridVO, nextCtx: DraftContext): DraftRestoreResult => {
    ctx.value = nextCtx
    const empty: DraftRestoreResult = { restored: false, restoredCount: 0, dropped: [], stale: false, warning: null }
    baseSnapshot = computeGridSnapshot(grid)
    const raw = key.value ? localStorage.getItem(key.value) : null
    if (!raw) {
      resetState()
      return empty
    }
    const draft = parseStoredDraft(raw, nextCtx)
    if (!draft) {
      removeStore()
      resetState()
      return empty
    }

    const stale = !isSameSnapshot(draft.baseSnapshot, computeGridSnapshot(grid))
    const { changes: kept, dropped } = reconcileDraft(draft, grid, nextCtx)
    changes.value = kept
    conflicts.value = {} // 冲突标记仅当次保存响应有效，刷新后不恢复
    restored.value = kept.length > 0

    let warning: string | null = null
    if (stale && dropped.length > 0) {
      warning = `排课数据在你上次编辑后已发生变化，草稿中 ${dropped.length} 项变更已失效并被忽略，请核对后保存。`
    } else if (stale) {
      warning = '排课数据在你上次编辑后已发生变化，已恢复未保存草稿，请核对后保存。'
    } else if (dropped.length > 0) {
      warning = `草稿中 ${dropped.length} 项变更已失效并被忽略。`
    }
    staleWarning.value = warning

    if (kept.length > 0) persist()
    else removeStore()
    return { restored: restored.value, restoredCount: kept.length, dropped, stale, warning }
  };

  /** 保存后刷新网格：更新基线但保留变更与冲突，不产生 stale 提示 */
  const rebase = (grid: ScheduleGridVO): void => {
    baseSnapshot = computeGridSnapshot(grid)
    persist()
  };

  const addFromPool = (studentId: number, date: string, slotId: number): ScheduleAddChange => {
    const change: ScheduleAddChange = { clientId: nextClientId(), type: 'ADD', studentId, date, slotId }
    changes.value = [...changes.value, change]
    persist()
    return change
  };

  const moveLesson = (
    lesson: { id: number; lessonDate: string; slotId: number | null },
    toDate: string,
    toSlotId: number,
  ): 'moved' | 'reset' => {
    const related = changes.value.filter(
      (c) => (c.type === 'MOVE' || c.type === 'REMOVE') && c.lessonId === lesson.id,
    )
    const backToOrigin = toDate === lesson.lessonDate && toSlotId === lesson.slotId

    if (backToOrigin) {
      const removedIds = related.map((c) => c.clientId)
      changes.value = changes.value.filter((c) => !removedIds.includes(c.clientId))
      for (const id of removedIds) delete conflicts.value[id]
      persist()
      return 'reset'
    }

    const existing = related.find((c): c is ScheduleMoveChange => c.type === 'MOVE')
    if (existing) {
      changes.value = changes.value.map((c) =>
        c.clientId === existing.clientId ? { ...existing, toDate, toSlotId } : c,
      )
      delete conflicts.value[existing.clientId]
      persist()
      return 'moved'
    }

    // 对已有 REMOVE 的课次执行移动：删 REMOVE 再生成 MOVE
    for (const change of related) delete conflicts.value[change.clientId]
    const removedIds = related.map((c) => c.clientId)
    const move: ScheduleMoveChange = { clientId: nextClientId(), type: 'MOVE', lessonId: lesson.id, toDate, toSlotId }
    changes.value = [...changes.value.filter((c) => !removedIds.includes(c.clientId)), move]
    persist()
    return 'moved'
  };

  const moveVirtual = (clientId: string, toDate: string, toSlotId: number): void => {
    const hit = changes.value.find((c) => c.clientId === clientId)
    if (!hit) return
    let updated: DraftChange
    if (hit.type === 'MOVE') updated = { ...hit, toDate, toSlotId }
    else if (hit.type === 'ADD' || hit.type === 'DEFER_MAKEUP') updated = { ...hit, date: toDate, slotId: toSlotId }
    else return
    changes.value = changes.value.map((c) => (c.clientId === clientId ? updated : c))
    delete conflicts.value[clientId]
    persist()
  };

  const removeLesson = (lessonId: number): void => {
    const related = changes.value.filter(
      (c) => (c.type === 'MOVE' || c.type === 'REMOVE') && c.lessonId === lessonId,
    )
    const existingRemove = related.find((c): c is ScheduleRemoveChange => c.type === 'REMOVE')
    if (existingRemove) {
      // 已有 REMOVE（可能带冲突）保持不动
      return
    }
    for (const change of related) delete conflicts.value[change.clientId]
    const removedIds = related.map((c) => c.clientId)
    const remove: ScheduleRemoveChange = { clientId: nextClientId(), type: 'REMOVE', lessonId }
    changes.value = [...changes.value.filter((c) => !removedIds.includes(c.clientId)), remove]
    persist()
  };

  const removeVirtual = (clientId: string): void => {
    changes.value = changes.value.filter((c) => c.clientId !== clientId)
    delete conflicts.value[clientId]
    persist()
  };

  const makeupDeferred = (originLessonId: number, date: string, slotId: number): ScheduleDeferMakeupChange => {
    const existing = changes.value.find(
      (c): c is ScheduleDeferMakeupChange => c.type === 'DEFER_MAKEUP' && c.originLessonId === originLessonId,
    )
    if (existing) {
      const updated: ScheduleDeferMakeupChange = { ...existing, date, slotId }
      changes.value = changes.value.map((c) => (c.clientId === existing.clientId ? updated : c))
      delete conflicts.value[existing.clientId]
      persist()
      return updated
    }
    const change: ScheduleDeferMakeupChange = {
      clientId: nextClientId(),
      type: 'DEFER_MAKEUP',
      originLessonId,
      date,
      slotId,
    }
    changes.value = [...changes.value, change]
    persist()
    return change
  };

  const applySaveResult = (result: Pick<ScheduleSaveResultVO, 'saved' | 'conflicts'>): void => {
    const savedIds = new Set((result.saved ?? []).map((s) => s.clientId))
    changes.value = changes.value.filter((c) => !savedIds.has(c.clientId))
    const keptIds = new Set(changes.value.map((c) => c.clientId))
    const nextConflicts: ConflictMap = {}
    for (const conflict of result.conflicts ?? []) {
      if (keptIds.has(conflict.clientId)) nextConflicts[conflict.clientId] = conflict
    }
    conflicts.value = nextConflicts
    if (changes.value.length === 0) clear()
    else persist()
  };

  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  function clear(): void {
    resetState()
    removeStore()
  }

  return {
    ctx,
    changes,
    conflicts,
    restored,
    staleWarning,
    key,
    dirty,
    conflictCount,
    init,
    rebase,
    addFromPool,
    moveLesson,
    moveVirtual,
    removeLesson,
    removeVirtual,
    makeupDeferred,
    applySaveResult,
    clear,
  }
};
