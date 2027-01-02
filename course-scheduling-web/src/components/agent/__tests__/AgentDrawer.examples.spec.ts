import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'

const senderSpies = vi.hoisted(() => ({
  getModelValue: vi.fn(),
  setText: vi.fn(),
  clear: vi.fn(),
  focus: vi.fn(),
}))

vi.mock('vue-element-plus-x', async () => {
  const { defineComponent: define, h: render, reactive } = await import('vue')
  const XSender = define({
    name: 'XSender',
    props: {
      placeholder: String,
      maxLength: Number,
      submitType: String,
      loading: Boolean,
      disabled: Boolean,
    },
    emits: ['submit'],
    setup(_, { expose }) {
      const senderState = reactive({ isEmpty: true, textLength: 0, tipShow: false })
      expose({ ...senderSpies, senderState })
      return () => render('div', { class: 'x-sender-stub' })
    },
  })
  const Dummy = define({
    name: 'BubbleStub',
    setup() {
      return () => render('div')
    },
  })
  return { XSender, BubbleList: Dummy, Bubble: Dummy }
})

const fakeAgent = vi.hoisted(() => ({
  opened: true,
  area: 'admin',
  statusUsable: true,
  statusByArea: {} as Record<string, unknown>,
  statusPhaseByArea: { admin: 'ready', workbench: 'idle' },
  conversationList: [] as unknown[],
  conversationTotal: 0,
  conversationListPage: 1,
  currentConversationId: null as number | null,
  messages: [] as unknown[],
  messagePage: 1,
  messageTotal: 0,
  messageOlderLoading: false,
  actionMap: {},
  actionLoadFailures: {},
  activeRun: null as null | { status: string },
  toolProgress: {},
  confirmPhaseByAction: {},
  cancelPhaseByAction: {},
  sendPhase: 'idle' as 'idle' | 'submitting' | 'uncertain',
  pendingSend: null,
  inputError: null,
  notice: null,
  cancelRunPending: false,
  maxMessageChars: 4000,
  loadStatus: vi.fn(),
  openDrawer: vi.fn(),
  closeDrawer: vi.fn(),
  startNewConversation: vi.fn(),
  sendMessage: vi.fn(async () => true),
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

import AgentDrawer from '../AgentDrawer.vue'

const ElDrawerStub = defineComponent({
  name: 'ElDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-drawer-stub' }, slots.default?.())
  },
})

const ElButtonStub = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean, type: String, size: String, text: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h('button', { disabled: props.disabled, onClick: (e: Event) => !props.disabled && emit('click', e) }, slots.default?.())
  },
})

const ElIconStub = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('span', { class: 'el-icon-stub' }, slots.default?.())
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
      plugins: [router],
      components: { ElDrawer: ElDrawerStub, ElButton: ElButtonStub, ElIcon: ElIconStub },
      stubs: { AgentMessageList: true, AgentRunProgress: true, AgentContextBar: true },
    },
  })
};

beforeEach(() => {
  fakeAgent.area = 'admin'
  fakeAgent.statusUsable = true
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
  fakeAgent.currentConversationId = null
  fakeAgent.messages = []
  fakeAgent.activeRun = null
  fakeAgent.sendPhase = 'idle'
  fakeAgent.pendingSend = null
  fakeAgent.inputError = null
  fakeAgent.notice = null
  fakeAgent.sendMessage.mockClear()
  fakeAgent.openDrawer.mockClear()
  fakeAgent.closeDrawer.mockClear()
  senderSpies.getModelValue.mockReset()
  senderSpies.getModelValue.mockReturnValue({ text: '', html: '' })
  senderSpies.setText.mockReset()
  senderSpies.clear.mockReset()
  senderSpies.focus.mockReset()
})

describe('AgentDrawer 空会话示例', () => {
  it('只展示安全示例，点击仅填入输入框，不发送消息、不触发任何写操作', async () => {
    const wrapper = await mountDrawer()
    await nextTick()
    const buttons = wrapper.findAll('.agent-example-btn')
    expect(buttons.map((b) => b.text())).toEqual([
      '查看本月课次进度如何？',
      '有哪些未挂账退款待处理？',
      '如何修改学生单价？',
    ])
    expect(wrapper.text()).toContain('点击只填入输入框，不会自动发送')

    await buttons[0].trigger('click')
    await nextTick()
    expect(senderSpies.setText).toHaveBeenCalledWith('查看本月课次进度如何？')
    expect(senderSpies.focus).toHaveBeenCalled()
    expect(fakeAgent.sendMessage).not.toHaveBeenCalled()
    expect(fakeAgent.confirmAction).not.toHaveBeenCalled()
    expect(fakeAgent.cancelAction).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('已有消息或运行中时不显示示例', async () => {
    fakeAgent.messages = [{ id: 1 }]
    const withMessages = await mountDrawer()
    expect(withMessages.find('.agent-example-btn').exists()).toBe(false)
    withMessages.unmount()

    fakeAgent.messages = []
    fakeAgent.activeRun = { status: 'RUNNING' }
    const running = await mountDrawer()
    expect(running.find('.agent-example-btn').exists()).toBe(false)
    running.unmount()
  })
})

describe('AgentDrawer XSender 发送', () => {
  it('submit 时按输入内容调用 sendMessage，成功后清空输入', async () => {
    senderSpies.getModelValue.mockReturnValue({ text: '  查看今天的课表  ', html: '' })
    const wrapper = await mountDrawer()
    await nextTick()
    wrapper.findComponent({ name: 'XSender' }).vm.$emit('submit')
    await flushPromises()
    expect(fakeAgent.sendMessage).toHaveBeenCalledWith('查看今天的课表')
    expect(senderSpies.clear).toHaveBeenCalled()
    wrapper.unmount()
  })

  it('输入为空或不可发送时不调用 sendMessage', async () => {
    const empty = await mountDrawer()
    await nextTick()
    empty.findComponent({ name: 'XSender' }).vm.$emit('submit')
    await flushPromises()
    expect(fakeAgent.sendMessage).not.toHaveBeenCalled()
    empty.unmount()

    senderSpies.getModelValue.mockReturnValue({ text: '有内容', html: '' })
    fakeAgent.activeRun = { status: 'RUNNING' }
    const running = await mountDrawer()
    await nextTick()
    running.findComponent({ name: 'XSender' }).vm.$emit('submit')
    await flushPromises()
    expect(fakeAgent.sendMessage).not.toHaveBeenCalled()
    running.unmount()
  })
})
