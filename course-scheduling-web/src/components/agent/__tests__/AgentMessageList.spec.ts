import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import ElementPlus from 'element-plus'
import { ElTableColumnStub, ElTableStub } from './epTableStubs'

const fakeAgent = vi.hoisted(() => ({
  opened: true,
  area: 'admin',
  statusUsable: true,
  statusByArea: {} as Record<string, unknown>,
  statusPhaseByArea: { admin: 'ready', workbench: 'idle' } as Record<string, string>,
  conversationList: [] as unknown[],
  conversationTotal: 0,
  conversationListPage: 1,
  currentConversationId: null as number | null,
  messages: [] as unknown[],
  messagePage: 1,
  messageTotal: 0,
  messageOlderLoading: false,
  actionMap: {} as Record<string, unknown>,
  actionLoadFailures: {},
  activeRun: null as null | { status: string },
  toolProgress: {},
  confirmPhaseByAction: {} as Record<string, unknown>,
  cancelPhaseByAction: {} as Record<string, unknown>,
  sendPhase: 'idle' as 'idle' | 'submitting' | 'uncertain',
  pendingSend: null as unknown,
  inputError: null as string | null,
  notice: null as { kind: string; message: string } | null,
  cancelRunPending: false,
  maxMessageChars: 4000,
  streamingText: '',
  loadStatus: vi.fn(),
  openDrawer: vi.fn(),
  closeDrawer: vi.fn(),
  startNewConversation: vi.fn(),
  sendMessage: vi.fn(async (_text: string) => true),
  retryPendingSend: vi.fn(async () => true),
  loadConversationList: vi.fn(),
  clearNotice: vi.fn(),
  cancelRun: vi.fn(),
  loadOlderMessages: vi.fn(),
  confirmAction: vi.fn(),
  cancelAction: vi.fn(),
  loadAction: vi.fn(),
}))
const fakeContext = vi.hoisted(() => ({
  snapshot: vi.fn(() => null),
  dismissKey: vi.fn(),
  dismissAll: vi.fn(),
}))
vi.mock('@/stores/agent', () => ({ useAgentStore: () => fakeAgent }))
vi.mock('@/stores/agentContext', () => ({ useAgentContextStore: () => fakeContext }))

vi.mock('vue-element-plus-x', async () => {
  const { defineComponent: define, h: render } = await import('vue')
  const BubbleList = define({
    name: 'BubbleList',
    props: {
      list: { type: Array, default: () => [] },
      itemKey: String,
      virtual: Boolean,
      autoScroll: Boolean,
      maxHeight: [String, Number],
    },
    setup(props, { slots }) {
      return () =>
        render(
          'div',
          { class: 'bubble-list-stub' },
          (props.list as Array<Record<string, unknown>>).map((item) =>
            render('div', { class: 'bubble-item-stub' }, slots.item ? slots.item({ item }) : []),
          ),
        )
    },
  })
  const Bubble = define({
    name: 'Bubble',
    props: { placement: String, content: String, maxWidth: String },
    setup(props, { slots }) {
      return () =>
        render('div', { class: `bubble-stub is-${props.placement}` }, [
          slots.content ? slots.content() : props.content,
          slots.footer ? slots.footer() : null,
        ])
    },
  })
  const XSender = define({
    name: 'XSender',
    setup(_, { expose }) {
      expose({ getModelValue: () => ({ text: '' }), setText: () => {}, clear: () => {}, focus: () => {} })
      return () => render('div', { class: 'x-sender-stub' })
    },
  })
  return { BubbleList, Bubble, XSender }
})

import AgentMessageList from '../AgentMessageList.vue'
import AgentDrawer from '../AgentDrawer.vue'

const message = (id: number, role: string, content: string, meta: Record<string, unknown> | null = null) => ({
  id,
  conversationId: 1,
  runId: 1,
  role,
  content,
  meta,
  actionId: null,
  createdAt: '2026-12-24 16:00:00',
})

