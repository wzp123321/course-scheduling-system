import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { ElMessage } from 'element-plus'

const billingApi = vi.hoisted(() => ({
  getRefund: vi.fn(),
  listRefundPendings: vi.fn(),
  listRefunds: vi.fn(),
  markRefundRefunded: vi.fn(),
  transferRefundPending: vi.fn(),
}))
vi.mock('@/api/billing', () => billingApi)

const exportApi = vi.hoisted(() => ({
  exportRefundPendings: vi.fn(() => Promise.resolve(1)),
  exportRefunds: vi.fn(() => Promise.resolve(2)),
}))
vi.mock('@/views/admin/exports/adminExport', () => exportApi)

const enumsStore = vi.hoisted(() => ({
  options: vi.fn(() => [
    { value: 'PENDING', label: '待转账' },
    { value: 'DONE', label: '已转账' },
  ]),
  ensureLoaded: vi.fn(() => Promise.resolve()),
}))
vi.mock('@/stores/enums', () => ({ useEnumsStore: () => enumsStore }))

const agentContext = vi.hoisted(() => ({ setPageContext: vi.fn(), clearPageContext: vi.fn() }))
vi.mock('@/stores/agentContext', () => ({ useAgentContextStore: () => agentContext }))

const router = vi.hoisted(() => ({ replace: vi.fn() }))
const route = vi.hoisted(() => ({ query: {} as Record<string, unknown>, path: '/admin/refunds', fullPath: '/admin/refunds' }))
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => router }))

import { ElButtonStub, ElDatePickerStub } from '@/components/__tests__/epFormStubs'
import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import RefundsView from '../RefundsView.vue'
import { todayStr } from '@/utils/date'
import type { RefundListItemVO, RefundPendingVO } from '@/types/billing'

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

const makePending = (overrides: Partial<RefundPendingVO> = {}): RefundPendingVO => {
  return {
    id: 21,
    studentId: 9,
    studentName: '小明',
    sourceLessonId: 5,
    sourceMonth: '2026-12',
    sourceLessonDate: '2026-12-18',
    subjectId: 1,
    subjectName: '语文',
    shortMinutes: 30,
    plannedMinutes: 120,
    amount: 2500,
    status: 'PENDING',
    statusLabel: '待转账',
    processedAt: null,
    remark: '',
    createdAt: '2026-12-19 10:00:00',
    ...overrides,
  }
};

const makeRefund = (overrides: Partial<RefundListItemVO> = {}): RefundListItemVO => {
  return {
    id: 31,
    studentId: 9,
    studentName: '小明',
    billId: 201,
    billMonth: '2026-12',
    totalAmount: 32000,
    status: 'PENDING_REFUND',
    statusLabel: '待退',
    refundDate: null,
    remark: '',
    items: [{ id: 1, subjectId: 1, subjectName: '语文', lessonCount: 2, unitPrice: 8000, subtotal: 16000 }],
    createdAt: '2026-12-20 10:00:00',
    updatedAt: '2026-12-20 10:00:00',
    ...overrides,
  }
};

