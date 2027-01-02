import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { mount } from '@vue/test-utils'

const elMessage = vi.hoisted(() => ({ warning: vi.fn(), error: vi.fn(), success: vi.fn(), info: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

vi.mock('@/components/ImageUpload.vue', async () => {
  const { defineComponent: define, h: createElement } = await import('vue')
  const stub = define({
    name: 'ImageUpload',
    props: { modelValue: { type: Array, default: () => [] }, limit: Number, disabled: Boolean },
    emits: ['update:modelValue'],
    setup() {
      return () => createElement('div', { class: 'image-upload-stub' })
    },
  })
  return { default: stub }
})

import OpConfirmDialog from '../OpConfirmDialog.vue'
import type { UploadResultVO } from '@/types/common'

const ElDialog = defineComponent({
  name: 'ElDialog',
  props: {
    modelValue: Boolean,
    title: String,
    width: String,
    closeOnClickModal: Boolean,
    closeOnPressEscape: Boolean,
    showClose: Boolean,
  },
  emits: ['update:modelValue'],
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'el-dialog' }, [
        h('div', { class: 'el-dialog-title' }, props.title),
        props.modelValue
          ? h('div', { class: 'el-dialog-body' }, [slots.default?.(), h('div', { class: 'el-dialog-footer' }, slots.footer?.())])
          : null,
      ])
  },
})

const ElForm = defineComponent({
  name: 'ElForm',
  props: { labelPosition: String },
  setup(_, { slots }) {
    return () => h('form', {}, slots.default?.())
  },
})

const ElFormItem = defineComponent({
  name: 'ElFormItem',
  props: { label: String },
  setup(props, { slots }) {
    return () => h('div', { class: 'el-form-item' }, [h('label', {}, props.label), slots.default?.()])
  },
})

const ElInput = defineComponent({
  name: 'ElInput',
  props: {
    modelValue: String,
    type: String,
    rows: Number,
    maxlength: Number,
    showWordLimit: Boolean,
    placeholder: String,
  },
  emits: ['update:modelValue'],
  setup(props, { emit }) {
    return () =>
      h('textarea', {
        class: 'el-input',
        value: props.modelValue,
        maxlength: props.maxlength,
        placeholder: props.placeholder,
        onInput: (e: Event) => emit('update:modelValue', (e.target as HTMLTextAreaElement).value),
      })
  },
})

const ElButton = defineComponent({
  name: 'ElButton',
  props: { type: String, loading: Boolean, disabled: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        {
          class: 'el-button',
          disabled: props.disabled,
          'data-type': props.type,
          'data-loading': String(props.loading),
          onClick: () => emit('click'),
        },
        slots.default?.(),
      )
  },
})

const mountDialog = (props: Record<string, unknown> = {}) => {
  return mount(OpConfirmDialog, {
    props: { modelValue: true, title: '标记已收', ...props },
    global: { components: { ElDialog, ElForm, ElFormItem, ElInput, ElButton } },
  })
};

const attachment = (id: number): UploadResultVO => ({
  id,
  url: `/uploads/${id}.jpg`,
  originalName: `${id}.jpg`,
  sizeBytes: 1024,
})

beforeEach(() => {
  elMessage.warning.mockClear()
})

describe('components/OpConfirmDialog 渲染', () => {
  it('渲染标题、提示与默认文案，备注默认选填、图片上限 3', () => {
    const wrapper = mountDialog({ hint: '确认后不可撤销' })
    expect(wrapper.find('.el-dialog-title').text()).toBe('标记已收')
    expect(wrapper.find('.op-confirm-hint').text()).toBe('确认后不可撤销')
    expect(wrapper.text()).toContain('备注（选填）')
    const image = wrapper.findComponent({ name: 'ImageUpload' })
    expect(image.props('limit')).toBe(3)
    expect(image.props('disabled')).toBe(false)

    const wrapper2 = mountDialog({ requireRemark: true, hint: '' })
    expect(wrapper2.text()).toContain('备注（必填）')
    expect(wrapper2.find('.op-confirm-hint').exists()).toBe(false)
  })

  it('自定义 okText / cancelText / width / danger', () => {
    const wrapper = mountDialog({ okText: '确认退课', cancelText: '再想想', width: '520px', danger: true })
    const buttons = wrapper.findAll('button')
    expect(buttons.map((b) => b.text())).toEqual(['再想想', '确认退课'])
    expect(buttons[1].attributes('data-type')).toBe('danger')
    expect(wrapper.findComponent(ElDialog).props('width')).toBe('520px')
  })

  it('备注 maxlength 可配置并透传给输入框', () => {
    const wrapper = mountDialog({ remarkMaxlength: 200, maxImages: 5 })
    expect(wrapper.find('textarea').attributes('maxlength')).toBe('200')
    expect(wrapper.findComponent({ name: 'ImageUpload' }).props('limit')).toBe(5)
  })
})

