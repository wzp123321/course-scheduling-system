import { describe, expect, it } from 'vitest'
import { centsToYuan, formatPriceRange, formatYuan, yuanToCents } from '../money'

describe('utils/money', () => {
  it('yuanToCents 四舍五入到分', () => {
    expect(yuanToCents(150.5)).toBe(15050)
    expect(yuanToCents('200')).toBe(20000)
    expect(yuanToCents(0.1 + 0.2)).toBe(30)
  })

  it('centsToYuan 回填为元', () => {
    expect(centsToYuan(15050)).toBe(150.5)
    expect(centsToYuan(20000)).toBe(200)
  })

  it('formatYuan 千分位、去整元小数、负数用 U+2212', () => {
    expect(formatYuan(20000)).toBe('¥200')
    expect(formatYuan(15050)).toBe('¥150.50')
    expect(formatYuan(1860000)).toBe('¥18,600')
    expect(formatYuan(0)).toBe('¥0')
    expect(formatYuan(-100)).toBe('−¥1')
    expect(formatYuan(null)).toBe('—')
  })

  it('formatPriceRange 区间展示', () => {
    expect(formatPriceRange(null, null)).toBe('—')
    expect(formatPriceRange(20000, 20000)).toBe('¥200')
    expect(formatPriceRange(20000, 25000)).toBe('¥200 – ¥250')
  })
})
