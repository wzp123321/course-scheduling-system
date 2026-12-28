import { describe, expect, it } from 'vitest'
import {
  STUDENT_ACTION_CONFIG,
  STUDENT_PRICE_MAX_CENTS,
  STUDENT_PRICE_MAX_YUAN,
  STUDENT_PRICE_MIN_CENTS,
  STUDENT_PRICE_MIN_YUAN,
  isStudentAction,
  priceInputError,
  statusActions,
  studentMenuItems,
} from '../studentActions'

describe('students/studentActions 学生状态操作与菜单', () => {
  it('statusActions：按契约 §5.6 合法前置状态给出可用操作', () => {
    expect(statusActions('ACTIVE')).toEqual(['pause', 'close', 'withdraw'])
    expect(statusActions('PAUSED')).toEqual(['resume', 'withdraw'])
    expect(statusActions('WITHDRAWN')).toEqual(['reopen'])
    expect(statusActions('CLOSED')).toEqual([])
    expect(statusActions('UNKNOWN')).toEqual([])
  })

  it('isStudentAction：识别五类状态动作', () => {
    for (const action of ['close', 'pause', 'resume', 'withdraw', 'reopen']) {
      expect(isStudentAction(action)).toBe(true)
    }
    expect(isStudentAction('price')).toBe(false)
    expect(isStudentAction(null)).toBe(false)
    expect(isStudentAction(1)).toBe(false)
    expect(isStudentAction('toString')).toBe(false)
  })

  it('studentMenuItems：有收费标准时恒有「修改单价」，结课无状态项', () => {
    const prices = [{ subjectId: 1, subjectName: '语文', unitPrice: 20000 }]
    expect(studentMenuItems({ status: 'ACTIVE', prices }).map((item) => item.key)).toEqual([
      'price',
      'pause',
      'close',
      'withdraw',
      'delete',
    ])
    expect(studentMenuItems({ status: 'PAUSED', prices }).map((item) => item.label)).toEqual([
      '修改单价',
      '恢复',
      '退课',
      '删除',
    ])
    expect(studentMenuItems({ status: 'WITHDRAWN', prices }).map((item) => item.key)).toEqual([
      'price',
      'reopen',
      'delete',
    ])
    expect(studentMenuItems({ status: 'CLOSED', prices }).map((item) => item.key)).toEqual(['price', 'delete'])
    expect(studentMenuItems({ status: 'ACTIVE', prices: [] }).map((item) => item.key)).toEqual([
      'pause',
      'close',
      'withdraw',
      'delete',
    ])
    expect(studentMenuItems({ status: 'CLOSED', prices: [] }).map((item) => item.key)).toEqual(['delete'])
  })

  it('STUDENT_ACTION_CONFIG：退课为危险操作，五类文案完整', () => {
    expect(STUDENT_ACTION_CONFIG.withdraw.danger).toBe(true)
    expect(STUDENT_ACTION_CONFIG.close.danger).toBe(false)
    expect(STUDENT_ACTION_CONFIG.pause.danger).toBe(false)
    expect(STUDENT_ACTION_CONFIG.resume.danger).toBe(false)
    expect(STUDENT_ACTION_CONFIG.reopen.danger).toBe(false)
    expect(STUDENT_ACTION_CONFIG.withdraw.title).toBe('学生 · 退课')
    expect(STUDENT_ACTION_CONFIG.withdraw.okText).toBe('确认退课')
    for (const action of ['close', 'pause', 'resume', 'withdraw', 'reopen'] as const) {
      const cfg = STUDENT_ACTION_CONFIG[action]
      expect(cfg.hint('张伟')).toContain('张伟')
      expect(cfg.successText('张伟')).toContain('张伟')
    }
  })

  it('priceInputError：单价 0.01–99999 元/节（1–9999900 分）', () => {
    expect(STUDENT_PRICE_MIN_YUAN).toBe(0.01)
    expect(STUDENT_PRICE_MAX_YUAN).toBe(99999)
    expect(STUDENT_PRICE_MIN_CENTS).toBe(1)
    expect(STUDENT_PRICE_MAX_CENTS).toBe(9999900)
    expect(priceInputError(null)).toBe('请填写单价')
    expect(priceInputError(undefined)).toBe('请填写单价')
    expect(priceInputError(Number.NaN)).toBe('请填写单价')
    expect(priceInputError(0)).toBe('单价范围 0.01–99999 元/节')
    expect(priceInputError(0.01)).toBe('')
    expect(priceInputError(200)).toBe('')
    expect(priceInputError(99999)).toBe('')
    expect(priceInputError(100000)).toBe('单价范围 0.01–99999 元/节')
    expect(priceInputError(0.001)).toBe('单价范围 0.01–99999 元/节')
  })
})
