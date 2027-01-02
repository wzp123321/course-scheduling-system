import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import RoleAvatar from '../RoleAvatar.vue'

const ElAvatar = defineComponent({
  name: 'ElAvatar',
  inheritAttrs: false,
  props: { size: { type: [Number, String], default: 40 } },
  setup(props, { slots, attrs }) {
    return () => {
      const { class: cls, ...rest } = attrs
      return h(
        'span',
        { ...rest, class: ['el-avatar', cls], 'data-size': String(props.size) },
        slots.default?.(),
      )
    }
  },
})

const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon' }, slots.default?.())
  },
})

const mountAvatar = (props: { role: 'TEACHER' | 'STUDENT'; size?: number; name?: string }) => {
  return mount(RoleAvatar, {
    props,
    global: { components: { ElAvatar, ElIcon } },
  })
};

describe('components/RoleAvatar', () => {
  it('教师默认头像使用 UserFilled 图标，尺寸默认 24', () => {
    const wrapper = mountAvatar({ role: 'TEACHER' })
    const avatar = wrapper.findComponent(ElAvatar)

    expect(avatar.exists()).toBe(true)
    expect(avatar.props('size')).toBe(24)
    expect(wrapper.find('.role-avatar--teacher').exists()).toBe(true)
    expect(wrapper.find('.role-avatar--student').exists()).toBe(false)
    expect(wrapper.findComponent({ name: 'UserFilled' }).exists()).toBe(true)
    expect(wrapper.findComponent({ name: 'Avatar' }).exists()).toBe(false)
    expect(wrapper.attributes('aria-label')).toBe('教师默认头像')
  })

  it('学生默认头像使用 Avatar 图标，可自定义尺寸并带姓名标签', () => {
    const wrapper = mountAvatar({ role: 'STUDENT', size: 28, name: '张同学' })
    const avatar = wrapper.findComponent(ElAvatar)

    expect(avatar.props('size')).toBe(28)
    expect(wrapper.classes()).toContain('el-avatar')
    expect(wrapper.classes()).toContain('role-avatar--student')
    expect(wrapper.find('.role-avatar--student').exists()).toBe(true)
    expect(wrapper.find('.role-avatar--teacher').exists()).toBe(false)
    expect(wrapper.findComponent({ name: 'Avatar' }).exists()).toBe(true)
    expect(wrapper.findComponent({ name: 'UserFilled' }).exists()).toBe(false)
    expect(wrapper.attributes('aria-label')).toBe('张同学的头像')
  })

  it('姓名为空时仍渲染头像与图标，不出现首字文本', () => {
    for (const name of [undefined, '', '   ']) {
      const wrapper = mountAvatar({ role: 'STUDENT', name })
      expect(wrapper.findComponent(ElAvatar).exists()).toBe(true)
      expect(wrapper.findComponent({ name: 'Avatar' }).exists()).toBe(true)
      expect(wrapper.attributes('aria-label')).toBe('学生默认头像')
      expect(wrapper.text()).toBe('')
    }
  })
})
