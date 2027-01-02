import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import TodoPanel from '../components/TodoPanel.vue'
import type { RefundPendingVO } from '@/types/billing'

const ElButton = defineComponent({
  name: 'ElButton',
  props: { link: Boolean, type: String, loading: Boolean },
  emits: ['click'],
  setup(_, { slots, emit }) {
    return () => h('button', { class: 'el-button', onClick: () => emit('click') }, slots.default?.())
  },
})

const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon' }, slots.default?.())
  },
})

const makeTodo = (id: number, overrides: Partial<RefundPendingVO> = {}): RefundPendingVO => {
  return {
    id,
    studentId: 10 + id,
    studentName: `学生${id}`,
    sourceLessonId: 100 + id,
    sourceMonth: '2026-11',
    sourceLessonDate: '2026-11-20',
    subjectId: 1,
    subjectName: '语文',
    shortMinutes: 30,
    plannedMinutes: 90,
    amount: 5000,
    status: 'PENDING',
    statusLabel: '未挂账',
    processedAt: null,
    remark: '',
    createdAt: '2026-12-01 10:00:00',
    ...overrides,
  }
};

const mountPanel = (todos: RefundPendingVO[], missedCount = 2) => {
  return mount(TodoPanel, {
    props: { todos, missedCount, missedMonth: '2026-11', loading: false },
    global: {
      components: { ElButton, ElIcon },
      directives: { loading: {} },
    },
  })
};

describe('components/TodoPanel 待办折叠', () => {
  it('待办不足或恰好 3 条时全部展示，不出现展开入口', () => {
    const one = mountPanel([makeTodo(1)])
    expect(one.findAll('.todo-row')).toHaveLength(1)
    expect(one.find('.todo-more').exists()).toBe(false)
    expect(one.find('.todo-total').text()).toBe('3')
    expect(one.find('.todo-count').text()).toBe('1 笔')

    const exact = mountPanel([makeTodo(1), makeTodo(2), makeTodo(3)])
    expect(exact.findAll('.todo-row')).toHaveLength(3)
    expect(exact.find('.todo-more').exists()).toBe(false)
    expect(exact.find('.todo-total').text()).toBe('5')
    expect(exact.find('.todo-count').text()).toBe('3 笔')
  })

  it('超过 3 条默认仅展示前 3 条，「还有 N 项」可展开与收起，全量计数不变', async () => {
    const todos = [makeTodo(1), makeTodo(2), makeTodo(3), makeTodo(4), makeTodo(5)]
    const wrapper = mountPanel(todos, 2)

    expect(wrapper.findAll('.todo-row .todo-name').map((el) => el.text())).toEqual([
      '学生1 · 语文',
      '学生2 · 语文',
      '学生3 · 语文',
    ])
    expect(wrapper.find('.todo-more button').text()).toBe('还有 2 项')
    expect(wrapper.find('.todo-total').text()).toBe('7')
    expect(wrapper.find('.todo-count').text()).toBe('5 笔')

    await wrapper.find('.todo-more button').trigger('click')
    expect(wrapper.findAll('.todo-row .todo-name').map((el) => el.text())).toEqual([
      '学生1 · 语文',
      '学生2 · 语文',
      '学生3 · 语文',
      '学生4 · 语文',
      '学生5 · 语文',
    ])
    expect(wrapper.find('.todo-more button').text()).toBe('收起')
    expect(wrapper.find('.todo-total').text()).toBe('7')
    expect(wrapper.find('.todo-count').text()).toBe('5 笔')

    await wrapper.find('.todo-more button').trigger('click')
    expect(wrapper.findAll('.todo-row')).toHaveLength(3)
    expect(wrapper.find('.todo-more button').text()).toBe('还有 2 项')
  })

  it('漏点入口 emit open-missed；「已转账」emit transfer 携带对应待办', async () => {
    const todos = [makeTodo(1), makeTodo(2), makeTodo(3), makeTodo(4)]
    const wrapper = mountPanel(todos, 2)

    await wrapper.find('.missed-banner').trigger('click')
    expect(wrapper.emitted('open-missed')).toHaveLength(1)

    await wrapper.findAll('.todo-row .todo-op')[1].trigger('click')
    expect(wrapper.emitted('transfer')).toEqual([[todos[1]]])
  })

  it('无待办时展示空态，不渲染展开入口，漏点汇总仍可见', () => {
    const wrapper = mountPanel([], 0)
    expect(wrapper.find('.empty-line').text()).toBe('暂无待处理的未挂账退款')
    expect(wrapper.find('.todo-more').exists()).toBe(false)
    expect(wrapper.find('.todo-count').text()).toBe('0 笔')
    expect(wrapper.find('.todo-total').text()).toBe('0')
    expect(wrapper.find('.missed-banner').text()).toContain('上月漏点')
  })
})
