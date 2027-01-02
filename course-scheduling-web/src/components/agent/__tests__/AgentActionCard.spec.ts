import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import AgentActionCard from '../AgentActionCard.vue'
import AgentGuideCard from '../AgentGuideCard.vue'
import { ElTableColumnStub, ElTableStub } from './epTableStubs'
import type { AgentActionVO, AgentGuideLinkVO } from '@/types/agent'

const ElButton = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean, type: String, size: String, text: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        { disabled: props.disabled, onClick: (e: Event) => !props.disabled && emit('click', e) },
        slots.default?.(),
      )
  },
})

const makeAction = (overrides: Partial<AgentActionVO> = {}): AgentActionVO => {
  return {
    id: 11,
    runId: 77,
    conversationId: 55,
    area: 'admin',
    mode: 'EXECUTABLE',
    kind: 'LESSON_COMPLETE',
    kindLabel: '完成课次',
    targetType: 'LESSON',
    targetId: 9,
    status: 'PROPOSED',
    revision: 'rev-1',
    impactDigest: 'digest-1',
    traceId: 'trace-1',
    preview: {
      title: '完成课次：张伟 · 语文',
      summary: '将把 2027-02-06 09:00 的课次标记为已完成',
      targetType: 'LESSON',
      targetId: 9,
      targetLabel: '张伟 · 2027-02-06 · 上午',
      changes: [{ field: 'status', label: '状态', before: '待上课', after: '已完成' }],
      impacts: [
        {
          type: 'BILL',
          label: '收费单',
          description: '将补计 1 节到 2027-02 收费单',
          studentId: 3,
          studentName: '张伟',
          month: '2027-02',
          count: 1,
          amountCents: 20000,
        },
      ],
      warnings: ['请确认实际已上课'],
      schedule: null,
      lesson: {
        lessonId: 9,
        studentId: 3,
        studentName: '张伟',
        subjectName: '语文',
        date: '2027-02-06',
        slotName: '上午',
        beforeStatus: 'PENDING',
        beforeStatusLabel: '待上课',
        afterStatus: 'COMPLETED',
        afterStatusLabel: '已完成',
        plannedMinutes: 90,
        actualMinutes: 90,
        shortMinutes: null,
        unitPrice: 20000,
        deductionAmount: null,
        warnings: [],
      },
      bill: null,
      guide: null,
    },
    result: null,
    errorCode: null,
    errorMessage: null,
    expiresAt: '2099-01-01 00:00:00',
    confirmedAt: null,
    executedAt: null,
    createdAt: '2027-02-06 08:00:00',
    ...overrides,
  }
};

const mountCard = (action: AgentActionVO, props: Record<string, unknown> = {}, extra = {}) => {
  return mount(AgentActionCard, {
    props: { action, confirmPhase: 'idle', cancelPhase: 'idle', ...props },
    global: {
      plugins: [ElementPlus],
      components: {
        'el-button': ElButton,
        'el-table': ElTableStub,
        'el-table-column': ElTableColumnStub,
      },
      ...extra,
    },
  })
};

