import { describe, expect, it } from 'vitest'
import { ApiError, toFieldErrorMap } from '../error'

describe('api/error ApiError', () => {
  it('保存 code / message / data / httpStatus，默认 name 与 data', () => {
    const err = new ApiError(40001, '参数校验失败', null)
    expect(err).toBeInstanceOf(Error)
    expect(err.name).toBe('ApiError')
    expect(err.code).toBe(40001)
    expect(err.message).toBe('参数校验失败')
    expect(err.data).toBeNull()
    expect(err.httpStatus).toBeUndefined()

    const withStatus = new ApiError(-1, '请求失败（HTTP 500）', { detail: 1 }, 500)
    expect(withStatus.httpStatus).toBe(500)
    expect(withStatus.data).toEqual({ detail: 1 })
  })

  it('fieldErrors：过滤掉非法的字段项', () => {
    const err = new ApiError(40001, '校验失败', {
      fieldErrors: [
        { field: 'name', message: '姓名为必填项' },
        { field: 'phone' },
        null,
        'oops',
        { field: 1, message: 'x' },
        { field: 'grade', message: '请选择年级' },
      ],
    })
    expect(err.fieldErrors).toEqual([
      { field: 'name', message: '姓名为必填项' },
      { field: 'grade', message: '请选择年级' },
    ])
  })

  it('fieldErrors：data 非对象 / 无 fieldErrors 时返回空数组', () => {
    expect(new ApiError(40001, 'x', null).fieldErrors).toEqual([])
    expect(new ApiError(40001, 'x', 'fieldErrors').fieldErrors).toEqual([])
    expect(new ApiError(40001, 'x', { fieldErrors: 'oops' }).fieldErrors).toEqual([])
  })

  it('isFieldValidation：仅 40001 且存在合法字段错误时为 true', () => {
    const withErrors = new ApiError(40001, '校验失败', {
      fieldErrors: [{ field: 'name', message: '必填' }],
    })
    expect(withErrors.isFieldValidation).toBe(true)
    expect(new ApiError(40001, '校验失败', { fieldErrors: [] }).isFieldValidation).toBe(false)
    expect(
      new ApiError(40002, '校验失败', { fieldErrors: [{ field: 'name', message: '必填' }] }).isFieldValidation,
    ).toBe(false)
    expect(new ApiError(40001, '校验失败', null).isFieldValidation).toBe(false)
  })
})

describe('api/error toFieldErrorMap', () => {
  it('40001 字段校验错误转 map，同名字段保留第一个', () => {
    const err = new ApiError(40001, '校验失败', {
      fieldErrors: [
        { field: 'name', message: '第一条' },
        { field: 'name', message: '第二条' },
        { field: 'phone', message: '手机号非法' },
      ],
    })
    expect(toFieldErrorMap(err)).toEqual({ name: '第一条', phone: '手机号非法' })
  })

  it('非 ApiError / 非字段校验 / 非 40001 返回 null', () => {
    expect(toFieldErrorMap(new Error('plain'))).toBeNull()
    expect(toFieldErrorMap(null)).toBeNull()
    expect(toFieldErrorMap('boom')).toBeNull()
    expect(toFieldErrorMap(new ApiError(40002, '业务错误', null))).toBeNull()
    expect(
      toFieldErrorMap(new ApiError(40001, '无字段错误', { fieldErrors: [] })),
    ).toBeNull()
  })
})
