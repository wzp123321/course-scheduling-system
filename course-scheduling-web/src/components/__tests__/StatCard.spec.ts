import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import StatCard from '../StatCard.vue'

describe('components/StatCard', () => {
  it('渲染标签、数值、单位与脚注', () => {
    const wrapper = mount(StatCard, {
      props: { label: '本月待上', value: 12, unit: '节', foot: '含顺延 2 节' },
    })
    expect(wrapper.find('.stat-label').text()).toBe('本月待上')
    expect(wrapper.find('.stat-value').text()).toContain('12')
    expect(wrapper.find('small').text()).toBe('节')
    expect(wrapper.find('.stat-foot').text()).toBe('含顺延 2 节')
  })

  it('未传 unit / foot 时不渲染单位与脚注', () => {
    const wrapper = mount(StatCard, { props: { label: '实收', value: '¥1,200' } })
    expect(wrapper.find('small').exists()).toBe(false)
    expect(wrapper.find('.stat-foot').exists()).toBe(false)
    expect(wrapper.find('.stat-value').text()).toBe('¥1,200')
  })

  it('accent 映射为数值区样式类，default 不追加类', () => {
    const cases: Array<[string, 'success' | 'warning' | 'danger' | 'default', string | undefined]> = [
      ['success', 'success', 'stat-success'],
      ['warning', 'warning', 'stat-warning'],
      ['danger', 'danger', 'danger-text'],
      ['default', 'default', undefined],
    ]
    for (const [, accent, expected] of cases) {
      const wrapper = mount(StatCard, { props: { label: 'x', value: 1, accent } })
      const classes = wrapper.find('.stat-value').classes()
      if (expected) expect(classes).toContain(expected)
      else expect(classes).toEqual(['stat-value'])
    }
  })
})