describe('AgentActionCard 可执行动作卡', () => {
  it('挂载不会自动 emit confirm；展示预览的变更/影响/提醒与服务端金额', () => {
    const wrapper = mountCard(makeAction())
    expect(wrapper.emitted('confirm')).toBeUndefined()
    const text = wrapper.text()
    expect(text).toContain('完成课次：张伟 · 语文')
    expect(text).toContain('待上课 → 已完成')
    expect(text).toContain('¥200')
    expect(text).toContain('请确认实际已上课')
    expect(wrapper.findAll('button').filter((b) => b.text().includes('确认执行'))).toHaveLength(1)
  })

  it('只有点击“确认执行”才 emit confirm；同一瞬间连点只提交一次', async () => {
    const wrapper = mountCard(makeAction())
    const btn = wrapper.find('.agent-confirm-btn')
    await btn.trigger('click')
    await btn.trigger('click')
    expect(wrapper.emitted('confirm')).toEqual([[11]])
    expect(wrapper.emitted('cancel')).toBeUndefined()
  })

  it('submitting / uncertain 阶段按钮禁用，不能重试也不能再次确认', async () => {
    const submitting = mountCard(makeAction(), { confirmPhase: 'submitting' })
    expect(submitting.find('.agent-confirm-btn').attributes('disabled')).toBeDefined()
    await submitting.find('.agent-confirm-btn').trigger('click')
    expect(submitting.emitted('confirm')).toBeUndefined()

    const uncertain = mountCard(makeAction(), { confirmPhase: 'uncertain', cancelPhase: 'uncertain' })
    expect(uncertain.find('.agent-confirm-btn').attributes('disabled')).toBeDefined()
    expect(uncertain.text()).toContain('确认结果暂未确定，正在核对')
    expect(uncertain.find('.agent-retry-confirm-btn').exists()).toBe(false)
    await uncertain.find('.agent-confirm-btn').trigger('click')
    expect(uncertain.emitted('confirm')).toBeUndefined()
  })

  it('只有明确 42408 的 retryable 才出现“重试同一动作”，点击 emit retry-confirm', async () => {
    const wrapper = mountCard(makeAction(), { confirmPhase: 'retryable' })
    expect(wrapper.find('.agent-confirm-btn').exists()).toBe(false)
    const btn = wrapper.find('.agent-retry-confirm-btn')
    expect(btn.text()).toBe('重试同一动作')
    await btn.trigger('click')
    expect(wrapper.emitted('retry-confirm')).toEqual([[11]])
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })

  it('动作过期（前端按东八区时间判断）后不显示确认/取消按钮、也不能 emit', async () => {
    const wrapper = mountCard(makeAction({ expiresAt: '2027-02-06 09:00:00' }), {
      nowMs: Date.UTC(2027, 1, 6, 1, 0, 1),
    })
    expect(wrapper.text()).toContain('动作已过期，未写入')
    expect(wrapper.find('.agent-confirm-btn').exists()).toBe(false)
    expect(wrapper.find('.agent-cancel-btn').exists()).toBe(false)
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })

  it('终态展示服务端 result 原文，不提供确认/取消；刷新按钮 emit reload-page', async () => {
    const action = makeAction({
      status: 'SUCCEEDED',
      result: {
        summary: '课次已标记完成，收费单已补计 1 节',
        fields: [{ label: '课次状态', value: '已完成' }],
        objects: [{ type: 'LESSON', id: 9, label: '张伟 · 语文' }],
        schedule: null,
      },
    })
    const wrapper = mountCard(action)
    expect(wrapper.text()).toContain('课次已标记完成，收费单已补计 1 节')
    expect(wrapper.text()).toContain('课次状态：已完成')
    expect(wrapper.text()).toContain('张伟 · 语文（LESSON #9）')
    expect(wrapper.find('.agent-confirm-btn').exists()).toBe(false)
    expect(wrapper.find('.agent-cancel-btn').exists()).toBe(false)
    await wrapper.find('.agent-reload-page-btn').trigger('click')
    expect(wrapper.emitted('reload-page')).toHaveLength(1)
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })

  it('排课预览冲突使用 AgentOccupantVO.date', () => {
    const action = makeAction({
      preview: {
        ...makeAction().preview!,
        schedule: {
          subjectId: 1,
          subjectName: '语文',
          month: '2027-02',
          items: [],
          conflicts: [
            {
              clientId: 'preview-c1',
              type: 'ADD',
              lessonId: null,
              originLessonId: null,
              date: '2027-02-06',
              slotId: 2,
              studentId: 3,
              reason: 'SLOT_OCCUPIED',
              reasonLabel: '时段已被占用',
              occupant: {
                studentId: 5,
                studentName: '李雷',
                lessonId: 12,
                date: '2027-02-06',
                slotId: 2,
                slotName: '上午',
                startTime: '09:00',
                endTime: '10:30',
              },
            },
          ],
          affectedBillMonths: [],
        },
      },
    })
    const wrapper = mountCard(action)
    expect(wrapper.text()).toContain('占用：李雷 2027-02-06 上午')
  })

  it('排课保存结果的冲突占用使用 ConflictOccupantVO.lessonDate，并展示完整保存结果', () => {
    const action = makeAction({
      status: 'PARTIAL',
      result: {
        summary: '排课已保存，部分冲突未写入',
        fields: [{ label: '已保存', value: '1 节' }],
        objects: [],
        schedule: {
          saved: [{ clientId: 'c1', type: 'ADD', lessonId: null, newLessonId: 101, originLessonId: null }],
          conflicts: [
            {
              clientId: 'c2',
              type: 'MOVE',
              lessonId: 5,
              originLessonId: null,
              date: '2027-02-07',
              slotId: 3,
              studentId: 4,
              reason: 'SLOT_OCCUPIED',
              reasonLabel: '时段已被占用',
              occupant: {
                studentId: 5,
                studentName: '李雷',
                lessonId: 12,
                lessonDate: '2027-02-07',
                slotId: 3,
                slotName: '下午',
                slotStart: '14:00',
                slotEnd: '15:30',
              },
            },
          ],
          bills: [
            {
              billId: 7,
              studentId: 3,
              studentName: '张伟',
              month: '2027-02',
              action: 'CREATE',
              actionLabel: '新建',
              totalAmount: 20000,
              status: 'UNPAID',
            },
          ],
          deferredSummary: {
            totalCount: 1,
            placedCount: 0,
            leftCount: 1,
            items: [
              {
                originLessonId: 8,
                studentId: 3,
                studentName: '张伟',
                subjectId: 1,
                subjectName: '语文',
                sourceMonth: '2027-01',
                outcome: 'LEFT',
                reason: 'UNPLACED',
                reasonLabel: '未排入',
                newLessonId: null,
                date: null,
                slotId: null,
              },
            ],
          },
        },
      },
    })
    const wrapper = mountCard(action)
    const text = wrapper.text()
    expect(text).toContain('部分已保存、部分未保存')
    expect(text).toContain('已保存（1）')
    expect(text).toContain('冲突 / 未保存（1）')
    expect(text).toContain('时段已被占用 · 占用：李雷 2027-02-07 下午')
    expect(text).toContain('张伟 · 2027-02 · 新建 · ¥200 · UNPAID')
    expect(text).toContain('顺延待补：共 1，已排 0，剩余 1')
    expect(text).toContain('张伟 · 2027-01 · 未排入')
    expect(text).not.toContain('undefined')
    expect(wrapper.find('.agent-confirm-btn').exists()).toBe(false)
    expect(wrapper.find('.agent-cancel-btn').exists()).toBe(false)
  })

  it('FAILED/STALE 终态只展示服务端错误或固定说明，无操作按钮', async () => {
    const wrapper = mountCard(
      makeAction({ status: 'FAILED', errorCode: '42207', errorMessage: '该课次当前状态不允许完成' }),
    )
    expect(wrapper.text()).toContain('该课次当前状态不允许完成')
    expect(wrapper.find('.agent-confirm-btn').exists()).toBe(false)
    expect(wrapper.emitted('confirm')).toBeUndefined()

    const stale = mountCard(makeAction({ status: 'STALE' }))
    expect(stale.text()).toContain('预览影响已变化，未写入')
    expect(stale.find('.agent-confirm-btn').exists()).toBe(false)
    expect(stale.emitted('confirm')).toBeUndefined()

    const cancelled = mountCard(makeAction({ status: 'CANCELLED' }))
    expect(cancelled.text()).toContain('已取消，未写入')
  })

  it('取消按钮 emit cancel，不触发 confirm', async () => {
    const wrapper = mountCard(makeAction())
    await wrapper.find('.agent-cancel-btn').trigger('click')
    expect(wrapper.emitted('cancel')).toEqual([[11]])
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })
})

