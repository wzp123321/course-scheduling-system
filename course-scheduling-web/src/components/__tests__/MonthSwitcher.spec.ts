import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import MonthSwitcher from '../MonthSwitcher.vue'

const ElButton = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, title: String, ariaLabel: String },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        {
          disabled: props.disabled,
          title: props.title,
          'aria-label': props.ariaLabel,
          onClick: () => emit('click'),
        },
        slots.default?.(),
      )
  },
})

const ElButtonGroup = defineComponent({
  name: 'ElButtonGroup',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-button-group' }, slots.default?.())
  },
})

const mountSwitcher = (props: { modelValue: string; min?: string; max?: string }) => {
  return mount(MonthSwitcher, {
    props,
    global: { components: { ElButton, ElButtonGroup } },
  })
};

describe('components/MonthSwitcher', () => {
  it('渲染月份中文标签与上下月按钮', () => {
    const wrapper = mountSwitcher({ modelValue: '2027-02' })
    expect(wrapper.find('.sched-month').text()).toBe('2027年2月')
    const buttons = wrapper.findAll('button')
    expect(buttons).toHaveLength(2)
    expect(buttons[0].attributes('aria-label')).toBe('上个月')
    expect(buttons[1].attributes('aria-label')).toBe('下个月')
    expect(buttons[0].attributes('disabled')).toBeUndefined()
    expect(buttons[1].attributes('disabled')).toBeUndefined()
  })

  it('点击上 / 下月 emit 相邻月份（跨年）', async () => {
    const wrapper = mountSwitcher({ modelValue: '2027-01' })
    await wrapper.findAll('button')[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['2026-12']])

    const wrapper2 = mountSwitcher({ modelValue: '2027-12' })
    await wrapper2.findAll('button')[1].trigger('click')
    expect(wrapper2.emitted('update:modelValue')).toEqual([['2028-01']])
  })

  it('min 边界：到达 min 时上月禁用且不 emit', async () => {
    const wrapper = mountSwitcher({ modelValue: '2027-01', min: '2027-01' })
    const prev = wrapper.findAll('button')[0]
    expect(prev.attributes('disabled')).toBeDefined()
    await prev.trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()

    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['2027-02']])
  })

  it('max 边界：到达 max 时下月禁用且不 emit', async () => {
    const wrapper = mountSwitcher({ modelValue: '2027-03', max: '2027-03' })
    const next = wrapper.findAll('button')[1]
    expect(next.attributes('disabled')).toBeDefined()
    await next.trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()

    await wrapper.findAll('button')[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['2027-02']])
  })
})