describe('components/OpConfirmDialog 确认载荷', () => {
  it('无备注无图片：确认 emit 空载荷，备注按 trim 处理', async () => {
    const wrapper = mountDialog()
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('confirm')).toEqual([
      [{ remark: '', attachments: [], attachmentIds: [] }],
    ])

    await wrapper.find('textarea').setValue('  重新标记  ')
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('confirm')?.[1]).toEqual([
      { remark: '重新标记', attachments: [], attachmentIds: [] },
    ])
  })

  it('携带图片时回传副本、attachmentIds 与 trim 后备注', async () => {
    const wrapper = mountDialog()
    const image = wrapper.findComponent({ name: 'ImageUpload' })
    image.vm.$emit('update:modelValue', [attachment(1), attachment(2)])
    await nextTick()
    await wrapper.find('textarea').setValue(' 已收款 ')
    await wrapper.findAll('button')[1].trigger('click')

    const payload = wrapper.emitted('confirm')?.[0]?.[0] as {
      remark: string
      attachments: UploadResultVO[]
      attachmentIds: number[]
    }
    expect(payload.remark).toBe('已收款')
    expect(payload.attachmentIds).toEqual([1, 2])
    expect(payload.attachments).toEqual([attachment(1), attachment(2)])
    expect(payload.attachments[0]).not.toBe(attachment(1))
  })

  it('requireRemark 时纯空白备注被拦截并提示，不 emit；填写后可提交', async () => {
    const wrapper = mountDialog({ requireRemark: true })
    await wrapper.find('textarea').setValue('   ')
    await wrapper.findAll('button')[1].trigger('click')
    expect(elMessage.warning).toHaveBeenCalledWith('请填写备注')
    expect(wrapper.emitted('confirm')).toBeUndefined()

    await wrapper.find('textarea').setValue('已核对')
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('confirm')).toHaveLength(1)
  })

  it('取消只 emit update:modelValue=false，不触发 confirm', async () => {
    const wrapper = mountDialog()
    await wrapper.findAll('button')[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([[false]])
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })

  it('loading 中禁用按钮并忽略确认 / 取消 / 关闭事件', async () => {
    const wrapper = mountDialog({ loading: true })
    expect(wrapper.findComponent(ElDialog).props('showClose')).toBe(false)
    expect(wrapper.findComponent(ElDialog).props('closeOnClickModal')).toBe(false)
    expect(wrapper.findComponent(ElDialog).props('closeOnPressEscape')).toBe(false)
    const buttons = wrapper.findAll('button')
    expect(buttons[0].attributes('disabled')).toBeDefined()
    expect(buttons[1].attributes('data-loading')).toBe('true')

    await buttons[0].trigger('click')
    await buttons[1].trigger('click')
    wrapper.findComponent(ElDialog).vm.$emit('update:modelValue', false)
    await nextTick()
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.emitted('confirm')).toBeUndefined()
  })

  it('非 loading 时关闭弹窗事件正常上抛', async () => {
    const wrapper = mountDialog()
    wrapper.findComponent(ElDialog).vm.$emit('update:modelValue', false)
    await nextTick()
    expect(wrapper.emitted('update:modelValue')).toEqual([[false]])
  })
})

describe('components/OpConfirmDialog 重新打开重置', () => {
  it('再次打开时清空备注与图片', async () => {
    const wrapper = mountDialog()
    await wrapper.find('textarea').setValue('旧备注')
    wrapper.findComponent({ name: 'ImageUpload' }).vm.$emit('update:modelValue', [attachment(9)])
    await nextTick()

    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    expect((wrapper.find('textarea').element as HTMLTextAreaElement).value).toBe('')
    expect(wrapper.findComponent({ name: 'ImageUpload' }).props('modelValue')).toEqual([])
  })
})
