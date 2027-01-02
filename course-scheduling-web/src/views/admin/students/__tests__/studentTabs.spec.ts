import { beforeEach, describe, expect, it, vi } from 'vitest'
import { listLessons } from '@/api/lesson'
import { listBills, listRefunds } from '@/api/billing'
import { listStudentBills, listStudentLessons, listStudentRefunds } from '@/components/student/studentTabs'

vi.mock('@/api/lesson', () => ({ listLessons: vi.fn() }))
vi.mock('@/api/billing', () => ({ listBills: vi.fn(), listRefunds: vi.fn() }))
vi.mock('@/api/request', () => ({ request: { get: vi.fn() }, cleanParams: vi.fn((v: unknown) => v) }))

describe('students/studentTabs 学生详情抽屉列表数据', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('课次/收费单/退费单分别复用 api/lesson.ts 与 api/billing.ts 的具名函数', async () => {
    const listLessonsMock = vi.mocked(listLessons)
    const listBillsMock = vi.mocked(listBills)
    const listRefundsMock = vi.mocked(listRefunds)
    listLessonsMock.mockResolvedValue({ list: [], total: 0, page: 2, size: 10 })
    listBillsMock.mockResolvedValue({ list: [], total: 0, page: 2, size: 10 })
    listRefundsMock.mockResolvedValue({ list: [], total: 0, page: 2, size: 10 })

    const params = { studentId: 7, page: 2, size: 10 }
    await listStudentLessons(params)
    await listStudentBills(params)
    await listStudentRefunds(params)

    expect(listLessonsMock).toHaveBeenCalledWith({ studentId: 7, includeDead: true, page: 2, size: 10 })
    expect(listBillsMock).toHaveBeenCalledWith({ studentId: 7, page: 2, size: 10 })
    expect(listRefundsMock).toHaveBeenCalledWith({ studentId: 7, page: 2, size: 10 })
  })
})
