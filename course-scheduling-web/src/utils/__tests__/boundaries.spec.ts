import { describe, expect, it } from 'vitest'
import { centsToYuan, formatPriceRange, formatYuan, yuanToCents } from '../money'
import { formatMinutes, hoursToMinutes, minutesToHours } from '../duration'
import { addMonths, formatDate, formatMonth, isAfterDate, monthLabel, shortDate, weekdayLabel } from '../date'
import { diffMinutes, formatSlotRange, isTimeOverlap, timeToMinutes } from '../time'
import { getClientArea, getSourceClient, setClientArea } from '../sourceClient'

describe('utils/money 边界', () => {
  it('formatYuan：分位进位、不足一元、负数分位、NaN/undefined 兜底', () => {
    expect(formatYuan(1)).toBe('¥0.01')
    expect(formatYuan(99)).toBe('¥0.99')
    expect(formatYuan(101)).toBe('¥1.01')
    expect(formatYuan(150.5)).toBe('¥1.51')
    expect(formatYuan(-15050)).toBe('−¥150.50')
    expect(formatYuan(-0)).toBe('¥0')
    expect(formatYuan(100000001)).toBe('¥1,000,000.01')
    expect(formatYuan(Number.NaN)).toBe('—')
    expect(formatYuan(undefined)).toBe('—')
  })

  it('yuanToCents 负数与四舍五入；centsToYuan 保留分', () => {
    expect(yuanToCents(-1.5)).toBe(-150)
    expect(yuanToCents(0.004)).toBe(0)
    expect(yuanToCents(1.005)).toBe(100)
    expect(yuanToCents(199.999)).toBe(20000)
    expect(centsToYuan(-15050)).toBe(-150.5)
    expect(centsToYuan(1)).toBe(0.01)
    expect(centsToYuan(0)).toBe(0)
  })

  it('formatPriceRange：仅下限 / 仅上限 / 上下限不同 / 相同', () => {
    expect(formatPriceRange(undefined, undefined)).toBe('—')
    expect(formatPriceRange(20000, undefined)).toBe('¥200')
    expect(formatPriceRange(undefined, 25000)).toBe('¥250')
    expect(formatPriceRange(20000, 25000)).toBe('¥200 – ¥250')
    expect(formatPriceRange(0, 0)).toBe('¥0')
  })
})

describe('utils/duration 边界', () => {
  it('minutesToHours 保留两位小数并四舍五入', () => {
    expect(minutesToHours(0)).toBe(0)
    expect(minutesToHours(45)).toBe(0.75)
    expect(minutesToHours(1)).toBe(0.02)
    expect(minutesToHours(59)).toBe(0.98)
    expect(minutesToHours(-30)).toBe(-0.5)
  })

  it('hoursToMinutes 四舍五入到整分钟', () => {
    expect(hoursToMinutes(0)).toBe(0)
    expect(hoursToMinutes(0.25)).toBe(15)
    expect(hoursToMinutes(1.001)).toBe(60)
    expect(hoursToMinutes(1.999)).toBe(120)
  })

  it('formatMinutes：0 显示 0 小时，负数 / NaN / undefined 有兜底', () => {
    expect(formatMinutes(0)).toBe('0 小时')
    expect(formatMinutes(45)).toBe('0.75 小时')
    expect(formatMinutes(-60)).toBe('-1 小时')
    expect(formatMinutes(Number.NaN)).toBe('—')
    expect(formatMinutes(undefined)).toBe('—')
  })
})

describe('utils/date 边界', () => {
  it('addMonths 跨年 / 大幅偏移 / 非法入参原样返回', () => {
    expect(addMonths('2027-01', -13)).toBe('2025-12')
    expect(addMonths('2028-02', 23)).toBe('2030-01')
    expect(addMonths('bad', 1)).toBe('bad')
    expect(addMonths('2027', 1)).toBe('2027')
  })

  it('monthLabel / shortDate / weekdayLabel 非法字符串兜底', () => {
    expect(monthLabel(undefined)).toBe('—')
    expect(monthLabel('bad')).toBe('bad')
    expect(monthLabel('2027-13')).toBe('2027年13月')
    expect(shortDate('bad')).toBe('bad')
    expect(shortDate('2027-01')).toBe('2027-01')
    expect(weekdayLabel('bad')).toBe('')
    expect(weekdayLabel('2027-02')).toBe('')
  })

  it('formatDate / formatMonth 补零与闰年月末', () => {
    expect(formatDate(new Date(2028, 1, 29))).toBe('2028-02-29')
    expect(formatMonth(new Date(2027, 11, 31))).toBe('2027-12')
    expect(formatDate(new Date(2027, 0, 1))).toBe('2027-01-01')
  })

  it('weekdayLabel 覆盖跨年与月末', () => {
    expect(weekdayLabel('2027-12-31')).toBe('周五')
    expect(weekdayLabel('2028-01-01')).toBe('周六')
    expect(weekdayLabel('2028-02-29')).toBe('周二')
  })

  it('isAfterDate 字符串比较边界', () => {
    expect(isAfterDate('2027-02-01', '2027-01-31')).toBe(true)
    expect(isAfterDate('2027-01-31', '2027-02-01')).toBe(false)
    expect(isAfterDate('', '2027-01-01')).toBe(false)
  })
})

describe('utils/time 边界', () => {
  it('timeToMinutes 跨午夜之前与整点', () => {
    expect(timeToMinutes('00:00')).toBe(0)
    expect(timeToMinutes('23:59')).toBe(1439)
    expect(diffMinutes('23:00', '00:30')).toBe(-1350)
  })

  it('formatSlotRange 原样拼接', () => {
    expect(formatSlotRange('', '')).toBe('-')
    expect(formatSlotRange('09:00', '10:30')).toBe('09:00-10:30')
  })

  it('isTimeOverlap 相邻 / 包含 / 跨零点时段', () => {
    expect(isTimeOverlap('09:00', '10:00', '10:00', '11:00')).toBe(false)
    expect(isTimeOverlap('09:00', '12:00', '10:00', '11:00')).toBe(true)
    expect(isTimeOverlap('23:00', '23:59', '00:00', '01:00')).toBe(false)
  })
})

describe('utils/sourceClient', () => {
  it('默认 web-admin；切换路由区后 getSourceClient 随之变化', () => {
    setClientArea('admin')
    expect(getClientArea()).toBe('admin')
    expect(getSourceClient()).toBe('web-admin')

    setClientArea('workbench')
    expect(getClientArea()).toBe('workbench')
    expect(getSourceClient()).toBe('web-workbench')

    setClientArea('admin')
    expect(getSourceClient()).toBe('web-admin')
  })
})
