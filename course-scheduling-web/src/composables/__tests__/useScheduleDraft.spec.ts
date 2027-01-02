import { beforeEach, describe, expect, it } from 'vitest'
import {
  DRAFT_SCHEMA_VERSION,
  computeGridSnapshot,
  draftStorageKey,
  isSameSnapshot,
  useScheduleDraft,
} from '../useScheduleDraft'
import type { DraftChange, ScheduleDraft } from '@/types/schedule'
import { makeConflict, makeCtx, makeGrid, makeSaved } from './fixtures'

const ctx = makeCtx()
const key = draftStorageKey(ctx)

const stored = (): ScheduleDraft | null => {
  const raw = localStorage.getItem(key)
  return raw ? (JSON.parse(raw) as ScheduleDraft) : null
};

/** 会话 1 造一条可恢复草稿 */
const seed = (draft = useScheduleDraft()) => {
  draft.init(makeGrid(), ctx)
  return draft
};

describe('composables/useScheduleDraft（frontend-design §5.2 T01–T24）', () => {
  beforeEach(() => localStorage.clear())

  it('T01 空存储初始化', () => {
    const draft = useScheduleDraft()
    const result = draft.init(makeGrid(), ctx)
    expect(draft.changes.value).toEqual([])
    expect(draft.dirty.value).toBe(false)
    expect(draft.restored.value).toBe(false)
    expect(draft.staleWarning.value).toBeNull()
    expect(localStorage.getItem(key)).toBeNull()
    expect(result).toEqual({ restored: false, restoredCount: 0, dropped: [], stale: false, warning: null })
  })

  it('T02 key 生成与跨教师 / 月份 / 学科隔离', () => {
    expect(draftStorageKey({ teacherId: 1, month: '2027-02', subjectId: 1 })).toBe('draft:1:2027-02:1')
    const d1 = seed()
    d1.addFromPool(3, '2027-02-06', 2)
    expect(localStorage.getItem(key)).not.toBeNull()

    for (const other of [makeCtx({ teacherId: 2 }), makeCtx({ month: '2027-03' }), makeCtx({ subjectId: 2 })]) {
      const d2 = useScheduleDraft()
      d2.init(makeGrid(), other)
      expect(d2.changes.value).toEqual([])
      expect(d2.restored.value).toBe(false)
      expect(localStorage.getItem(draftStorageKey(other))).toBeNull()
    }
  })

  it('T03 新增变更持久化', () => {
    const draft = seed()
    const change = draft.addFromPool(3, '2027-02-06', 2)
    expect(change.type).toBe('ADD')
    expect(change.clientId.length).toBeGreaterThanOrEqual(1)
    expect(change.clientId.length).toBeLessThanOrEqual(64)
    expect(draft.changes.value).toEqual([change])
    expect(draft.dirty.value).toBe(true)
    const data = stored()!
    expect(data.schemaVersion).toBe(DRAFT_SCHEMA_VERSION)
    expect(data.teacherId).toBe(1)
    expect(data.month).toBe('2027-02')
    expect(data.subjectId).toBe(1)
    expect(data.changes[0]).toEqual(change)
    expect(data.baseSnapshot).toBeDefined()
    expect(data.updatedAt).toBeTruthy()
  })

  it('T04 clientId 唯一', () => {
    const draft = seed()
    const ids = [
      draft.addFromPool(3, '2027-02-06', 2).clientId,
      draft.addFromPool(3, '2027-02-07', 1).clientId,
      draft.addFromPool(3, '2027-02-07', 2).clientId,
    ]
    expect(new Set(ids).size).toBe(3)
    for (const id of ids) expect(id).toMatch(/^[A-Za-z0-9_-]{1,64}$/)
  })

  it('T05 刷新恢复：会话 2 恢复 3 项变更且顺序不变', () => {
    const s1 = seed()
    s1.addFromPool(3, '2027-02-06', 2)
    s1.addFromPool(3, '2027-02-07', 1)
    s1.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    const before = JSON.parse(JSON.stringify(s1.changes.value)) as DraftChange[]

    const s2 = useScheduleDraft()
    const result = s2.init(makeGrid(), ctx)
    expect(result.restored).toBe(true)
    expect(result.restoredCount).toBe(3)
    expect(s2.restored.value).toBe(true)
    expect(s2.changes.value).toEqual(before)
    expect(s2.staleWarning.value).toBeNull()
    expect(s2.dirty.value).toBe(true)
  })

  it('T06 版本一致不误报（days / cells 顺序打乱）', () => {
    const s1 = seed()
    s1.addFromPool(3, '2027-02-06', 2)
    const grid = makeGrid()
    grid.days = [...grid.days].reverse()
    grid.days.forEach((d) => (d.cells = [...d.cells].reverse()))
    expect(isSameSnapshot(computeGridSnapshot(grid), computeGridSnapshot(makeGrid()))).toBe(true)

    const s2 = useScheduleDraft()
    s2.init(grid, ctx)
    expect(s2.staleWarning.value).toBeNull()
    expect(s2.changes.value).toHaveLength(1)
  })

  it('T07 版本不一致提示且基线刷新', () => {
    const s1 = seed()
    s1.addFromPool(3, '2027-02-07', 2)
    const newGrid = makeGrid()
    newGrid.days[1].cells[1].lesson = {
      id: 102,
      studentId: 3,
      studentName: '张伟',
      subjectId: 1,
      subjectName: '语文',
      status: 'PENDING',
      statusLabel: '待上课',
      pausedPending: false,
      originType: 'NEW',
      isMakeup: false,
      billId: null,
      slotStart: '14:00',
      slotEnd: '15:30',
    }

    const s2 = useScheduleDraft()
    const result = s2.init(newGrid, ctx)
    expect(result.stale).toBe(true)
    expect(s2.staleWarning.value).toContain('已发生变化')
    expect(s2.changes.value).toHaveLength(1)
    expect(stored()!.baseSnapshot).toEqual(computeGridSnapshot(newGrid))
  })

  it('T08 失效变更剔除', () => {
    const s1 = seed()
    s1.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    s1.addFromPool(9, '2027-02-07', 1) // 学生 9 不在池
    s1.makeupDeferred(88, '2027-02-06', 2)

    const newGrid = makeGrid()
    newGrid.days[0].cells[0].lesson!.status = 'COMPLETED'
    newGrid.students = []
    newGrid.deferred = []

    const s2 = useScheduleDraft()
    const result = s2.init(newGrid, ctx)
    expect(result.dropped).toHaveLength(3)
    expect(s2.changes.value).toEqual([])
    expect(s2.restored.value).toBe(false)
    expect(s2.staleWarning.value).toContain('失效')
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T09 目标日期变为不可编辑：剔除该项', () => {
    const s1 = seed()
    s1.addFromPool(3, '2027-02-06', 2)
    s1.addFromPool(3, '2027-02-07', 2)
    const newGrid = makeGrid()
    newGrid.days[0].editable = false

    const s2 = useScheduleDraft()
    const result = s2.init(newGrid, ctx)
    expect(result.dropped).toHaveLength(1)
    expect(result.dropped[0].type).toBe('ADD')
    expect(s2.changes.value).toHaveLength(1)
    expect(localStorage.getItem(key)).not.toBeNull()
  })

  it('T10 整月只读：全部丢弃', () => {
    seed().addFromPool(3, '2027-02-06', 2)
    const newGrid = makeGrid({ editable: false })
    const s2 = useScheduleDraft()
    const result = s2.init(newGrid, ctx)
    expect(result.dropped).toHaveLength(1)
    expect(s2.changes.value).toEqual([])
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T11 MOVE 二次移动原位更新', () => {
    const draft = seed()
    const first = draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    const clientId = (draft.changes.value[0] as { clientId: string }).clientId
    draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 1)
    expect(first).toBe('moved')
    expect(draft.changes.value).toHaveLength(1)
    const move = draft.changes.value[0] as { type: string; toDate: string; toSlotId: number; clientId: string }
    expect(move.type).toBe('MOVE')
    expect(move.toDate).toBe('2027-02-07')
    expect(move.toSlotId).toBe(1)
    expect(move.clientId).toBe(clientId)
  })

  it('T12 MOVE 回原位抵消', () => {
    const draft = seed()
    draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    const result = draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-06', 1)
    expect(result).toBe('reset')
    expect(draft.changes.value).toEqual([])
    expect(draft.dirty.value).toBe(false)
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T13 草稿虚拟课次二次移动 / 取消', () => {
    const draft = seed()
    const change = draft.addFromPool(3, '2027-02-06', 2)
    draft.moveVirtual(change.clientId, '2027-02-07', 1)
    expect(draft.changes.value).toHaveLength(1)
    expect(draft.changes.value[0]).toMatchObject({ date: '2027-02-07', slotId: 1 })
    draft.removeVirtual(change.clientId)
    expect(draft.changes.value).toEqual([])
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T14 服务端课次带 MOVE 时取消，再移动', () => {
    const draft = seed()
    draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 2)
    draft.removeLesson(101)
    expect(draft.changes.value).toHaveLength(1)
    expect(draft.changes.value[0].type).toBe('REMOVE')
    draft.moveLesson({ id: 101, lessonDate: '2027-02-06', slotId: 1 }, '2027-02-07', 1)
    expect(draft.changes.value).toHaveLength(1)
    expect(draft.changes.value[0].type).toBe('MOVE')
  })

  it('T15 DEFER_MAKEUP 原位更新与取消', () => {
    const draft = seed()
    const first = draft.makeupDeferred(88, '2027-02-06', 1)
    const second = draft.makeupDeferred(88, '2027-02-07', 2)
    expect(second.clientId).toBe(first.clientId)
    expect(draft.changes.value).toHaveLength(1)
    expect(draft.changes.value[0]).toMatchObject({ date: '2027-02-07', slotId: 2 })
    draft.removeVirtual(second.clientId)
    expect(draft.changes.value).toEqual([])
  })

  it('T16 保存部分成功：合并冲突项', () => {
    const draft = seed()
    const c1 = draft.addFromPool(3, '2027-02-06', 2).clientId
    const c2 = draft.addFromPool(3, '2027-02-07', 1).clientId
    const c3 = draft.addFromPool(3, '2027-02-07', 2).clientId
    const conflict2 = makeConflict(c2)
    const conflict3 = makeConflict(c3)
    draft.applySaveResult({ saved: [makeSaved(c1)], conflicts: [conflict2, conflict3] })

    expect(draft.changes.value.map((c) => c.clientId)).toEqual([c2, c3])
    expect(draft.conflicts.value).toEqual({ [c2]: conflict2, [c3]: conflict3 })
    expect(draft.conflictCount.value).toBe(2)
    expect(draft.dirty.value).toBe(true)
    expect(stored()!.changes.map((c) => c.clientId)).toEqual([c2, c3])
  })

  it('T17 冲突项修正后清除标记', () => {
    const draft = seed()
    const c1 = draft.addFromPool(3, '2027-02-06', 2).clientId
    const c2 = draft.addFromPool(3, '2027-02-07', 1).clientId
    const c3 = draft.addFromPool(3, '2027-02-07', 2).clientId
    draft.applySaveResult({ saved: [makeSaved(c1)], conflicts: [makeConflict(c2), makeConflict(c3)] })

    draft.moveVirtual(c2, '2027-02-06', 1)
    expect(draft.conflicts.value[c2]).toBeUndefined()
    expect(draft.conflicts.value[c3]).toBeDefined()
    expect(stored()!.changes).toHaveLength(2)
  })

  it('T18 全部成功：清除草稿', () => {
    const draft = seed()
    const c1 = draft.addFromPool(3, '2027-02-06', 2).clientId
    const c2 = draft.addFromPool(3, '2027-02-07', 1).clientId
    draft.applySaveResult({ saved: [makeSaved(c1), makeSaved(c2)], conflicts: [] })
    expect(draft.changes.value).toEqual([])
    expect(draft.conflicts.value).toEqual({})
    expect(draft.dirty.value).toBe(false)
    expect(draft.conflictCount.value).toBe(0)
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T19 再次部分成功直到清空', () => {
    const draft = seed()
    const c1 = draft.addFromPool(3, '2027-02-06', 2).clientId
    const c2 = draft.addFromPool(3, '2027-02-07', 1).clientId
    const c3 = draft.addFromPool(3, '2027-02-07', 2).clientId
    draft.applySaveResult({ saved: [makeSaved(c1)], conflicts: [makeConflict(c2), makeConflict(c3)] })

    draft.applySaveResult({ saved: [makeSaved(c2)], conflicts: [makeConflict(c3)] })
    expect(draft.changes.value.map((c) => c.clientId)).toEqual([c3])
    expect(stored()!.changes).toHaveLength(1)

    draft.moveVirtual(c3, '2027-02-06', 1)
    draft.applySaveResult({ saved: [makeSaved(c3)], conflicts: [] })
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T20 rebase 不改变变更、不产生 stale', () => {
    const draft = seed()
    draft.addFromPool(3, '2027-02-07', 2)
    const before = JSON.parse(JSON.stringify(draft.changes.value)) as DraftChange[]
    const newGrid = makeGrid()
    newGrid.today = '2027-02-05'
    draft.rebase(newGrid)

    expect(draft.changes.value).toEqual(before)
    expect(draft.staleWarning.value).toBeNull()
    expect(stored()!.baseSnapshot).toEqual(computeGridSnapshot(newGrid))

    const s2 = useScheduleDraft()
    expect(s2.init(newGrid, ctx).stale).toBe(false)
  })

  it('T21 手动清除 clear()', () => {
    const draft = seed()
    draft.addFromPool(3, '2027-02-06', 2)
    draft.conflicts.value = { c9: makeConflict('c9') }
    draft.clear()
    expect(draft.changes.value).toEqual([])
    expect(draft.conflicts.value).toEqual({})
    expect(draft.dirty.value).toBe(false)
    expect(localStorage.getItem(key)).toBeNull()
  })

  it('T22 损坏 / 不兼容数据容错', () => {
    const variants = [
      'not-json',
      JSON.stringify({ ...JSON.parse(JSON.stringify(storedRaw())), schemaVersion: 99 }),
      JSON.stringify({ ...JSON.parse(JSON.stringify(storedRaw())), teacherId: 999 }),
      JSON.stringify({ ...JSON.parse(JSON.stringify(storedRaw())), changes: 'oops' }),
    ]
    for (const raw of variants) {
      localStorage.setItem(key, raw)
      const draft = useScheduleDraft()
      expect(() => draft.init(makeGrid(), ctx)).not.toThrow()
      expect(draft.restored.value).toBe(false)
      expect(draft.changes.value).toEqual([])
      expect(localStorage.getItem(key)).toBeNull()
    }
  })

  it('T23 恢复后不恢复冲突标记', () => {
    const s1 = seed()
    const c1 = s1.addFromPool(3, '2027-02-06', 2).clientId
    const c2 = s1.addFromPool(3, '2027-02-07', 1).clientId
    s1.applySaveResult({ saved: [makeSaved(c1)], conflicts: [makeConflict(c2)] })
    expect(s1.conflicts.value[c2]).toBeDefined()

    const s2 = useScheduleDraft()
    s2.init(makeGrid(), ctx)
    expect(s2.conflicts.value).toEqual({})
  })

  it('T24 纯函数 computeGridSnapshot：排序、敏感性与顺序无关', () => {
    const grid = makeGrid()
    const snapshot = computeGridSnapshot(grid)
    expect(snapshot.lessons).toEqual([[101, 'PENDING', '2027-02-06', 1, null]])
    expect(snapshot.deferredIds).toEqual([88])

    const changed = makeGrid()
    changed.days[0].cells[0].lesson!.status = 'COMPLETED'
    changed.days[0].cells[0].lesson!.billId = 30
    expect(isSameSnapshot(snapshot, computeGridSnapshot(changed))).toBe(false)

    const addedDeferred = makeGrid()
    addedDeferred.deferred.push({ ...addedDeferred.deferred[0], originLessonId: 89 })
    expect(isSameSnapshot(snapshot, computeGridSnapshot(addedDeferred))).toBe(false)

    const reversed = makeGrid()
    reversed.days = [...reversed.days].reverse()
    expect(isSameSnapshot(snapshot, computeGridSnapshot(reversed))).toBe(true)
  })
})

/** 构造一份合法存储草稿原文（供 T22 变体使用） */
// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function storedRaw(): ScheduleDraft {
  return {
    schemaVersion: DRAFT_SCHEMA_VERSION,
    ...ctx,
    changes: [{ clientId: 'c1', type: 'ADD', studentId: 3, date: '2027-02-06', slotId: 2 }],
    baseSnapshot: computeGridSnapshot(makeGrid()),
    updatedAt: '2027-02-01T00:00:00.000Z',
  }
}
