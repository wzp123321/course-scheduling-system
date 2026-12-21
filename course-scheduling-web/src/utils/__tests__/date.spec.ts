import { describe, expect, it } from 'vitest'
import {
  addMonths,
  currentMonth,
  formatDate,
  formatMonth,
  isAfterDate,
  monthLabel,
  nextMonth,
  prevMonth,
  shortDate,
  todayCnLabel,
  todayStr,
  weekdayLabel,
} from '../date'

describe('utils/date', () => {
  it('addMonths / prevMonth / nextMonth 纯整数运算', () => {
    expect(addMonths('2027-01', -1)).toBe('2026-12')
    expect(addMonths('2027-12', 1)).toBe('2028-01')
    expect(addMonths('2027-01', 0)).toBe('2027-01')
    expect(addMonths('2027-03', -14)).toBe('2026-01')
    expect(prevMonth('2027-01')).toBe('2026-12')
    expect(nextMonth('2027-01')).toBe('2027-02')
  })

  it('monthLabel / shortDate 空值兜底', () => {
    expect(monthLabel('2027-01')).toBe('2027年1月')
    expect(monthLabel('')).toBe('—')
    expect(shortDate('2027-01-05')).toBe('1月5日')
    expect(shortDate(null)).toBe('—')
  })

  it('weekdayLabel 按本地日期计算', () => {
    expect(weekdayLabel('2027-01-05')).toBe('周二')
    expect(weekdayLabel('2027-01-03')).toBe('周日')
    expect(weekdayLabel('2027-01-04')).toBe('周一')
  })

  it('formatDate / formatMonth / today / todayCnLabel', () => {
    expect(formatDate(new Date(2027, 0, 5))).toBe('2027-01-05')
    expect(formatMonth(new Date(2027, 0, 5))).toBe('2027-01')
    expect(todayStr()).toMatch(/^\d{4}-\d{2}-\d{2}$/)
    expect(currentMonth()).toMatch(/^\d{4}-\d{2}$/)
    expect(todayCnLabel()).toMatch(/^\d{4}年\d{1,2}月\d{1,2}日 周[一二三四五六日]$/)
  })

  it('isAfterDate 字符串比较', () => {
    expect(isAfterDate('2027-01-06', '2027-01-05')).toBe(true)
    expect(isAfterDate('2027-01-05', '2027-01-05')).toBe(false)
  })
})
