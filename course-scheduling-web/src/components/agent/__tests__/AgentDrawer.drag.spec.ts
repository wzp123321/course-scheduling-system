import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { mount } from '@vue/test-utils'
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
  actionMap: {} as Record<string, unknown>,
  actionLoadFailures: {},
  activeRun: null as null | { status: string; progress?: unknown },
  toolProgress: {},
  confirmPhaseByAction: {} as Record<string, unknown>,
  cancelPhaseByAction: {} as Record<string, unknown>,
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
/** SFC 源码（?raw）：jsdom 不加载 SFC 样式，溢出覆盖与内部滚动声明需按样式源码校验 */
import drawerSource from '../AgentDrawer.vue?raw'

/**
 * 贴近真实 Element Plus 抽屉 DOM：.el-drawer > .el-drawer__body > 默认插槽，
 * 避免把抽屉内容区简化为 plain div 而掩盖 `.el-drawer__body { overflow: auto }` 的裁切问题。
 */
const ElDrawerStub = defineComponent({
  name: 'ElDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue'],
  setup(_, { slots }) {
    return () =>
      h('div', { class: 'el-drawer el-drawer-stub' }, [
        h('div', { class: 'el-drawer__body' }, slots.default?.()),
      ])
  },
})

const ElButtonStub = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean, type: String, size: String, text: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        { disabled: props.disabled, onClick: (e: Event) => !props.disabled && emit('click', e) },
        slots.default?.(),
      )
  },
})

const ElIconStub = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('span', { class: 'el-icon-stub' }, slots.default?.())
  },
})

const DRAWER_WIDTH = 600

const setViewport = (width: number, height: number): void => {
  Object.defineProperty(window, 'innerWidth', { configurable: true, writable: true, value: width })
  Object.defineProperty(window, 'innerHeight', { configurable: true, writable: true, value: height })
};

/**
 * 在 jsdom 中模拟右侧停靠的抽屉面板矩形：宽度随视口收缩（与 maxWidth: calc(100vw - 16px) 一致），
 * 位置 = 右侧停靠基准位置 + 当前 style.transform 的 translate 偏移。
 */
const installPanelRect = (el: HTMLElement): void => {
  Object.defineProperty(el, 'getBoundingClientRect', {
    configurable: true,
    value: () => {
      const vw = window.innerWidth
      const vh = window.innerHeight
      const width = Math.min(DRAWER_WIDTH, vw - 16)
      const height = vh
      const baseLeft = vw - width
      const baseTop = 0
      const match = /translate\(\s*(-?[\d.]+)px,\s*(-?[\d.]+)px\)/.exec(el.style.transform || '')
      const tx = match ? Number(match[1]) : 0
      const ty = match ? Number(match[2]) : 0
      const left = baseLeft + tx
      const top = baseTop + ty
      return {
        left,
        top,
        width,
        height,
        right: left + width,
        bottom: top + height,
        x: left,
        y: top,
        toJSON: () => ({}),
      } as DOMRect
    },
  })
};

const installPointerCapture = (el: HTMLElement) => {
  const setPointerCapture = vi.fn()
  const releasePointerCapture = vi.fn()
  const hasPointerCapture = vi.fn(() => true)
  Object.defineProperty(el, 'setPointerCapture', { configurable: true, value: setPointerCapture })
  Object.defineProperty(el, 'hasPointerCapture', { configurable: true, value: hasPointerCapture })
  Object.defineProperty(el, 'releasePointerCapture', { configurable: true, value: releasePointerCapture })
  return { setPointerCapture, releasePointerCapture, hasPointerCapture }
};

const mountDrawer = async () => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/admin', component: { render: () => h('div') } }],
  })
  await router.push('/admin')
  await router.isReady()
  const wrapper = mount(AgentDrawer, {
    props: { area: 'admin' },
    global: {
      plugins: [router],
      components: { ElDrawer: ElDrawerStub, ElButton: ElButtonStub, ElIcon: ElIconStub },
      stubs: { AgentMessageList: true, AgentRunProgress: true, AgentContextBar: true },
    },
  })
  await nextTick()
  const shell = wrapper.find('.agent-shell').element as HTMLElement
  installPanelRect(shell)
  return wrapper
};

const shellTransform = (wrapper: Awaited<ReturnType<typeof mountDrawer>>): string => {
  return (wrapper.find('.agent-shell').element as HTMLElement).style.transform
};

