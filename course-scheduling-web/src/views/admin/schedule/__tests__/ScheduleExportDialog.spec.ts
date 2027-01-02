import { describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { mount } from '@vue/test-utils'
import ScheduleExportDialog from '../ScheduleExportDialog.vue'
import type { ScheduleExportLesson, ScheduleExportStudent } from '../scheduleExport'

const lesson: ScheduleExportLesson = {
  date: '2027-02-06',
  weekdayLabel: '周六',
  slotName: '上午',
  slotStart: '09:00',
  slotEnd: '10:30',
  subjectName: '语文',
  statusLabel: '待上课',
  kind: 'regular',
  kindLabel: '常规排课',
  draft: false,
  conflict: false,
  note: '',
}

const students: ScheduleExportStudent[] = [
  { id: 3, name: '张伟', gradeLabel: '高一', lessons: [lesson, { ...lesson, draft: true, kind: 'added', kindLabel: '新增', note: '未保存草稿' }] },
  { id: 4, name: '李娜', gradeLabel: '高二', lessons: [] },
  { id: 5, name: '王芳', gradeLabel: '高三', lessons: [{ ...lesson, date: '2027-02-07', weekdayLabel: '周日' }] },
]

const ElDialogStub = defineComponent({
  name: 'ElDialog',
  props: { modelValue: Boolean, title: String },
  emits: ['update:modelValue'],
  setup: (_, { slots }) => () =>
    h('div', { class: 'dialog-stub' }, [slots.default?.(), h('div', { class: 'footer-stub' }, slots.footer?.())]),
})

const ElInputStub = defineComponent({
  name: 'ElInput',
  props: { modelValue: String },
  emits: ['update:modelValue'],
  setup: (_, { slots }) => () => h('div', { class: 'input-stub' }, slots.prefix?.()),
})

const ElButtonStub = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean, type: String, link: Boolean },
  emits: ['click'],
  setup: (_, { slots, emit }) => () =>
    h('button', { class: 'button-stub', onClick: () => emit('click') }, slots.default?.()),
})

const ElCheckboxGroupStub = defineComponent({
  name: 'ElCheckboxGroup',
  props: { modelValue: { type: Array, default: () => [] } },
  emits: ['update:modelValue'],
  setup: (_, { slots }) => () => h('div', { class: 'checkbox-group-stub' }, slots.default?.()),
})

const ElCheckboxStub = defineComponent({
  name: 'ElCheckbox',
  props: { value: Number, modelValue: Boolean },
  setup: (props, { slots }) => () => h('label', { class: 'checkbox-stub', 'data-value': props.value }, slots.default?.()),
})

const ElRadioGroupStub = defineComponent({
  name: 'ElRadioGroup',
  props: { modelValue: String },
  emits: ['update:modelValue'],
  setup: (_, { slots }) => () => h('div', { class: 'radio-group-stub' }, slots.default?.()),
})

const ElRadioStub = defineComponent({
  name: 'ElRadio',
  props: { value: String },
  setup: (_, { slots }) => () => h('label', { class: 'radio-stub' }, slots.default?.()),
})

const ElEmptyStub = defineComponent({
  name: 'ElEmpty',
  props: { description: String },
  setup: (props) => () => h('div', { class: 'empty-stub' }, props.description),
})

const ElIconStub = defineComponent({
  name: 'ElIcon',
  setup: (_, { slots }) => () => h('span', { class: 'icon-stub' }, slots.default?.()),
})

const mountDialog = async (props: Partial<InstanceType<typeof ScheduleExportDialog>['$props']> = {}) => {
  const wrapper = mount(ScheduleExportDialog, {
    props: {
      modelValue: true,
      students,
      month: '2027-02',
      subjectName: '语文',
      loading: false,
      ...props,
    },
    global: {
      stubs: {
        ElDialog: ElDialogStub,
        ElInput: ElInputStub,
        ElButton: ElButtonStub,
        ElCheckboxGroup: ElCheckboxGroupStub,
        ElCheckbox: ElCheckboxStub,
        ElRadioGroup: ElRadioGroupStub,
        ElRadio: ElRadioStub,
        ElEmpty: ElEmptyStub,
        ElIcon: ElIconStub,
      },
    },
  })
  await nextTick()
  return wrapper
};

const buttonByText = (wrapper: Awaited<ReturnType<typeof mountDialog>>, text: string) => {
  const button = wrapper.findAllComponents(ElButtonStub).find((item) => item.text().includes(text))
  if (!button) throw new Error(`未找到按钮：${text}`)
  return button
};

describe('schedule/ScheduleExportDialog', () => {
  it('初始不选中任何学生，不能直接导出；搜索、全选结果后按人数与课次汇总', async () => {
    const wrapper = await mountDialog()
    expect(wrapper.findAllComponents(ElCheckboxStub)).toHaveLength(3)
    expect(buttonByText(wrapper, '导出 Excel').props('disabled')).toBe(true)

    wrapper.findComponent(ElInputStub).vm.$emit('update:modelValue', '高二')
    await nextTick()
    expect(wrapper.findAllComponents(ElCheckboxStub)).toHaveLength(1)
    expect(wrapper.text()).toContain('李娜')
    expect(wrapper.text()).not.toContain('张伟')

    await buttonByText(wrapper, '全选结果').trigger('click')
    await nextTick()
    expect(wrapper.findComponent(ElCheckboxGroupStub).props('modelValue')).toEqual([4])
    expect(wrapper.text()).toContain('已选 1 人')
    expect(wrapper.text()).toContain('共 0 节')
    expect(buttonByText(wrapper, '导出 Excel').props('disabled')).toBe(false)

    // 清空搜索后“全选”会追加当前未选中的学生，而不是覆盖已有勾选。
    wrapper.findComponent(ElInputStub).vm.$emit('update:modelValue', '')
    await nextTick()
    await buttonByText(wrapper, '全选').trigger('click')
    await nextTick()
    expect(wrapper.findComponent(ElCheckboxGroupStub).props('modelValue')).toEqual([4, 3, 5])
    expect(wrapper.text()).toContain('已选 3 人')
    expect(wrapper.text()).toContain('共 3 节')
    expect(wrapper.text()).toContain('含 1 项未保存草稿')

    await buttonByText(wrapper, '清空').trigger('click')
    await nextTick()
    expect(wrapper.findComponent(ElCheckboxGroupStub).props('modelValue')).toEqual([])
    wrapper.unmount()
  })

  it('可切换为 PNG，并只提交当前勾选学生；生成中禁用关闭', async () => {
    const wrapper = await mountDialog()
    wrapper.findComponent(ElCheckboxGroupStub).vm.$emit('update:modelValue', [3, 5])
    wrapper.findComponent(ElRadioGroupStub).vm.$emit('update:modelValue', 'png')
    await nextTick()
    expect(wrapper.text()).toContain('已选 2 人')
    expect(wrapper.text()).toContain('共 3 节')
    expect(wrapper.text()).toContain('含 1 项未保存草稿')

    const submit = buttonByText(wrapper, '生成图片')
    await submit.trigger('click')
    expect(wrapper.emitted('export')).toEqual([[{ studentIds: [3, 5], format: 'png' }]])

    await wrapper.setProps({ loading: true })
    wrapper.findComponent(ElDialogStub).vm.$emit('update:modelValue', false)
    await nextTick()
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(buttonByText(wrapper, '正在生成').props('loading')).toBe(true)
    wrapper.unmount()
  })
})
