import { beforeEach, describe, expect, it } from 'vitest'
import {
  SCHEDULE_SELECTION_PREFIX,
  isScheduleMonth,
  loadScheduleSelection,
  saveScheduleSelection,
  scheduleSelectionKey,
} from '../scheduleSelection'

beforeEach(() => localStorage.clear())

describe('schedule/scheduleSelection 本地选择持久化', () => {
  it('key 按教师隔离', () => {
    expect(scheduleSelectionKey(1)).toBe(`${SCHEDULE_SELECTION_PREFIX}1`)
    expect(scheduleSelectionKey(1)).not.toBe(scheduleSelectionKey(2))
  })

  it('无记录返回 null；保存后可完整恢复', () => {
    expect(loadScheduleSelection(1)).toBeNull()
    saveScheduleSelection(1, { month: '2027-02', subjectId: 2 })
    expect(loadScheduleSelection(1)).toEqual({ month: '2027-02', subjectId: 2 })
    expect(loadScheduleSelection(2)).toBeNull()
  })

  it('仅保存有效字段：月份或学科缺失时保留另一半', () => {
    saveScheduleSelection(1, { month: '2027-03', subjectId: null })
    expect(loadScheduleSelection(1)).toEqual({ month: '2027-03' })

    saveScheduleSelection(1, { month: undefined, subjectId: 4 })
    expect(loadScheduleSelection(1)).toEqual({ subjectId: 4 })
  })

  it('isScheduleMonth 仅接受 YYYY-MM（01–12）', () => {
    expect(isScheduleMonth('2027-01')).toBe(true)
    expect(isScheduleMonth('2027-12')).toBe(true)
    expect(isScheduleMonth('2027-00')).toBe(false)
    expect(isScheduleMonth('2027-13')).toBe(false)
    expect(isScheduleMonth('2027-1')).toBe(false)
    expect(isScheduleMonth('2027-01-01')).toBe(false)
    expect(isScheduleMonth(202701)).toBe(false)
    expect(isScheduleMonth(null)).toBe(false)
  })

  it('存储中的非法字段与损坏数据被忽略', () => {
    localStorage.setItem(scheduleSelectionKey(1), JSON.stringify({ month: '2027-13', subjectId: -1 }))
    expect(loadScheduleSelection(1)).toBeNull()

    localStorage.setItem(scheduleSelectionKey(1), JSON.stringify({ month: '2027-05', subjectId: '2' }))
    expect(loadScheduleSelection(1)).toEqual({ month: '2027-05' })

    for (const raw of ['not-json', 'null', '[]', '2027']) {
      localStorage.setItem(scheduleSelectionKey(1), raw)
      expect(loadScheduleSelection(1)).toBeNull()
    }
  })

  it('写入时过滤非法月份 / 学科；没有有效字段时不落库', () => {
    saveScheduleSelection(1, { month: 'bad', subjectId: 0 })
    expect(localStorage.getItem(scheduleSelectionKey(1))).toBeNull()

    saveScheduleSelection(1, { month: '2027-06', subjectId: 1.5 })
    expect(loadScheduleSelection(1)).toEqual({ month: '2027-06' })
  })
})
