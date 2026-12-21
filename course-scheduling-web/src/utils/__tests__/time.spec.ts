import { describe, expect, it } from 'vitest'
import { diffMinutes, formatSlotRange, isTimeOverlap, timeToMinutes } from '../time'
import { minutesToHours, hoursToMinutes, formatMinutes } from '../duration'

describe('utils/time', () => {
  it('timeToMinutes / diffMinutes', () => {
    expect(timeToMinutes('09:30')).toBe(570)
    expect(timeToMinutes('00:00')).toBe(0)
    expect(diffMinutes('09:00', '10:30')).toBe(90)
    expect(diffMinutes('10:30', '09:00')).toBe(-90)
  })

  it('formatSlotRange', () => {
    expect(formatSlotRange('09:00', '10:30')).toBe('09:00-10:30')
  })

  it('isTimeOverlap 半开区间', () => {
    expect(isTimeOverlap('09:00', '10:30', '10:00', '11:00')).toBe(true)
    expect(isTimeOverlap('09:00', '10:30', '10:30', '12:00')).toBe(false)
    expect(isTimeOverlap('09:00', '10:30', '08:00', '09:30')).toBe(true)
    expect(isTimeOverlap('09:00', '10:30', '07:00', '08:00')).toBe(false)
  })
})

describe('utils/duration', () => {
  it('minutesToHours / hoursToMinutes', () => {
    expect(minutesToHours(90)).toBe(1.5)
    expect(minutesToHours(120)).toBe(2)
    expect(hoursToMinutes(1.5)).toBe(90)
    expect(hoursToMinutes(0.1)).toBe(6)
  })

  it('formatMinutes', () => {
    expect(formatMinutes(120)).toBe('2 小时')
    expect(formatMinutes(90)).toBe('1.5 小时')
    expect(formatMinutes(null)).toBe('—')
  })
})
