import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as lessonApi from '@/api/lesson'
import * as billingApi from '@/api/billing'
import { listStudentBills, listStudentLessons, listStudentRefunds } from '../studentTabs'

vi.mock('@/api/lesson', () => ({ listLessons: vi.fn() }))
vi.mock('@/api/billing', () => ({ listBills: vi.fn(), listRefunds: vi.fn() }))
vi.mock('@/api/request', () => ({ request: { get: vi.fn() }, cleanParams: vi.fn((v: unknown) => v) }))

describe('students/studentTabs 学生详情抽屉列表数据', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('课次/收费单/退费单分别复用 api/lesson.ts 与 api/billing.ts 的具名函数', async () => {
    const listLessons = vi.mocked(lessonApi.listLessons)
    const listBills = vi.mocked(billingApi.listBills)
    const listRefunds = vi.mocked(billingApi.listRefunds)
    listLessons.mockResolvedValue({ list: [], total: 0, page: 2, size: 10 })
    listBills.mockResolvedValue({ list: [], total: 0, page: 2, size: 10 })
    listRefunds.mockResolvedValue({ list: [], total: 0, page: 2, size: 10 })

    const params = { studentId: 7, page: 2, size: 10 }
    await listStudentLessons(params)
    await listStudentBills(params)
    await listStudentRefunds(params)

    expect(listLessons).toHaveBeenCalledWith({ studentId: 7, includeDead: true, page: 2, size: 10 })
    expect(listBills).toHaveBeenCalledWith({ studentId: 7, page: 2, size: 10 })
    expect(listRefunds).toHaveBeenCalledWith({ studentId: 7, page: 2, size: 10 })
  })
})