const mountList = (props: Record<string, unknown>) => {
  return mount(AgentMessageList, {
    props: {
      messages: [],
      actionMap: {},
      confirmPhaseByAction: {},
      cancelPhaseByAction: {},
      hasOlder: false,
      loadingOlder: false,
      ...props,
    },
    global: {
      plugins: [ElementPlus],
      components: {
        'el-table': ElTableStub,
        'el-table-column': ElTableColumnStub,
      },
      stubs: { AgentActionCard: true, AgentGuideCard: true },
    },
  })
};

describe('AgentMessageList 气泡映射', () => {
  it('用户消息右对齐、助手消息左对齐、办理结果走独立块', () => {
    const wrapper = mountList({
      messages: [
        message(1, 'USER', '查看今天的课表'),
        message(2, 'ASSISTANT', '今天共有 4 节课'),
        message(3, 'ACTION_RESULT', '已查询今日课表：共 4 节'),
      ],
    })
    expect(wrapper.findAll('.bubble-stub')).toHaveLength(2)
    expect(wrapper.find('.agent-bubble-row.is-end .bubble-stub.is-end').exists()).toBe(true)
    expect(wrapper.find('.agent-bubble-row.is-start .bubble-stub.is-start').exists()).toBe(true)
    expect(wrapper.find('.agent-message-result').text()).toContain('办理结果')
    expect(wrapper.find('.agent-message-result').text()).toContain('已查询今日课表：共 4 节')
    wrapper.unmount()
  })

  it('敏感数据提示渲染在气泡 footer', () => {
    const wrapper = mountList({
      messages: [message(2, 'ASSISTANT', '已打码返回', { sentSensitiveData: true, privacyNotice: '手机号已打码' })],
    })
    expect(wrapper.find('.agent-message-privacy').text()).toContain('相关文本会交给模型处理')
    expect(wrapper.find('.agent-message-privacy-notice').text()).toBe('手机号已打码')
    wrapper.unmount()
  })

  it('流式文本作为末项气泡并带生成中标记', () => {
    const wrapper = mountList({
      messages: [message(1, 'USER', '查课表')],
      streamingText: '正在查询',
    })
    expect(wrapper.findAll('.bubble-stub')).toHaveLength(2)
    expect(wrapper.find('.agent-rich-caret').exists()).toBe(true)
    expect(wrapper.find('.agent-streaming-label').text()).toBe('生成中')
    expect(wrapper.text()).toContain('正在查询')
    wrapper.unmount()
  })

  it('助手回复的 Markdown 表格由 el-table 组件渲染，不出现原始竖线文本', () => {
    const table = '| 学生 | 课次 |\n| --- | --- |\n| 张伟 | 4 |\n| 李雷 | 2 |'
    const wrapper = mountList({
      messages: [message(2, 'ASSISTANT', table)],
    })
    expect(wrapper.find('.agent-rich-table').exists()).toBe(true)
    const rows = wrapper.findAll('.agent-rich-table .el-table__row').map((r) => r.text()).join(' ')
    expect(rows).toContain('张伟')
    expect(rows).toContain('李雷')
    expect(wrapper.text()).not.toContain('| --- |')
    wrapper.unmount()
  })
})

describe('AgentMessageList 加载更早与空态', () => {
  it('有更早消息时显示按钮并触发 load-older，加载中不重复触发', async () => {
    const wrapper = mountList({ hasOlder: true, loadingOlder: false })
    const button = wrapper.find('.agent-load-older .el-button')
    expect(button.exists()).toBe(true)
    await button.trigger('click')
    expect(wrapper.emitted('load-older')).toHaveLength(1)
    wrapper.unmount()

    const loading = mountList({ hasOlder: true, loadingOlder: true })
    await loading.find('.agent-load-older .el-button').trigger('click')
    expect(loading.emitted('load-older')).toBeUndefined()
    loading.unmount()
  })

  it('没有更早消息时不显示按钮', () => {
    const wrapper = mountList({ hasOlder: false })
    expect(wrapper.find('.agent-load-older').exists()).toBe(false)
    wrapper.unmount()
  })

  it('无消息时不渲染气泡列表并显示空态提示', () => {
    const wrapper = mountList({})
    expect(wrapper.find('.bubble-list-stub').exists()).toBe(false)
    expect(wrapper.find('.agent-empty-hint').text()).toContain('描述要查询或办理的事')
    wrapper.unmount()
  })
})

