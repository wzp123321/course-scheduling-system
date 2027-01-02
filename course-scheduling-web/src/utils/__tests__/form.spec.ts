import { describe, expect, it } from 'vitest'
import type { FormItemRule } from 'element-plus'
import {
  SLOT_NAME_MAX_LENGTH,
  isHHmm,
  slotEndTimeRule,
  slotNameRule,
  slotStartTimeRule,
} from '../form'

/** 同步执行单条规则，返回错误信息（通过则 undefined） */
const runRule = (rule: FormItemRule, value: unknown): string | undefined => {
  let message: string | undefined
  const callback = (error?: string | Error): void => {
    if (error) message = typeof error === 'string' ? error : error.message
  }
  const validator = rule.validator as (rule: FormItemRule, value: unknown, callback: (error?: string | Error) => void) => void
  validator(rule, value, callback)
  return message
};

describe('utils/form 时段校验规则', () => {
  it('isHHmm', () => {
    expect(isHHmm('00:00')).toBe(true)
    expect(isHHmm('09:30')).toBe(true)
    expect(isHHmm('23:59')).toBe(true)
    expect(isHHmm('24:00')).toBe(false)
    expect(isHHmm('9:30')).toBe(false)
    expect(isHHmm('09:60')).toBe(false)
    expect(isHHmm('')).toBe(false)
  })

  it('slotNameRule：必填 + 1–10 字符（trim 后判断）', () => {
    expect(SLOT_NAME_MAX_LENGTH).toBe(10)
    expect(runRule(slotNameRule, '')).toBe('请输入时段名称')
    expect(runRule(slotNameRule, '   ')).toBe('请输入时段名称')
    expect(runRule(slotNameRule, undefined)).toBe('请输入时段名称')
    expect(runRule(slotNameRule, '上午')).toBeUndefined()
    expect(runRule(slotNameRule, '一二三四五六七八九十')).toBeUndefined()
    expect(runRule(slotNameRule, '一二三四五六七八九十一')).toBe('时段名称最多 10 个字符')
  })

  it('slotStartTimeRule：必填 HH:mm', () => {
    expect(runRule(slotStartTimeRule, '')).toBe('请选择开始时间')
    expect(runRule(slotStartTimeRule, '9:00')).toBe('开始时间格式应为 HH:mm')
    expect(runRule(slotStartTimeRule, '09:00')).toBeUndefined()
  })

  it('slotEndTimeRule：必填 HH:mm 且晚于开始时间', () => {
    const endRule = slotEndTimeRule(() => '10:00')
    expect(runRule(endRule, '')).toBe('请选择结束时间')
    expect(runRule(endRule, '10:00')).toBe('结束时间需晚于开始时间')
    expect(runRule(endRule, '09:30')).toBe('结束时间需晚于开始时间')
    expect(runRule(endRule, '10:30')).toBeUndefined()
  })

  it('slotEndTimeRule：开始时间为空 / 非法时只校验结束时间自身格式', () => {
    expect(runRule(slotEndTimeRule(() => ''), '10:00')).toBeUndefined()
    expect(runRule(slotEndTimeRule(() => ''), '')).toBe('请选择结束时间')
  })
})
