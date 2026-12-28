import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import LessonActionButtons from '../LessonActionButtons.vue'

const ElButton = defineComponent({
  name: 'ElButton',
  props: { link: Boolean, type: String, size: String, plain: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        {
          type: 'button',
          'data-link': String(Boolean(props.link)),
          'data-type': props.type ?? '',
          'data-size': props.size ?? '',
          'data-plain': String(Boolean(props.plain)),
          onClick: () => emit('click'),
        },
        slots.default?.(),
      )
  },
})

function mountButtons(props: { operable: boolean; emphasized?: boolean }) {
  return mount(LessonActionButtons, {
    props,
    global: { components: { ElButton } },
  })
}

describe('components/LessonActionButtons', () => {
  it('只有可办理课次显示操作，文案与顺序固定为 完成 / 部分上课 / 请假', () => {
    const wrapper = mountButtons({ operable: true })
    expect(wrapper.findAll('button').map((node) => node.text())).toEqual(['完成', '部分上课', '请假'])
    expect(wrapper.findAll('button').map((node) => node.attributes('data-link'))).toEqual([
      'true',
      'true',
      'true',
    ])
    expect(mountButtons({ operable: false }).find('button').exists()).toBe(false)
  })

  it('点击三个操作分别上抛 complete / partial / leave', async () => {
    const wrapper = mountButtons({ operable: true })
    for (const node of wrapper.findAll('button')) await node.trigger('click')
    expect(wrapper.emitted('complete')).toHaveLength(1)
    expect(wrapper.emitted('partial')).toHaveLength(1)
    expect(wrapper.emitted('leave')).toHaveLength(1)
  })

  it('emphasized 变体只强调主次层级，不改变动作与顺序', () => {
    const wrapper = mountButtons({ operable: true, emphasized: true })
    const buttons = wrapper.findAll('button')
    expect(buttons.map((node) => node.text())).toEqual(['完成', '部分上课', '请假'])
    expect(buttons[0]?.attributes('data-link')).toBe('false')
    expect(buttons[0]?.attributes('data-type')).toBe('primary')
    expect(buttons[0]?.attributes('data-size')).toBe('small')
    expect(buttons[1]?.attributes('data-plain')).toBe('true')
    expect(buttons[2]?.attributes('data-link')).toBe('true')
  })
})
