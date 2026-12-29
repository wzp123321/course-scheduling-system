import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import AttentionPanel from '../components/AttentionPanel.vue'

describe('views/workbench/AttentionPanel 待办范围扩展', () => {
  it('展示历史遗留待上课、顺延待补与停课待复课计数并发出跳转事件', async () => {
    const wrapper = mount(AttentionPanel, {
      props: {
        pendingLessons: [],
        pendingCount: 0,
        missedLessons: [],
        missedCount: 0,
        todos: [],
        legacyPendingCount: 2,
        deferredPendingCount: 3,
        pausedStudentCount: 1,
      },
      global: { plugins: [ElementPlus] },
    })

    expect(wrapper.find('.att-count').text()).toBe('6 项')
    expect(wrapper.text()).toContain('历史遗留待上课')
    expect(wrapper.text()).toContain('2 节')
    expect(wrapper.text()).toContain('顺延待补')
    expect(wrapper.text()).toContain('3 节')
    expect(wrapper.text()).toContain('停课待复课')
    expect(wrapper.text()).toContain('1 人')

    for (const label of ['历史遗留待上课', '顺延待补', '停课待复课']) {
      await wrapper.findAll('button').find((b) => b.text().includes(label))!.trigger('click')
    }
    expect(wrapper.emitted('open-legacy')).toHaveLength(1)
    expect(wrapper.emitted('open-deferred')).toHaveLength(1)
    expect(wrapper.emitted('open-paused')).toHaveLength(1)
  })
})
