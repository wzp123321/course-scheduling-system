import { beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import StatusTag from '../StatusTag.vue'
import { useEnumsStore } from '@/stores/enums'
import type { StatusKind } from '@/types/common'

const ElTag = defineComponent({
  name: 'ElTag',
  props: { type: String, size: String, effect: String },
  setup(props, { slots }) {
    return () => h('span', { class: ['el-tag', `el-tag--${props.type}`] }, slots.default?.())
  },
})

const mountTag = (
  props: {
    code: string
    label?: string
    kind: StatusKind
    paused?: boolean
    size?: 'large' | 'default' | 'small'
  },
  pinia = createPinia(),
) => {
  return mount(StatusTag, {
    props,
    global: { plugins: [pinia], components: { ElTag } },
  })
};

const typeOf = (wrapper: ReturnType<typeof mountTag>): string | undefined => {
  return wrapper.findComponent(ElTag).props('type') as string | undefined
};

beforeEach(() => {
  setActivePinia(createPinia())
})

describe('components/StatusTag', () => {
  it('优先后端 label（trim），空 label 回退枚举字典，再回退 code', async () => {
    const wrapper = mountTag({ code: 'PENDING', label: '  待上课（后端） ', kind: 'lesson' })
    expect(wrapper.text()).toBe('待上课（后端）')

    const enums = useEnumsStore()
    enums.dict.lessonStatus = [{ code: 'PENDING', label: '待上课' }]
    await wrapper.setProps({ label: '' })
    expect(wrapper.text()).toBe('待上课')

    enums.dict.lessonStatus = []
    await wrapper.setProps({})
    expect(wrapper.text()).toBe('PENDING')
  })

  it('课次暂停待排：PENDING + paused 取 PAUSED_PENDING 的文案与配色', () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    useEnumsStore().dict.lessonStatus = [
      { code: 'PENDING', label: '待上课' },
      { code: 'PAUSED_PENDING', label: '暂停待排', derived: true },
    ]
    const wrapper = mountTag({ code: 'PENDING', kind: 'lesson', paused: true }, pinia)
    expect(typeOf(wrapper)).toBe('warning')
    expect(wrapper.text()).toBe('暂停待排')
  })

  it('非课次 kind 的 paused 不影响取色；PENDING 仍为 primary', () => {
    const wrapper = mountTag({ code: 'PENDING', kind: 'student', paused: true })
    expect(typeOf(wrapper)).toBe('info')
    expect(wrapper.text()).toBe('PENDING')
  })

  it.each<[string, StatusKind, string]>([
    ['COMPLETED', 'lesson', 'success'],
    ['PARTIAL', 'lesson', 'warning'],
    ['CANCELLED', 'lesson', 'info'],
    ['ACTIVE', 'student', 'success'],
    ['WITHDRAWN', 'student', 'danger'],
    ['CLOSED', 'course', 'info'],
    ['PAID', 'bill', 'success'],
    ['UNPAID', 'bill', 'warning'],
    ['PENDING_REFUND', 'refund', 'warning'],
    ['REFUNDED', 'refund', 'success'],
    ['PROCESSED', 'refundPending', 'success'],
    ['UNBILLED_REFUND', 'deduction', 'danger'],
    ['PRIOR_MONTH', 'billItemType', 'warning'],
    ['UNKNOWN_CODE', 'lesson', 'info'],
  ])('配色映射 %s / %s → %s', (code, kind, expected) => {
    expect(typeOf(mountTag({ code, kind }))).toBe(expected)
  })

  it('size 默认 default，可覆盖', () => {
    expect(mountTag({ code: 'PENDING', kind: 'lesson' }).findComponent(ElTag).props('size')).toBe('default')
    expect(
      mountTag({ code: 'PENDING', kind: 'lesson', size: 'large' }).findComponent(ElTag).props('size'),
    ).toBe('large')
  })
})
