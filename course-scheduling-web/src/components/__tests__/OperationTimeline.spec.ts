import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import OperationTimeline from '../OperationTimeline.vue'
import type { OperationLogVO } from '@/types/common'

const ElTimeline = defineComponent({
  name: 'ElTimeline',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-timeline' }, slots.default?.())
  },
})

const ElTimelineItem = defineComponent({
  name: 'ElTimelineItem',
  props: { timestamp: String, placement: String },
  setup(props, { slots }) {
    return () => h('div', { class: 'el-timeline-item', 'data-timestamp': props.timestamp }, slots.default?.())
  },
})

const ElImage = defineComponent({
  name: 'ElImage',
  props: { src: String, previewSrcList: Array, initialIndex: Number, fit: String },
  setup(props) {
    return () => h('img', { src: props.src, class: 'el-image' })
  },
})

const makeLog = (overrides: Partial<OperationLogVO> = {}): OperationLogVO => {
  return {
    id: 1,
    studentId: 3,
    studentName: '学生甲',
    objectType: 'LESSON',
    objectTypeLabel: '课次',
    objectId: 7,
    action: 'LESSON_COMPLETE',
    actionLabel: '完成课次',
    fromStatus: 'PENDING',
    fromStatusLabel: '待上课',
    toStatus: 'COMPLETED',
    toStatusLabel: '已完成',
    remark: '',
    extra: null,
    attachments: [],
    actorId: 1,
    actorName: '李老师',
    sourceClient: 'web-admin',
    sourceClientLabel: '管理后台',
    traceId: null,
    createdAt: '2027-02-06 10:00:00',
    ...overrides,
  }
};

const mountTimeline = (props: { logs: OperationLogVO[]; loading?: boolean; emptyText?: string }) => {
  return mount(OperationTimeline, {
    props,
    global: {
      components: { ElTimeline, ElTimelineItem, ElImage },
      directives: {
        loading: {
          mounted(el: HTMLElement, binding: { value: unknown }) {
            el.dataset.loading = String(binding.value)
          },
        },
      },
    },
  })
};

describe('components/OperationTimeline', () => {
  it('空列表且非加载时展示空态；loading 时展示加载态不展示空态', () => {
    const empty = mountTimeline({ logs: [] })
    expect(empty.find('.empty-line').text()).toBe('暂无操作记录')
    expect(empty.find('.el-timeline').exists()).toBe(false)

    const custom = mountTimeline({ logs: [], emptyText: '还没有记录' })
    expect(custom.find('.empty-line').text()).toBe('还没有记录')

    const loading = mountTimeline({ logs: [], loading: true })
    expect(loading.find('.empty-line').exists()).toBe(false)
    expect(loading.find('.op-timeline').attributes('data-loading')).toBe('true')
  })

  it('渲染动作、对象类型、状态流转、extra 摘要、备注与操作人', () => {
    const log = makeLog({
      extra: { actualMinutes: 60, shortMinutes: 30, deductionAmount: 5000 },
      remark: '家长已确认',
    })
    const wrapper = mountTimeline({ logs: [log] })
    expect(wrapper.find('.log-title').text()).toContain('完成课次')
    expect(wrapper.find('.log-title').text()).toContain('课次')
    const descs = wrapper.findAll('.log-desc').map((d) => d.text())
    expect(descs).toEqual([
      '待上课 → 已完成',
      '实上 1 小时，少上 0.5 小时，折价 ¥50',
      '备注：家长已确认',
    ])
    expect(wrapper.find('.log-meta').text()).toBe('李老师 · 管理后台')
    expect(wrapper.find('.el-timeline-item').attributes('data-timestamp')).toBe('2027-02-06 10:00:00')
  })

  it('仅一端状态时缺失侧用 — 占位；两端都缺失不渲染状态行', () => {
    const onlyFrom = mountTimeline({
      logs: [makeLog({ fromStatusLabel: '待上课', toStatusLabel: null })],
    })
    expect(onlyFrom.findAll('.log-desc')[0].text()).toBe('待上课 → —')

    const onlyTo = mountTimeline({
      logs: [makeLog({ fromStatusLabel: null, toStatusLabel: '已完成' })],
    })
    expect(onlyTo.findAll('.log-desc')[0].text()).toBe('— → 已完成')

    const neither = mountTimeline({
      logs: [makeLog({ fromStatusLabel: null, toStatusLabel: null })],
    })
    expect(neither.findAll('.log-desc')).toHaveLength(0)
  })

  it('附件渲染为图片并携带预览列表；无备注 / extra / 附件时不渲染对应区块', () => {
    const wrapper = mountTimeline({
      logs: [
        makeLog({
          attachments: [
            { id: 1, url: '/uploads/1.jpg' },
            { id: 2, url: '/uploads/2.jpg' },
          ],
        }),
      ],
    })
    const images = wrapper.findAll('img.el-image')
    expect(images.map((img) => img.attributes('src'))).toEqual(['/uploads/1.jpg', '/uploads/2.jpg'])
    const imageComponents = wrapper.findAllComponents(ElImage)
    expect(imageComponents[0].props('previewSrcList')).toEqual(['/uploads/1.jpg', '/uploads/2.jpg'])
    expect(imageComponents[1].props('initialIndex')).toBe(1)
    expect(wrapper.find('.log-meta').exists()).toBe(true)
    expect(wrapper.findAll('.log-desc')).toHaveLength(1)
  })

  it('多条记录按传入顺序渲染', () => {
    const wrapper = mountTimeline({
      logs: [makeLog({ id: 2, actionLabel: '第二次' }), makeLog({ id: 1, actionLabel: '第一次' })],
    })
    const titles = wrapper.findAll('.log-title').map((t) => t.text())
    expect(titles[0]).toContain('第二次')
    expect(titles[1]).toContain('第一次')
    expect(wrapper.findAll('.el-timeline-item')).toHaveLength(2)
  })
})
