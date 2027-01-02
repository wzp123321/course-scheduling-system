import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

const mocks = vi.hoisted(() => ({
  subjects: { all: [] as Array<Record<string, unknown>>, loadAll: vi.fn() },
  agent: { setPageContext: vi.fn(), clearPageContext: vi.fn() },
}))
vi.mock('@/stores/subjects', () => ({ useSubjectsStore: () => mocks.subjects }))
vi.mock('@/stores/agentContext', () => ({ useAgentContextStore: () => mocks.agent }))

import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import SubjectsView from '../SubjectsView.vue'

const mountView = () => {
  return mount(SubjectsView, {
    global: {
      plugins: [ElementPlus],
      stubs: { ElTable: ElTableStub, ElTableColumn: ElTableColumnStub },
    },
  })
};

beforeEach(() => {
  vi.clearAllMocks()
  mocks.subjects.loadAll.mockResolvedValue(undefined)
  mocks.subjects.all = [
    { id: 1, name: '语文', enabled: true, sortOrder: 1, studentCount: 12, priceMin: 8000, priceMax: 10000 },
    { id: 2, name: '数学', enabled: false, sortOrder: 2, studentCount: 0, priceMin: null, priceMax: null },
  ]
})

describe('views/admin/SubjectsView', () => {
  it('挂载时强制刷新学科列表并登记页面上下文', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(mocks.subjects.loadAll).toHaveBeenCalledWith(true)
    expect(mocks.agent.setPageContext).toHaveBeenCalledWith('admin-subjects', { routeName: 'admin-subjects' })
    wrapper.unmount()
    expect(mocks.agent.clearPageContext).toHaveBeenCalledWith('admin-subjects')
  })

  it('只读展示学科名称、启用状态、开课人数与收费区间', async () => {
    const wrapper = mountView()
    await flushPromises()
    const rows = wrapper.findAll('.el-table__row')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('语文')
    expect(rows[0].text()).toContain('启用')
    expect(rows[0].text()).toContain('12 人')
    expect(rows[0].text()).toContain('¥80 – ¥100')
    expect(rows[1].text()).toContain('数学')
    expect(rows[1].text()).toContain('停用')
    expect(rows[1].text()).toContain('0 人')
    expect(rows[1].text()).toContain('—')
  })

  it('不提供任何新增 / 编辑 / 删除入口', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.findAll('button')).toHaveLength(0)
  })
})
