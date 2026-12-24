import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'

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
  return { BubbleList, Bubble }
})

import AgentMessageList from '../AgentMessageList.vue'

const ElButtonStub = defineComponent({
  name: 'ElButton',
  props: { size: String, text: Boolean, type: String, loading: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        { class: 'el-button-stub', disabled: props.loading, onClick: () => !props.loading && emit('click') },
        slots.default?.(),
      )
  },
})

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

function mountList(props: Record<string, unknown>) {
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
      components: { ElButton: ElButtonStub },
      stubs: { AgentActionCard: true, AgentGuideCard: true },
    },
  })
}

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
    expect(wrapper.find('.agent-streaming-caret').exists()).toBe(true)
    expect(wrapper.find('.agent-streaming-label').text()).toBe('生成中')
    expect(wrapper.text()).toContain('正在查询')
    wrapper.unmount()
  })
})

describe('AgentMessageList 加载更早与空态', () => {
  it('有更早消息时显示按钮并触发 load-older，加载中不重复触发', async () => {
    const wrapper = mountList({ hasOlder: true, loadingOlder: false })
    const button = wrapper.find('.agent-load-older .el-button-stub')
    expect(button.exists()).toBe(true)
    await button.trigger('click')
    expect(wrapper.emitted('load-older')).toHaveLength(1)
    wrapper.unmount()

    const loading = mountList({ hasOlder: true, loadingOlder: true })
    await loading.find('.agent-load-older .el-button-stub').trigger('click')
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
