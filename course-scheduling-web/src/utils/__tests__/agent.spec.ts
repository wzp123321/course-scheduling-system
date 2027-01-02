import { describe, expect, it } from 'vitest'
import {
  AGENT_CONTEXT_KEYS,
  agentErrorCopy,
  agentErrorPolicy,
  agentTimeMs,
  dateQuery,
  monthQuery,
  newClientRequestId,
  normalizePageContext,
  positiveIdQuery,
  stripGuideQuery,
  validatedGuideLink,
} from '@/utils/agent'
import type { AgentGuideLinkVO } from '@/types/agent'

const guide = (overrides: Partial<AgentGuideLinkVO> = {}): AgentGuideLinkVO => {
  return {
    targetArea: 'admin',
    intent: 'STUDENT_PAUSE',
    route: '/admin/students',
    query: { intent: 'pause', studentId: '18' },
    objectType: 'STUDENT',
    objectId: 18,
    label: '去处理',
    ...overrides,
  }
};

describe('页面上下文白名单 normalizePageContext', () => {
  it('只保留九个白名单键并丢弃敏感/未知字段', () => {
    const out = normalizePageContext({
      routeName: 'admin-lessons',
      month: '2027-02',
      date: '2027-02-06',
      subjectId: 1,
      studentId: '18',
      lessonId: 99,
      billId: 7,
      refundId: 8,
      refundPendingId: 9,
      teacherId: 1,
      token: 'secret',
      keyword: '张',
      area: 'admin',
      rawQuery: 'intent=x',
    })
    expect(Object.keys(out).sort()).toEqual([...AGENT_CONTEXT_KEYS].sort())
    expect(out.studentId).toBe(18)
    expect(JSON.stringify(out)).not.toContain('secret')
    expect(JSON.stringify(out)).not.toContain('张')
  })

  it('拒绝数组、非正 ID、非法月份/日期、未知 routeName 与原型污染字段', () => {
    const out = normalizePageContext({
      routeName: 'students',
      month: '2027-13',
      date: '2027-02-30',
      subjectId: 0,
      studentId: -1,
      lessonId: 1.5,
      billId: '1e3',
      refundId: [3],
      refundPendingId: Number.MAX_SAFE_INTEGER + 1,
      __proto__: { studentId: 5 },
    })
    expect(out).toEqual({})
  })

  it('单值查询辅助函数严格校验', () => {
    expect(positiveIdQuery('18')).toBe(18)
    expect(positiveIdQuery('018')).toBeNull()
    expect(positiveIdQuery(18)).toBe(18)
    expect(positiveIdQuery(['18'])).toBeNull()
    expect(positiveIdQuery('18.0')).toBeNull()
    expect(monthQuery('2027-02')).toBe('2027-02')
    expect(monthQuery('2027-2')).toBeNull()
    expect(monthQuery('2027-13')).toBeNull()
    expect(dateQuery('2028-02-29')).toBe('2028-02-29')
    expect(dateQuery('2027-02-29')).toBeNull()
    expect(dateQuery('2027-2-3')).toBeNull()
  })
})

