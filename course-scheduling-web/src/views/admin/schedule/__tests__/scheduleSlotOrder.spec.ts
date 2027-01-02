import { describe, expect, it } from 'vitest'
import { sortSlotsByStartTime } from '../scheduleSlotOrder'

const slot = (id: number, startTime: string, sortOrder: number) => {
  return { id, startTime, endTime: '12:00', name: '', sortOrder }
};

describe('views/admin/schedule/scheduleSlotOrder', () => {
  it('按开始时间升序，修正 sortOrder 重复导致的乱序', () => {
    // 数据态实测：10:00-12:00(sort=1,id=1) 排在 09:00-10:30(sort=1,id=2) 之前
    const slots = [slot(1, '10:00', 1), slot(2, '09:00', 1), slot(3, '13:30', 2), slot(4, '07:30', 1)]
    const sorted = sortSlotsByStartTime(slots)
    expect(sorted.map((s) => s.startTime)).toEqual(['07:30', '09:00', '10:00', '13:30'])
  })

  it('startTime 相同时保持原相对顺序（稳定排序，不破坏下游选择/导出约定）', () => {
    const slots = [slot(1, '10:00', 2), slot(2, '10:00', 1)]
    const sorted = sortSlotsByStartTime(slots)
    expect(sorted.map((s) => s.id)).toEqual([1, 2])
  })

  it('不修改原数组', () => {
    const slots = [slot(1, '13:30', 1), slot(2, '07:30', 1)]
    sortSlotsByStartTime(slots)
    expect(slots.map((s) => s.id)).toEqual([1, 2])
  })
})
