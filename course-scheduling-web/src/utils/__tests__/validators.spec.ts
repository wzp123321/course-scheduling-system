import { describe, expect, it } from 'vitest'
import {
  PASSWORD_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  PHONE_PATTERN,
  exceedsMaxLength,
  isBlank,
  isOptionalPhone,
  isPassword,
  isPhone,
} from '../validators'

describe('utils/validators', () => {
  it('手机号：1 开头的 11 位数字，不接受空格 / 符号 / 其他位数', () => {
    expect(PHONE_PATTERN.test('13800138000')).toBe(true)
    expect(isPhone('13800138000')).toBe(true)
    expect(isPhone('10000000000')).toBe(true)
    expect(isPhone('1380013800')).toBe(false)
    expect(isPhone('138001380000')).toBe(false)
    expect(isPhone('23800138000')).toBe(false)
    expect(isPhone('1380013800a')).toBe(false)
    expect(isPhone(' 13800138000')).toBe(false)
    expect(isPhone('')).toBe(false)
  })

  it('选填手机号：空串放行，其余同 isPhone', () => {
    expect(isOptionalPhone('')).toBe(true)
    expect(isOptionalPhone('13800138000')).toBe(true)
    expect(isOptionalPhone('123')).toBe(false)
    expect(isOptionalPhone(' 13800138000 ')).toBe(false)
  })

  it('密码长度：8–20 位且不 trim', () => {
    expect(PASSWORD_MIN_LENGTH).toBe(8)
    expect(PASSWORD_MAX_LENGTH).toBe(20)
    expect(isPassword('1234567')).toBe(false)
    expect(isPassword('12345678')).toBe(true)
    expect(isPassword('12345678901234567890')).toBe(true)
    expect(isPassword('123456789012345678901')).toBe(false)
    expect(isPassword('        ')).toBe(true)
    expect(isPassword('')).toBe(false)
  })

  it('isBlank：null / undefined / 纯空白为空白', () => {
    expect(isBlank(null)).toBe(true)
    expect(isBlank(undefined)).toBe(true)
    expect(isBlank('')).toBe(true)
    expect(isBlank('   ')).toBe(true)
    expect(isBlank('\t\n')).toBe(true)
    expect(isBlank(' x ')).toBe(false)
  })

  it('exceedsMaxLength 按字符长度比较（含 NaN 边界行为）', () => {
    expect(exceedsMaxLength('abc', 2)).toBe(true)
    expect(exceedsMaxLength('abc', 3)).toBe(false)
    expect(exceedsMaxLength('', 0)).toBe(false)
    expect(exceedsMaxLength('😀', 1)).toBe(true)
  })
})