describe('引导链接 validatedGuideLink', () => {
  it('合法链接返回只含已校验 query 的站内目标', () => {
    expect(validatedGuideLink(guide())).toEqual({
      path: '/admin/students',
      query: { intent: 'pause', studentId: '18' },
    })
    const daily = validatedGuideLink(
      guide({
        targetArea: 'workbench',
        intent: 'LESSON_DAILY',
        route: '/workbench',
        query: { intent: 'daily', lessonId: '7', date: '2027-02-06' },
        objectType: 'LESSON',
        objectId: 7,
      }),
    )
    expect(daily).toEqual({ path: '/workbench', query: { intent: 'daily', lessonId: '7', date: '2027-02-06' } })
  })

  it.each([
    ['未知 intent', guide({ intent: 'HACK' as never })],
    ['错误 targetArea', guide({ targetArea: 'workbench' })],
    ['错误 route', guide({ route: '/admin/students/extra' })],
    ['绝对外链', guide({ route: 'https://evil.example/x' })],
    ['协议伪装的 query 值', guide({ query: { intent: 'pause', studentId: 'javascript:alert(1)' } })],
    ['query 含路径斜杠', guide({ query: { intent: 'pause', studentId: '1/../2' } })],
    ['缺失必带 ID', guide({ query: { intent: 'pause' } })],
    ['ID 不是正整数', guide({ query: { intent: 'pause', studentId: '0' } })],
    ['固定 intent 不符', guide({ query: { intent: 'edit', studentId: '18' } })],
    ['多余 query 键', guide({ query: { intent: 'pause', studentId: '18', month: '2027-02' } })],
    ['数组 query 值', guide({ query: { intent: 'pause', studentId: ['18', '19'] as unknown as string } })],
    ['非法月份', guide({ intent: 'SCHEDULE_EDIT', route: '/admin/schedule', query: { intent: 'schedule', month: '2027-13' } })],
    ['非法日期', guide({ targetArea: 'workbench', intent: 'LESSON_DAILY', route: '/workbench', query: { intent: 'daily', lessonId: '7', date: '2027-02-30' } })],
  ])('拒绝：%s', (_name, link) => {
    expect(validatedGuideLink(link)).toBeNull()
  })

  it('允许合法可选项且必须带固定 intent', () => {
    expect(
      validatedGuideLink(
        guide({
          intent: 'BILLING',
          route: '/admin/bills',
          query: { intent: 'list', month: '2027-02', studentId: '5', billId: '3' },
        }),
      ),
    ).toEqual({ path: '/admin/bills', query: { intent: 'list', month: '2027-02', studentId: '5', billId: '3' } })
    expect(validatedGuideLink(guide({ intent: 'BILLING', route: '/admin/bills', query: { month: '2027-02' } }))).toBeNull()
  })
})

describe('错误文案与时间', () => {
  it('数字码/枚举名映射到固定文案，服务端 message 优先', () => {
    expect(agentErrorCopy(42408)).toContain('重试同一动作')
    expect(agentErrorCopy('AGENT_ACTION_STALE')).toContain('未写入')
    expect(agentErrorPolicy(42405).action).toBe('reprompt')
    expect(agentErrorPolicy(42408)).toMatchObject({ action: 'retryable' })
    expect(agentErrorPolicy(42401).action).toBe('disabled')
    expect(agentErrorCopy(42207)).toContain('未写入')
    expect(agentErrorCopy(40902)).toContain('未写入')
    expect(agentErrorCopy(42207, '服务端说明')).toBe('服务端说明')
    expect(agentErrorCopy(49999)).toContain('操作未确认')
  })

  it('agentTimeMs 按东八区解析接口时间；非法返回 NaN', () => {
    expect(agentTimeMs('2027-02-06 09:00:00')).toBe(Date.UTC(2027, 1, 6, 1, 0, 0))
    expect(agentTimeMs('2027-02-06T09:00:00')).toBe(Date.UTC(2027, 1, 6, 1, 0, 0))
    expect(Number.isNaN(agentTimeMs('not-a-time'))).toBe(true)
    expect(Number.isNaN(agentTimeMs(null))).toBe(true)
  })

  it('newClientRequestId 每次都不同且长度 1–64', () => {
    const a = newClientRequestId()
    const b = newClientRequestId()
    expect(a).not.toBe(b)
    expect(a.length).toBeGreaterThan(0)
    expect(a.length).toBeLessThanOrEqual(64)
  })

  it('stripGuideQuery 只去掉已消费的引导键并保留无关字符串参数', () => {
    expect(
      stripGuideQuery({ intent: 'pause', studentId: '18', tab: 'info', arr: ['x'] }, ['intent', 'studentId']),
    ).toEqual({ tab: 'info' })
  })
})
