import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import AgentClarificationCard from '../AgentClarificationCard.vue'
import type { AgentClarificationMeta } from '@/types/agent'

const candidates = [
  { type: 'STUDENT', id: 12, label: '张三（2024级）', hint: '剩余 3 课时' },
  { type: 'STUDENT', id: 15, label: '张三（2023级）' },
]

const makeClarification = (overrides: Partial<AgentClarificationMeta> = {}): AgentClarificationMeta => {
  return {
    sourceTool: 'student.read',
    queryFingerprint: 'fp-1',
    createdAt: '2026-12-31 09:00:00',
    turnIndex: 2,
    topicGroup: 'STUDENT',
    selectionMode: 'SINGLE',
    candidates,
    ...overrides,
  }
};

const mountCard = (props: Record<string, unknown> = {}) => {
  return mount(AgentClarificationCard, {
    props: { clarification: makeClarification(), expired: false, ...props },
    global: { plugins: [ElementPlus] },
  })
};

const submitButton = (wrapper: ReturnType<typeof mountCard>) => {
  return wrapper.find('.agent-clarify-submit')
};

const isDisabled = (wrapper: ReturnType<typeof mountCard>): boolean => {
  const el = submitButton(wrapper).element as HTMLButtonElement
  return el.disabled === true || submitButton(wrapper).attributes('disabled') !== undefined
};

describe('AgentClarificationCard 单选', () => {
  it('selectionMode 为 SINGLE 或缺省时渲染单选组，空选禁用提交', () => {
    const wrapper = mountCard({ clarification: makeClarification({ selectionMode: undefined }) })
    expect(wrapper.findAll('input[type="radio"]')).toHaveLength(2)
    expect(wrapper.findAll('input[type="checkbox"]')).toHaveLength(0)
    expect(isDisabled(wrapper)).toBe(true)
    expect(wrapper.text()).toContain('仅用于澄清，不执行操作')
    expect(wrapper.text()).toContain('张三（2024级）')
    expect(wrapper.text()).toContain('剩余 3 课时')
    wrapper.unmount()
  })

  it('选中一项后可提交，emit submit 携带 ids 与 labels', async () => {
    const wrapper = mountCard()
    await wrapper.findAll('input[type="radio"]')[1].setValue(true)
    expect(isDisabled(wrapper)).toBe(false)
    await submitButton(wrapper).trigger('click')
    expect(wrapper.emitted('submit')).toHaveLength(1)
    expect(wrapper.emitted('submit')![0][0]).toEqual({ ids: [15], labels: ['张三（2023级）'] })
    wrapper.unmount()
  })

  it('单选项互斥，只提交最后选中的一项', async () => {
    const wrapper = mountCard()
    const radios = wrapper.findAll('input[type="radio"]')
    await radios[0].setValue(true)
    await radios[1].setValue(true)
    await submitButton(wrapper).trigger('click')
    expect(wrapper.emitted('submit')![0][0]).toEqual({ ids: [15], labels: ['张三（2023级）'] })
    wrapper.unmount()
  })
})

describe('AgentClarificationCard 多选', () => {
  it('selectionMode 为 MULTIPLE 时渲染复选组，空选禁用提交', () => {
    const wrapper = mountCard({ clarification: makeClarification({ selectionMode: 'MULTIPLE' }) })
    expect(wrapper.findAll('input[type="checkbox"]')).toHaveLength(2)
    expect(wrapper.findAll('input[type="radio"]')).toHaveLength(0)
    expect(isDisabled(wrapper)).toBe(true)
    expect(wrapper.text()).toContain('可多选')
    wrapper.unmount()
  })

  it('勾选多项后按候选顺序提交 ids 与 labels', async () => {
    const wrapper = mountCard({ clarification: makeClarification({ selectionMode: 'MULTIPLE' }) })
    const boxes = wrapper.findAll('input[type="checkbox"]')
    await boxes[1].setValue(true)
    expect(isDisabled(wrapper)).toBe(false)
    expect(wrapper.text()).toContain('已选 1 项')
    await boxes[0].setValue(true)
    expect(wrapper.text()).toContain('已选 2 项')
    await submitButton(wrapper).trigger('click')
    expect(wrapper.emitted('submit')![0][0]).toEqual({
      ids: [12, 15],
      labels: ['张三（2024级）', '张三（2023级）'],
    })
    wrapper.unmount()
  })
})

describe('AgentClarificationCard 过期与失败', () => {
  it('过期时展示过期提示并禁用选择与提交', async () => {
    const wrapper = mountCard({ expired: true })
    expect(wrapper.text()).toContain('候选已过期')
    expect(wrapper.text()).toContain('重新描述')
    expect(isDisabled(wrapper)).toBe(true)
    await wrapper.findAll('input[type="radio"]')[0].setValue(true)
    expect(isDisabled(wrapper)).toBe(true)
    await submitButton(wrapper).trigger('click')
    expect(wrapper.emitted('submit')).toBeUndefined()
    wrapper.unmount()
  })

  it('失败提示展示且可重试提交', async () => {
    const wrapper = mountCard({ error: '提交失败，请稍后重试' })
    expect(wrapper.find('.agent-clarify-error').text()).toContain('提交失败，请稍后重试')
    expect(submitButton(wrapper).text()).toContain('重试提交选择')
    await wrapper.findAll('input[type="radio"]')[0].setValue(true)
    await submitButton(wrapper).trigger('click')
    expect(wrapper.emitted('submit')![0][0]).toEqual({ ids: [12], labels: ['张三（2024级）'] })
    wrapper.unmount()
  })

  it('发送中禁用提交', () => {
    const wrapper = mountCard({ submitting: true })
    expect(isDisabled(wrapper)).toBe(true)
    wrapper.unmount()
  })
})