const guideLink = (overrides: Partial<AgentGuideLinkVO> = {}): AgentGuideLinkVO => {
  return {
    targetArea: 'admin',
    intent: 'STUDENT_PAUSE',
    route: '/admin/students',
    query: { intent: 'pause', studentId: '18' },
    objectType: 'STUDENT',
    objectId: 18,
    label: '去学生管理办理',
    ...overrides,
  }
};

const makeGuided = (link: AgentGuideLinkVO): AgentActionVO => {
  return makeAction({
    id: 21,
    mode: 'GUIDED',
    status: 'GUIDE_ONLY',
    preview: {
      ...makeAction().preview!,
      title: '学生暂停仅支持原页面办理',
      guide: { summary: '请在学生管理页打开该学生的“更多 → 暂停”', links: [link] },
    },
  })
};

describe('AgentGuideCard 引导卡', () => {
  it('只展示引导链接，没有任何确认/取消按钮；点击合法链接只 emit open-guide', async () => {
    const wrapper = mount(AgentGuideCard, {
      props: { action: makeGuided(guideLink()) },
      global: { plugins: [ElementPlus], components: { 'el-button': ElButton } },
    })
    expect(wrapper.findAll('button').map((b) => b.text())).toEqual(['去学生管理办理'])
    expect(wrapper.text()).toContain('助手不会代为办理')
    await wrapper.find('.agent-guide-link-btn').trigger('click')
    expect(wrapper.emitted('open-guide')).toEqual([[guideLink()]])
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })

  it('不安全/跨域的引导链接被拒绝：不 emit open-guide，显示错误', async () => {
    const bad = guideLink({ route: 'https://evil.example/admin/students' })
    const wrapper = mount(AgentGuideCard, {
      props: { action: makeGuided(bad) },
      global: { plugins: [ElementPlus], components: { 'el-button': ElButton } },
    })
    await wrapper.find('.agent-guide-link-btn').trigger('click')
    expect(wrapper.emitted('open-guide')).toBeUndefined()
    expect(wrapper.text()).toContain('引导链接无效')
  })

  it('白名单外的额外 query 或未知 intent 同样被拒绝', async () => {
    const extraQuery = guideLink({ query: { intent: 'pause', studentId: '18', keyword: '张' } })
    const first = mount(AgentGuideCard, {
      props: { action: makeGuided(extraQuery) },
      global: { plugins: [ElementPlus], components: { 'el-button': ElButton } },
    })
    await first.find('.agent-guide-link-btn').trigger('click')
    expect(first.emitted('open-guide')).toBeUndefined()
    expect(first.text()).toContain('引导链接无效')

    const unknownIntent = guideLink({ intent: 'DROP_STUDENT' as AgentGuideLinkVO['intent'] })
    const second = mount(AgentGuideCard, {
      props: { action: makeGuided(unknownIntent) },
      global: { plugins: [ElementPlus], components: { 'el-button': ElButton } },
    })
    await second.find('.agent-guide-link-btn').trigger('click')
    expect(second.emitted('open-guide')).toBeUndefined()
    expect(second.text()).toContain('引导链接无效')
  })
})