beforeEach(() => {
  setViewport(1000, 800)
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
  fakeAgent.actionMap = {}
  fakeAgent.sendPhase = 'idle'
  fakeAgent.pendingSend = null
  fakeAgent.inputError = null
  fakeAgent.notice = null
  fakeAgent.confirmPhaseByAction = {}
  fakeAgent.cancelPhaseByAction = {}
  fakeAgent.loadStatus.mockClear()
  fakeAgent.openDrawer.mockClear()
  fakeAgent.closeDrawer.mockClear()
  fakeAgent.startNewConversation.mockClear()
  fakeAgent.sendMessage.mockClear()
  fakeAgent.cancelRun.mockClear()
  fakeAgent.confirmAction.mockClear()
  fakeAgent.cancelAction.mockClear()
  fakeAgent.loadAction.mockClear()
})

afterEach(() => {
  vi.restoreAllMocks()
})

describe('AgentDrawer 标题栏拖拽平移', () => {
  it('按住标题栏拖动只改本地偏移，越界时钳制并保留 ≥16px 可见边距', async () => {
    const wrapper = await mountDrawer()
    const header = wrapper.find('.agent-head').element as HTMLElement
    const capture = installPointerCapture(header)
    const handle = wrapper.find('.agent-head-drag-handle')

    // 起始：右停靠 left=400，视口 1000×800
    await handle.trigger('pointerdown', { pointerId: 1, button: 0, clientX: 500, clientY: 20 })
    expect(capture.setPointerCapture).toHaveBeenCalledWith(1)

    // 视口内平移：dx=400, dy=200，left=800、top=200 均在界内
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: 900, clientY: 220 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(400px, 200px)')

    // 向右下越界：left 最多 = 1000-16 = 984，top 最多 = 800-16 = 784
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: 1500, clientY: 3000 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(584px, 784px)')

    // 向左上越界：right 最少保留 16px（left >= 16-600 = -584），bottom 最少保留 16px（top >= 16-800 = -784）
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: -2000, clientY: -2000 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(-984px, -784px)')

    await wrapper.find('.agent-head').trigger('pointerup', { pointerId: 1, clientX: -2000, clientY: -2000 })
    await nextTick()
    expect(capture.releasePointerCapture).toHaveBeenCalledWith(1)

    // 抬起后继续 move 不再移动面板
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: 600, clientY: 60 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(-984px, -784px)')

    expect(fakeAgent.closeDrawer).not.toHaveBeenCalled()
    expect(fakeAgent.sendMessage).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('操作按钮区域不触发拖拽', async () => {
    const wrapper = await mountDrawer()
    const header = wrapper.find('.agent-head').element as HTMLElement
    installPointerCapture(header)
    const resetBtn = wrapper.find('[title="复位右侧"]')
    expect(resetBtn.exists()).toBe(true)

    await resetBtn.trigger('pointerdown', { pointerId: 3, button: 0, clientX: 900, clientY: 20 })
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 3, clientX: 300, clientY: 300 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(0px, 0px)')

    // 非主键（右键）也不触发拖拽
    await wrapper.find('.agent-head-drag-handle').trigger('pointerdown', {
      pointerId: 4,
      button: 2,
      clientX: 500,
      clientY: 20,
    })
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 4, clientX: 300, clientY: 300 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(0px, 0px)')
    wrapper.unmount()
  })

  it('点击标题栏「复位右侧」按钮回到初始停靠位置', async () => {
    const wrapper = await mountDrawer()
    const header = wrapper.find('.agent-head').element as HTMLElement
    installPointerCapture(header)

    await wrapper
      .find('.agent-head-drag-handle')
      .trigger('pointerdown', { pointerId: 1, button: 0, clientX: 500, clientY: 20 })
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: 600, clientY: 70 })
    await wrapper.find('.agent-head').trigger('pointerup', { pointerId: 1, clientX: 600, clientY: 70 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(100px, 50px)')

    await wrapper.find('[title="复位右侧"]').trigger('click')
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(0px, 0px)')
    expect(fakeAgent.closeDrawer).not.toHaveBeenCalled()
    expect(fakeAgent.startNewConversation).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('窗口 resize 时把面板钳制回可见区域，卸载时移除 resize 监听', async () => {
    const removeSpy = vi.spyOn(window, 'removeEventListener')
    const wrapper = await mountDrawer()
    const header = wrapper.find('.agent-head').element as HTMLElement
    installPointerCapture(header)

    // 向左 -500、向下 +600：视口 1000×800 时合法
    await wrapper
      .find('.agent-head-drag-handle')
      .trigger('pointerdown', { pointerId: 1, button: 0, clientX: 500, clientY: 20 })
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: 0, clientY: 620 })
    await wrapper.find('.agent-head').trigger('pointerup', { pointerId: 1, clientX: 0, clientY: 620 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(-500px, 600px)')

    // 视口缩小到 500×400：面板宽 484、右停靠 left=16
    // 水平 left = 16-500 = -484 < 16-484 = -468 → x 钳制为 -484（right=16）
    // 垂直 top = 600 > 400-16 = 384 → y 钳制为 384（top=vh-16）
    setViewport(500, 400)
    window.dispatchEvent(new Event('resize'))
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(-484px, 384px)')

    wrapper.unmount()
    expect(removeSpy).toHaveBeenCalledWith('resize', expect.any(Function))

    // 卸载后再 resize 不应抛错或改动
    setViewport(800, 600)
    window.dispatchEvent(new Event('resize'))
  })

  it('拖拽与复位不中断运行中的对话与待确认动作状态', async () => {
    const activeRun = { status: 'RUNNING', progress: { step: 'tool' } }
    const messages = [
      { id: 1, role: 'assistant', content: '正在处理' },
      { id: 2, role: 'assistant', content: '请确认', actionId: 10 },
    ]
    fakeAgent.activeRun = activeRun
    fakeAgent.messages = messages
    fakeAgent.actionMap = { 10: { id: 10, status: 'PENDING_CONFIRM' } }
    fakeAgent.confirmPhaseByAction = { 10: 'idle' }

    const wrapper = await mountDrawer()
    const header = wrapper.find('.agent-head').element as HTMLElement
    installPointerCapture(header)

    await wrapper
      .find('.agent-head-drag-handle')
      .trigger('pointerdown', { pointerId: 1, button: 0, clientX: 500, clientY: 20 })
    await wrapper.find('.agent-head').trigger('pointermove', { pointerId: 1, clientX: 400, clientY: 120 })
    await wrapper.find('.agent-head').trigger('pointerup', { pointerId: 1, clientX: 400, clientY: 120 })
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(-100px, 100px)')

    await wrapper.find('[title="复位右侧"]').trigger('click')
    await nextTick()
    expect(shellTransform(wrapper)).toBe('translate(0px, 0px)')

    // 运行与待确认动作状态原样保留，未触发任何取消/确认/发送/关闭调用
    expect(fakeAgent.activeRun).toBe(activeRun)
    expect(fakeAgent.activeRun?.status).toBe('RUNNING')
    expect(fakeAgent.messages).toBe(messages)
    expect(fakeAgent.actionMap[10]).toEqual({ id: 10, status: 'PENDING_CONFIRM' })
    expect(fakeAgent.confirmPhaseByAction).toEqual({ 10: 'idle' })
    expect(fakeAgent.cancelRun).not.toHaveBeenCalled()
    expect(fakeAgent.confirmAction).not.toHaveBeenCalled()
    expect(fakeAgent.cancelAction).not.toHaveBeenCalled()
    expect(fakeAgent.sendMessage).not.toHaveBeenCalled()
    expect(fakeAgent.loadStatus).not.toHaveBeenCalled()
    expect(fakeAgent.closeDrawer).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})

describe('AgentDrawer 拖拽平移不被抽屉内容区裁切', () => {
  it('抽屉内容区覆盖为 overflow: visible，消息区保留内部滚动容器且输入区固定在滚动容器之外', async () => {
    const wrapper = await mountDrawer()
    // 真实的抽屉内容区包裹：.el-drawer > .el-drawer__body > .agent-shell
    const drawerBody = wrapper.find('.el-drawer > .el-drawer__body')
    expect(drawerBody.exists()).toBe(true)
    expect(drawerBody.find('.agent-shell').exists()).toBe(true)

    // 平移仍作用在 .agent-shell 上，消息区自身仍是滚动容器
    const messageArea = drawerBody.find('.agent-shell .agent-body')
    expect(messageArea.exists()).toBe(true)
    expect(messageArea.find('.agent-footer').exists()).toBe(false)
    expect(wrapper.find('.agent-shell > .agent-footer').exists()).toBe(true)
    wrapper.unmount()

    // jsdom 不计算 SFC 样式：直接校验抽屉内容区的溢出覆盖与消息区滚动声明
    const drawerBodyRule = /\.el-drawer\.agent-drawer\s*>\s*\.el-drawer__body\s*\{([^}]*)\}/.exec(drawerSource)
    expect(drawerBodyRule).not.toBeNull()
    expect(drawerBodyRule?.[1]).toMatch(/overflow\s*:\s*visible/)

    const messageAreaRule = /\.agent-body\s*\{([^}]*)\}/.exec(drawerSource)
    expect(messageAreaRule).not.toBeNull()
    expect(messageAreaRule?.[1]).toMatch(/overflow-y\s*:\s*auto/)
  })
})