/* ------------------------------ 结构化澄清候选卡（6.2） ------------------------------ */

const shanghaiNow = (offsetMs = 0): string => {
  const d = new Date(Date.now() + offsetMs + 8 * 3600 * 1000)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())} ${pad(d.getUTCHours())}:${pad(
    d.getUTCMinutes(),
  )}:${pad(d.getUTCSeconds())}`
};

const clarifyCandidates = [
  { type: 'STUDENT', id: 12, label: '张三（2024级）', hint: '剩余 3 课时' },
  { type: 'STUDENT', id: 15, label: '张三（2023级）' },
]

const clarifyMeta = (overrides: Record<string, unknown> = {}): Record<string, unknown> => {
  return {
    clarification: {
      sourceTool: 'student.read',
      queryFingerprint: 'fp-1',
      createdAt: shanghaiNow(-30 * 1000),
      turnIndex: 2,
      topicGroup: 'STUDENT',
      selectionMode: 'SINGLE',
      candidates: clarifyCandidates,
      ...overrides,
    },
  }
};

const isSubmitDisabled = (wrapper: ReturnType<typeof mountList>): boolean => {
  const button = wrapper.find('.agent-clarify-submit')
  return (button.element as HTMLButtonElement).disabled === true || button.attributes('disabled') !== undefined
};

describe('AgentMessageList 结构化澄清候选卡', () => {
  it('单选：selectionMode 缺省按 SINGLE 渲染候选卡，提交后向上抛 clarification-submit', async () => {
    const wrapper = mountList({
      messages: [
        message(2, 'ASSISTANT', '找到两个同名学生，请选择', clarifyMeta({ selectionMode: undefined })),
      ],
    })
    const card = wrapper.find('.agent-clarify-card')
    expect(card.exists()).toBe(true)
    expect(card.findAll('input[type="radio"]')).toHaveLength(2)
    expect(card.findAll('input[type="checkbox"]')).toHaveLength(0)
    expect(card.text()).toContain('仅用于澄清，不执行操作')
    expect(isSubmitDisabled(wrapper)).toBe(true)

    await card.findAll('input[type="radio"]')[1].setValue(true)
    expect(isSubmitDisabled(wrapper)).toBe(false)
    await wrapper.find('.agent-clarify-submit').trigger('click')

    const emitted = wrapper.emitted('clarification-submit')
    expect(emitted).toHaveLength(1)
    expect(emitted![0][0]).toEqual({ messageId: 2, ids: [15], labels: ['张三（2023级）'] })
    wrapper.unmount()
  })

  it('多选：selectionMode 为 MULTIPLE 时渲染复选候选卡，可提交多项', async () => {
    const wrapper = mountList({
      messages: [
        message(2, 'ASSISTANT', '请选择需要批量处理的学生', clarifyMeta({ selectionMode: 'MULTIPLE' })),
      ],
    })
    const card = wrapper.find('.agent-clarify-card')
    expect(card.findAll('input[type="checkbox"]')).toHaveLength(2)
    expect(card.findAll('input[type="radio"]')).toHaveLength(0)

    const boxes = card.findAll('input[type="checkbox"]')
    await boxes[0].setValue(true)
    await boxes[1].setValue(true)
    await wrapper.find('.agent-clarify-submit').trigger('click')
    expect(wrapper.emitted('clarification-submit')![0][0]).toEqual({
      messageId: 2,
      ids: [12, 15],
      labels: ['张三（2024级）', '张三（2023级）'],
    })
    wrapper.unmount()
  })

  it('空选禁用提交：未选择任何候选时点击不抛出提交事件', async () => {
    const wrapper = mountList({
      messages: [message(2, 'ASSISTANT', '请选择', clarifyMeta())],
    })
    expect(isSubmitDisabled(wrapper)).toBe(true)
    await wrapper.find('.agent-clarify-submit').trigger('click')
    expect(wrapper.emitted('clarification-submit')).toBeUndefined()
    wrapper.unmount()
  })

  it('过期：createdAt 超过 TTL 或其后的轮次已推进时展示过期提示并禁用选择与提交', async () => {
    const stale = mountList({
      messages: [message(2, 'ASSISTANT', '请选择', clarifyMeta({ createdAt: '2020-01-01 09:00:00' }))],
    })
    expect(stale.find('.agent-clarify-card').text()).toContain('候选已过期')
    expect(isSubmitDisabled(stale)).toBe(true)
    await stale.find('.agent-clarify-card').findAll('input[type="radio"]')[0].setValue(true)
    await stale.find('.agent-clarify-submit').trigger('click')
    expect(stale.emitted('clarification-submit')).toBeUndefined()
    stale.unmount()

    const advanced = mountList({
      messages: [
        message(2, 'ASSISTANT', '请选择', clarifyMeta()),
        message(3, 'USER', '换个问题，查一下今天的课表'),
      ],
    })
    expect(advanced.findAll('.agent-clarify-card')).toHaveLength(1)
    expect(advanced.find('.agent-clarify-card').text()).toContain('候选已过期')
    expect(isSubmitDisabled(advanced)).toBe(true)
    advanced.unmount()
  })

  it('candidates 不是数组时不渲染候选卡', () => {
    const wrapper = mountList({
      messages: [
        message(2, 'ASSISTANT', '请选择', {
          clarification: { sourceTool: 'student.read', candidates: 'not-an-array' },
        }),
      ],
    })
    expect(wrapper.find('.agent-clarify-card').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('AgentDrawer 澄清卡提交接线', () => {
  const ElDrawerStub = defineComponent({
    name: 'ElDrawer',
    props: { modelValue: Boolean },
    setup(_, { slots }) {
      return () => h('div', { class: 'el-drawer-stub' }, slots.default?.())
    },
  })

  const mountDrawer = async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/admin', component: { render: () => h('div') } }],
    })
    await router.push('/admin')
    await router.isReady()
    return mount(AgentDrawer, {
      props: { area: 'admin' },
      global: {
        plugins: [ElementPlus, router],
        stubs: {
          ElDrawer: ElDrawerStub,
          AgentRunProgress: true,
          AgentContextBar: true,
        },
      },
    })
  };

  it('提交只调用既有 agent.sendMessage(结构化追问)，不触发动作确认或其他写操作', async () => {
    fakeAgent.messages = [
      message(2, 'ASSISTANT', '找到两个同名学生，请选择', clarifyMeta()),
    ]
    fakeAgent.statusByArea = {
      admin: {
        enabled: true,
        modelConfigured: true,
        disabledReason: null,
        area: 'admin',
        areaLabel: '管理后台',
        tools: [],
        limits: { actionTtlSeconds: 600, maxMessageChars: 4000, retentionDays: 30 },
      },
    }
    fakeAgent.sendPhase = 'idle'
    fakeAgent.sendMessage.mockClear()
    fakeAgent.confirmAction.mockClear()
    fakeAgent.cancelAction.mockClear()
    fakeAgent.loadAction.mockClear()
    fakeAgent.sendMessage.mockResolvedValue(true)

    const wrapper = await mountDrawer()
    await flushPromises()
    const card = wrapper.find('.agent-clarify-card')
    expect(card.exists()).toBe(true)

    await card.findAll('input[type="radio"]')[0].setValue(true)
    await wrapper.find('.agent-clarify-submit').trigger('click')
    await flushPromises()

    expect(fakeAgent.sendMessage).toHaveBeenCalledTimes(1)
    const text = String(fakeAgent.sendMessage.mock.calls[0][0])
    expect(text).toContain('#12')
    expect(text).toContain('张三（2024级）')
    expect(fakeAgent.confirmAction).not.toHaveBeenCalled()
    expect(fakeAgent.cancelAction).not.toHaveBeenCalled()
    expect(fakeAgent.loadAction).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
