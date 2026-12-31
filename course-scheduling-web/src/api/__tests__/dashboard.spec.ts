import { beforeEach, describe, expect, it, vi } from 'vitest'

const request = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  delete: vi.fn(),
  upload: vi.fn(),
}))

vi.mock('@/api/request', () => ({ request, default: request }))

import { getDashboardStats, getDashboardTrend } from '../dashboard'

beforeEach(() => {
  request.post.mockReset()
})

describe('api/dashboard', () => {
  it('getDashboardStats 用 POST /dashboard/stats，month 走 query 参数', () => {
    getDashboardStats('2027-02')
    expect(request.post).toHaveBeenCalledWith('/dashboard/stats', undefined, { params: { month: '2027-02' } })
  })

  it('getDashboardTrend 用 POST /dashboard/trend，endMonth 放 JSON body', () => {
    getDashboardTrend('2026-07')
    expect(request.post).toHaveBeenCalledTimes(1)
    expect(request.post).toHaveBeenCalledWith('/dashboard/trend', { endMonth: '2026-07' })
  })
})