const mountView = () => {
  return mount(RefundsView, {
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
        RefundDetailDialog: defineComponent({
          name: 'RefundDetailDialog',
          props: { modelValue: Boolean, refundId: Number },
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

beforeEach(() => {
  vi.clearAllMocks()
  route.query = {}
  billingApi.listRefundPendings.mockResolvedValue({ list: [makePending()], total: 1, page: 1, size: 20 })
  billingApi.listRefunds.mockResolvedValue({ list: [makeRefund()], total: 1, page: 1, size: 20 })
  billingApi.transferRefundPending.mockResolvedValue(undefined)
  billingApi.markRefundRefunded.mockResolvedValue(undefined)
})

describe('views/admin/RefundsView', () => {
  it('挂载时分别加载未挂账退款与退费单两个面板', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(billingApi.listRefundPendings).toHaveBeenCalledWith({ page: 1, size: 20 })
    expect(billingApi.listRefunds).toHaveBeenCalledWith({ page: 1, size: 20 })

    const rows = wrapper.findAll('.el-table__row')
    expect(rows[0].text()).toContain('小明')
    expect(rows[0].text()).toContain('语文')
    expect(rows[0].text()).toContain('¥25')
    expect(rows[0].text()).toContain('待转账')
    const refundRowText = rows[rows.length - 1].text()
    expect(refundRowText).toContain('2026年12月')
    expect(refundRowText).toContain('语文 2 节 × ¥80')
    expect(refundRowText).toContain('¥320')
  })

  it('未挂账退款点击「已转账」确认后仅刷新未挂账面板', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '已转账')!.trigger('click')
    const dialog = opDialog(wrapper, '确认已转账')
    expect(dialog.props('modelValue')).toBe(true)

    dialog.vm.$emit('confirm', { remark: '已微信转账', attachments: [], attachmentIds: [] })
    await flushPromises()
    expect(billingApi.transferRefundPending).toHaveBeenCalledWith(21, { remark: '已微信转账', attachmentIds: [] })
    expect(successSpy).toHaveBeenCalledWith('已标记转账：小明 ¥25')
    expect(billingApi.listRefundPendings).toHaveBeenCalledTimes(2)
    expect(billingApi.listRefunds).toHaveBeenCalledTimes(1)
  })

  it('退费单点击「标记已退」确认：提交到账日期与备注，只刷新退费单面板', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '标记已退')!.trigger('click')
    const dialog = opDialog(wrapper, '标记已退')
    expect(dialog.props('modelValue')).toBe(true)

    dialog.vm.$emit('confirm', { remark: '银行转账', attachments: [], attachmentIds: [3] })
    await flushPromises()
    expect(billingApi.markRefundRefunded).toHaveBeenCalledWith(31, {
      refundDate: todayStr(),
      remark: '银行转账',
      attachmentIds: [3],
    })
    expect(successSpy).toHaveBeenCalledWith('已标记已退：小明 ¥320')
    expect(billingApi.listRefunds).toHaveBeenCalledTimes(2)
    expect(billingApi.listRefundPendings).toHaveBeenCalledTimes(1)
  })

  it('到账日期为空时提示选择日期，不调用标记已退', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '标记已退')!.trigger('click')
    const dialog = opDialog(wrapper, '标记已退')
    dialog.vm.$emit('confirm', { remark: '', attachments: [], attachmentIds: [] })
    await flushPromises()
    expect(billingApi.markRefundRefunded).toHaveBeenCalledTimes(1)

    billingApi.markRefundRefunded.mockClear()
    // 清空到账日期（唯一 date-picker 在「标记已退」插槽内）
    const picker = wrapper.findComponent(ElDatePickerStub)
    picker.vm.$emit('update:modelValue', '')
    await flushPromises()
    wrapper.findAllComponents(OpConfirmStub).find((c) => c.props('title') === '标记已退')!.vm.$emit('confirm', {
      remark: '',
      attachments: [],
      attachmentIds: [],
    })
    await flushPromises()
    expect(billingApi.markRefundRefunded).not.toHaveBeenCalled()
  })

  it('「详情」打开退费单详情弹窗并传入退费单 ID', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '详情')!.trigger('click')
    const dialog = wrapper.findComponent({ name: 'RefundDetailDialog' })
    expect(dialog.props('refundId')).toBe(31)
    expect(dialog.props('modelValue')).toBe(true)
  })

  it('未挂账面板导出调用对应导出方法并提示条数', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').filter((b) => b.text() === '导出')[0].trigger('click')
    await flushPromises()
    expect(exportApi.exportRefundPendings).toHaveBeenCalled()
    expect(successSpy).toHaveBeenCalledWith('已导出 1 条未挂账退款')
  })
})
