import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { ElMessage } from 'element-plus'

const billingApi = vi.hoisted(() => ({
  getBill: vi.fn(),
  markBillPaid: vi.fn(),
  listBills: vi.fn(),
  revokeBillPaid: vi.fn(),
}))
vi.mock('@/api/billing', () => billingApi)

const exportApi = vi.hoisted(() => ({ exportBills: vi.fn(() => Promise.resolve(1)) }))
vi.mock('@/views/admin/exports/adminExport', () => exportApi)

const enumsStore = vi.hoisted(() => ({
  options: vi.fn(() => [
    { value: 'UNPAID', label: '未收' },
    { value: 'PAID', label: '已收' },
  ]),
  ensureLoaded: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/enums', () => ({ useEnumsStore: () => enumsStore }))

const agentContext = vi.hoisted(() => ({ setPageContext: vi.fn(), clearPageContext: vi.fn() }))
vi.mock('@/stores/agentContext', () => ({ useAgentContextStore: () => agentContext }))

const router = vi.hoisted(() => ({ replace: vi.fn() }))
const route = vi.hoisted(() => ({ query: {} as Record<string, unknown>, path: '/admin/bills', fullPath: '/admin/bills' }))
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => router }))

import { ElButtonStub, ElDatePickerStub } from '@/components/__tests__/epFormStubs'
import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import BillsView from '../BillsView.vue'
import { currentMonth, todayStr } from '@/utils/date'
import type { BillListItemVO } from '@/types/billing'

const OpConfirmStub = defineComponent({
  name: 'OpConfirmDialog',
  props: {
    modelValue: Boolean,
    title: String,
    hint: String,
    okText: String,
    loading: Boolean,
    requireRemark: Boolean,
    danger: Boolean,
  },
  emits: ['update:modelValue', 'confirm'],
  setup(_, { slots }) {
    return () => h('div', { class: 'op-confirm-stub' }, slots.default?.())
  },
})

const makeBill = (overrides: Partial<BillListItemVO> = {}): BillListItemVO => {
  return {
    id: 201,
    month: '2026-12',
    studentId: 9,
    studentName: '小明',
    totalAmount: 8000,
    status: 'UNPAID',
    statusLabel: '未收',
    paidDate: null,
    remark: '',
    items: [
      {
        id: 1,
        subjectId: 1,
        subjectName: '语文',
        itemType: 'NORMAL',
        itemTypeLabel: '正常',
        sourceMonth: '2026-12',
        lessonCount: 1,
        unitPrice: 8000,
        subtotal: 8000,
      },
    ],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2026-12-01 10:00:00',
    updatedAt: '2026-12-01 10:00:00',
    ...overrides,
  }
};

const mountView = () => {
  return mount(BillsView, {
    global: {
      components: {
        ElTable: ElTableStub,
        ElTableColumn: ElTableColumnStub,
        ElButton: ElButtonStub,
        ElDatePicker: ElDatePickerStub,
        OpConfirmDialog: OpConfirmStub,
        StudentSelect: defineComponent({ name: 'StudentSelect', setup: () => () => h('div') }),
        StatusTag: defineComponent({
          name: 'StatusTag',
          props: { label: String },
          setup: (props) => () => h('span', { class: 'status-tag-stub' }, props.label),
        }),
        BillDetailBlock: defineComponent({ name: 'BillDetailBlock', props: ['bill'], setup: () => () => h('div') }),
        BillDetailDialog: defineComponent({
          name: 'BillDetailDialog',
          props: { modelValue: Boolean, billId: Number },
          setup: () => () => h('div'),
        }),
      },
    },
  })
};

const opDialog = (wrapper: ReturnType<typeof mountView>, title: string) => {
  return wrapper.findAllComponents(OpConfirmStub).find((c) => c.props('title') === title)!
};

const successSpy = vi.spyOn(ElMessage, 'success')
const warningSpy = vi.spyOn(ElMessage, 'warning')

beforeEach(() => {
  vi.clearAllMocks()
  route.query = {}
  billingApi.listBills.mockResolvedValue({ list: [makeBill()], total: 1, page: 1, size: 20 })
  billingApi.markBillPaid.mockResolvedValue(undefined)
  billingApi.revokeBillPaid.mockResolvedValue(undefined)
})

