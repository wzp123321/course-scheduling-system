import { describe, expect, it } from 'vitest'
import { ref } from 'vue'
import type { FormItemRule } from 'element-plus'
import {
  applyServerErrors,
  clearServerError,
  maskPhone,
  maxLenRule,
  optionalPhoneRule,
  passwordRule,
  phoneRule,
  required,
} from '../form'
import { ApiError } from '@/api/error'

/** 同步执行单条规则，返回错误信息（通过则 undefined） */
const runRule = (rule: FormItemRule, value: unknown): string | undefined => {
  let message: string | undefined
  const callback = (error?: string | Error): void => {
    if (error) message = typeof error === 'string' ? error : error.message
  }
  const validator = rule.validator as (
    rule: FormItemRule,
    value: unknown,
    callback: (error?: string | Error) => void,
  ) => void
  validator(rule, value, callback)
  return message
};

describe('utils/form required 规则', () => {
  it('必填：空值 / 纯空白 / null / undefined 报错，0 与 false 视为已填', () => {
    const rule = required('姓名必填')
    expect(runRule(rule, '')).toBe('姓名必填')
    expect(runRule(rule, '   ')).toBe('姓名必填')
    expect(runRule(rule, null)).toBe('姓名必填')
    expect(runRule(rule, undefined)).toBe('姓名必填')
    expect(runRule(rule, '张伟')).toBeUndefined()
    expect(runRule(rule, 0)).toBeUndefined()
    expect(runRule(rule, false)).toBeUndefined()
  })

  it('默认文案为「此项为必填项」', () => {
    expect(runRule(required(), '')).toBe('此项为必填项')
  })
})

describe('utils/form 手机号与密码规则', () => {
  it('phoneRule：空值放行，非空须为 11 位手机号', () => {
    expect(runRule(phoneRule, '')).toBeUndefined()
    expect(runRule(phoneRule, undefined)).toBeUndefined()
    expect(runRule(phoneRule, ' 13800138000 ')).toBeUndefined()
    expect(runRule(phoneRule, '1380013800')).toBe('请输入 11 位手机号')
    expect(runRule(phoneRule, 'abc')).toBe('请输入 11 位手机号')
  })

  it('optionalPhoneRule：空串放行，非空校验格式', () => {
    expect(runRule(optionalPhoneRule, '')).toBeUndefined()
    expect(runRule(optionalPhoneRule, '13800138000')).toBeUndefined()
    expect(runRule(optionalPhoneRule, '12345')).toBe('请输入 11 位手机号')
  })

  it('passwordRule：空值放行，8–20 位；不 trim 空白', () => {
    expect(runRule(passwordRule, '')).toBeUndefined()
    expect(runRule(passwordRule, '1234567')).toBe('密码长度为 8–20 位')
    expect(runRule(passwordRule, '12345678')).toBeUndefined()
    expect(runRule(passwordRule, '12345678901234567890')).toBeUndefined()
    expect(runRule(passwordRule, '123456789012345678901')).toBe('密码长度为 8–20 位')
    expect(runRule(passwordRule, '        ')).toBeUndefined()
  })
})

describe('utils/form maxLenRule 与 maskPhone', () => {
  it('maxLenRule：空值放行，正整数上限内通过', () => {
    const rule = maxLenRule(5)
    expect(runRule(rule, '')).toBeUndefined()
    expect(runRule(rule, '12345')).toBeUndefined()
    expect(runRule(rule, '123456')).toBe('最多输入 5 个字符')
    expect(runRule(rule, 123456)).toBe('最多输入 5 个字符')
  })

  it('maskPhone：空值返回空串，短号原样，正常号脱敏中间四位', () => {
    expect(maskPhone(null)).toBe('')
    expect(maskPhone(undefined)).toBe('')
    expect(maskPhone('')).toBe('')
    expect(maskPhone('123456')).toBe('123456')
    expect(maskPhone('13800138000')).toBe('138****8000')
    expect(maskPhone('  13800138000  ')).toBe('138****8000')
  })
})

describe('utils/form 服务端字段错误回填', () => {
  it('applyServerErrors：仅补缺失字段，保留已有值，返回 true', () => {
    const target = ref<Record<string, string>>({ name: '已有人工错误' })
    const err = new ApiError(40001, '校验失败', {
      fieldErrors: [
        { field: 'name', message: '服务端姓名错误' },
        { field: 'phone', message: '手机号非法' },
      ],
    })
    expect(applyServerErrors(target, err)).toBe(true)
    expect(target.value).toEqual({ name: '已有人工错误', phone: '手机号非法' })
  })

  it('applyServerErrors：非字段校验错误返回 false 且不改动', () => {
    const target = ref<Record<string, string>>({ name: 'x' })
    expect(applyServerErrors(target, new ApiError(40002, '业务错误', null))).toBe(false)
    expect(applyServerErrors(target, new Error('network'))).toBe(false)
    expect(applyServerErrors(target, null)).toBe(false)
    expect(target.value).toEqual({ name: 'x' })
  })

  it('clearServerError：移除存在的字段生成新对象；不存在时不改动引用', () => {
    const target = ref<Record<string, string>>({ name: 'x', phone: 'y' })
    const snapshot = target.value
    clearServerError(target, 'name')
    expect(target.value).toEqual({ phone: 'y' })
    expect(target.value).not.toBe(snapshot)

    clearServerError(target, 'missing')
    expect(target.value).toEqual({ phone: 'y' })
  })
})
