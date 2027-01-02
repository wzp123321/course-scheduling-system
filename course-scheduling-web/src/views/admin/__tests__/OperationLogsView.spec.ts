import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'

const oplogApi = vi.hoisted(() => ({ listGlobalOperationLogs: vi.fn() }))
vi.mock('@/api/oplog', () => oplogApi)

const metaApi = vi.hoisted(() => ({ getEnums: vi.fn() }))
vi.mock('@/api/meta', () => metaApi)

import OperationLogsView from '../OperationLogsView.vue'
import type { OperationLogVO } from '@/types/common'

const makeLog = (overrides: Partial<OperationLogVO> = {}): OperationLogVO => {
  return {
    id: 1,
    studentId: 9,
    studentName: '学生甲',
    objectType: 'BILL',
    objectTypeLabel: '收费单',
    objectId: 201,
    action: 'BILL_MARK_PAID',
    actionLabel: '标记已收',
    fromStatus: 'UNPAID',
    fromStatusLabel: '未收',
    toStatus: 'PAID',
    toStatusLabel: '已收',
    remark: '收款备注',
    extra: { paidDate: '2026-12-02' },
    attachments: [{ id: 11, url: '/uploads/2026/12/a.png' }],
    actorId: 1,
    actorName: '王老师',
    sourceClient: 'web-admin',
    sourceClientLabel: 'Web 管理后台',
    traceId: null,
    createdAt: '2026-12-02 10:00:00',
    ...overrides,
  }
};

const mountView = () => {
  return mount(OperationLogsView, {
    global: {
      plugins: [createPinia(), ElementPlus],
      stubs: {
        StudentSelect: true,
        StudentDetailDrawer: true,
        LessonDetailDrawer: true,
        BillDetailDialog: true,
        RefundDetailDialog: true,
      },
    },
  })
};

describe('views/admin/OperationLogsView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    metaApi.getEnums.mockResolvedValue({
      objectType: [{ code: 'BILL', label: '收费单' }, { code: 'LESSON', label: '课次' }],
      operationAction: [
        { code: 'BILL_MARK_PAID', label: '标记已收', objectType: 'BILL' },
        { code: 'LESSON_CREATE', label: '新增排课', objectType: 'LESSON' },
      ],
      sourceClient: [{ code: 'web-admin', label: 'Web 管理后台' }],
    })
    oplogApi.listGlobalOperationLogs.mockResolvedValue({
      list: [makeLog()],
      total: 1,
      page: 1,
      size: 20,
    })
  })

  it('初始加载展示学生、动作、摘要与图片', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(oplogApi.listGlobalOperationLogs).toHaveBeenCalledWith({ page: 1, size: 20 })
    const text = wrapper.text()
    expect(text).toContain('学生甲')
    expect(text).toContain('标记已收')
    expect(text).toContain('收款日期：2026-12-02')
    expect(text).toContain('收款备注')
    expect(text).toContain('王老师')
    expect(wrapper.find('img').exists()).toBe(true)
  })

  it('查询失败只清空列表与总数，沿用表格空态，不再叠加错误横幅', async () => {
    oplogApi.listGlobalOperationLogs.mockRejectedValue(new Error('network'))
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.text()).not.toContain('操作记录加载失败')
    expect(wrapper.text()).not.toContain('请检查网络后点击「查询」重试')
    expect(wrapper.text()).not.toContain('加载失败')
    expect(wrapper.text()).toContain('暂无操作记录')
    expect(wrapper.findComponent({ name: 'ElAlert' }).exists()).toBe(false)
    expect(wrapper.findComponent({ name: 'ElPagination' }).props('total')).toBe(0)
  })

  it('请求序号防竞态：只采纳最后一次响应', async () => {
    let resolveFirst!: (val: unknown) => void
    const slow = new Promise((resolve) => {
      resolveFirst = resolve
    })
    oplogApi.listGlobalOperationLogs
      .mockReturnValueOnce(slow)
      .mockResolvedValueOnce({ list: [makeLog({ id: 2, studentName: '学生乙' })], total: 1, page: 1, size: 20 })

    const wrapper = mountView()
    await flushPromises()
    const buttons = wrapper.findAll('button').filter((b) => b.text() === '查询')
    await buttons[0].trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('学生乙')
    expect(wrapper.text()).not.toContain('学生甲')

    resolveFirst({ list: [makeLog({ studentName: '旧响应' })], total: 9, page: 1, size: 20 })
    await flushPromises()
    expect(wrapper.text()).not.toContain('旧响应')
    expect(wrapper.text()).toContain('学生乙')
  })

  it('筛选条件变化重置分页为第 1 页', async () => {
    oplogApi.listGlobalOperationLogs.mockResolvedValue({
      list: [makeLog()],
      total: 40,
      page: 1,
      size: 20,
    })
    const wrapper = mountView()
    await flushPromises()
    const pagerButtons = wrapper.findAll('.el-pager li')
    expect(pagerButtons.length).toBeGreaterThanOrEqual(2)
    await pagerButtons[1].trigger('click')
    await flushPromises()
    expect(oplogApi.listGlobalOperationLogs).toHaveBeenLastCalledWith({ page: 2, size: 20 })

    const queryButtons = wrapper.findAll('button').filter((b) => b.text() === '查询')
    await queryButtons[0].trigger('click')
    await flushPromises()
    expect(oplogApi.listGlobalOperationLogs).toHaveBeenLastCalledWith({ page: 1, size: 20 })
  })

  it('点击学生姓名与对象标识打开对应详情', async () => {
    const wrapper = mountView()
    await flushPromises()
    const links = wrapper.findAll('button.link-btn')
    const studentLink = links.find((b) => b.text() === '学生甲')
    const objectLink = links.find((b) => b.text() === '收费单 #201')
    expect(studentLink).toBeDefined()
    expect(objectLink).toBeDefined()
    await studentLink!.trigger('click')
    await objectLink!.trigger('click')
    await flushPromises()
    expect(wrapper.findComponent({ name: 'StudentDetailDrawer' }).props('studentId')).toBe(9)
    expect(wrapper.findComponent({ name: 'BillDetailDialog' }).props('billId')).toBe(201)
  })
})