describe('views/admin/BillsView', () => {
  it('挂载加载当月第 1 页收费单并渲染行与状态', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(enumsStore.ensureLoaded).toHaveBeenCalled()
    expect(billingApi.listBills).toHaveBeenCalledWith({ month: currentMonth(), page: 1, size: 20 })
    const row = wrapper.find('.el-table__row')
    expect(row.text()).toContain('#201')
    expect(row.text()).toContain('小明')
    expect(row.text()).toContain('¥80')
    expect(row.text()).toContain('未收')
  })

  it('未收单点击「标记已收」后确认：提交收款日期与备注并刷新列表', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '标记已收')!.trigger('click')
    const paid = opDialog(wrapper, '标记已收')
    expect(paid.props('modelValue')).toBe(true)

    paid.vm.$emit('confirm', { remark: '当日现金', attachments: [], attachmentIds: [] })
    await flushPromises()
    expect(billingApi.markBillPaid).toHaveBeenCalledWith(201, {
      paidDate: todayStr(),
      remark: '当日现金',
      attachmentIds: [],
    })
    expect(successSpy).toHaveBeenCalledWith('已标记已收：小明 ¥80')
    expect(billingApi.listBills).toHaveBeenCalledTimes(2)
  })

  it('已收单点击「撤销收款」后确认：提交备注并刷新列表', async () => {
    billingApi.listBills.mockResolvedValue({
      list: [makeBill({ id: 202, status: 'PAID', statusLabel: '已收', paidDate: '2026-12-05' })],
      total: 1,
      page: 1,
      size: 20,
    })
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '撤销收款')!.trigger('click')
    const revoke = opDialog(wrapper, '撤销收款')
    expect(revoke.props('requireRemark')).toBe(true)

    revoke.vm.$emit('confirm', { remark: '重复记账', attachments: [], attachmentIds: [7] })
    await flushPromises()
    expect(billingApi.revokeBillPaid).toHaveBeenCalledWith(202, { remark: '重复记账', attachmentIds: [7] })
    expect(successSpy).toHaveBeenCalledWith('已撤销收款，改回未收')
    expect(billingApi.listBills).toHaveBeenCalledTimes(2)
  })

  it('42205（状态已变更）时关闭弹窗并刷新列表', async () => {
    billingApi.markBillPaid.mockRejectedValue(new Error('40901'))
    const { ApiError } = await import('@/api/error')
    billingApi.markBillPaid.mockRejectedValue(new ApiError(42205, '收费单状态已变更'))
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '标记已收')!.trigger('click')
    const paid = opDialog(wrapper, '标记已收')
    paid.vm.$emit('confirm', { remark: '', attachments: [], attachmentIds: [] })
    await flushPromises()
    expect(wrapper.findAllComponents(OpConfirmStub).find((c) => c.props('title') === '标记已收')!.props('modelValue')).toBe(false)
    expect(billingApi.listBills).toHaveBeenCalledTimes(2)
  })

  it('「详情」打开账单详情弹窗并传入账单 ID', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '详情')!.trigger('click')
    const dialog = wrapper.findComponent({ name: 'BillDetailDialog' })
    expect(dialog.props('billId')).toBe(201)
    expect(dialog.props('modelValue')).toBe(true)
  })

  it('「重置」后重新拉取列表；导出调用导出接口并提示数量', async () => {
    const wrapper = mountView()
    await flushPromises()
    billingApi.listBills.mockClear()
    await wrapper.findAll('button').find((b) => b.text() === '重置')!.trigger('click')
    await flushPromises()
    expect(billingApi.listBills).toHaveBeenCalledWith({ month: currentMonth(), page: 1, size: 20 })

    await wrapper.findAll('button').find((b) => b.text() === '导出')!.trigger('click')
    await flushPromises()
    expect(exportApi.exportBills).toHaveBeenCalled()
    expect(successSpy).toHaveBeenCalledWith('已导出 1 条收费单')
  })

  it('收款日期为空时提示选择日期，不调用标记已收', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '标记已收')!.trigger('click')
    const paid = opDialog(wrapper, '标记已收')
    // 通过弹窗插槽里的 el-date-picker 清空收款日期（第 1 个是筛选月份，第 2 个是收款日期）
    const picker = wrapper.findAllComponents(ElDatePickerStub)[1]
    expect(picker).toBeDefined()
    picker.vm.$emit('update:modelValue', '')
    await flushPromises()
    paid.vm.$emit('confirm', { remark: '', attachments: [], attachmentIds: [] })
    await flushPromises()
    expect(warningSpy).toHaveBeenCalledWith('请选择收款日期')
    expect(billingApi.markBillPaid).not.toHaveBeenCalled()
  })
})
