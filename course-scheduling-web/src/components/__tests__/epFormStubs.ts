import { defineComponent, h } from 'vue'

/**
 * jsdom 环境下真实 Element Plus 表单校验不注册字段（el-form validate 恒通过），
 * 测试用轻量替身按 el-form 的 `rules` 与 `model` 真跑规则：validate 按约定返回 Promise<true> / reject，
 * el-form-item 渲染 `label` 与 `error`，el-input 双向绑定并触发 input 事件。
 */
type Rule = {
  required?: boolean
  message?: string
  validator?: (rule: unknown, value: unknown, callback: (error?: Error) => void) => void
}

const checkRules = (rules: Record<string, Rule[]> | undefined, model: Record<string, unknown>): string[] => {
  const errors: string[] = []
  for (const [field, list] of Object.entries(rules ?? {})) {
    for (const rule of list ?? []) {
      if (typeof rule.validator === 'function') {
        let message = ''
        rule.validator({}, model[field], (error?: Error) => {
          if (error) message = error.message
        })
        if (message) {
          errors.push(message)
          break
        }
      } else if (rule.required && String(model[field] ?? '').trim() === '') {
        errors.push(rule.message ?? `${field} 必填`)
        break
      }
    }
  }
  return errors
};

export const ElFormStub = defineComponent({
  name: 'ElForm',
  props: {
    model: { type: Object, default: () => ({}) },
    rules: { type: Object, default: () => ({}) },
  },
  setup(props, { slots, expose }) {
    expose({
      validate: () => {
        const errors = checkRules(
          props.rules as Record<string, Rule[]>,
          props.model as Record<string, unknown>,
        )
        return errors.length ? Promise.reject(new Error(errors.join('; '))) : Promise.resolve(true)
      },
      clearValidate: () => undefined,
    })
    return () => h('form', { onSubmit: (e: Event) => e.preventDefault() }, slots.default?.())
  },
})

export const ElFormItemStub = defineComponent({
  name: 'ElFormItem',
  props: { label: String, prop: String, error: String, required: Boolean },
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'el-form-item' }, [
        props.label ? h('label', {}, props.label) : null,
        slots.default?.(),
        props.error ? h('div', { class: 'el-form-item__error' }, props.error) : null,
      ])
  },
})

export const ElInputStub = defineComponent({
  name: 'ElInput',
  props: {
    modelValue: { type: [String, Number], default: '' },
    placeholder: String,
    type: String,
    maxlength: [String, Number],
    disabled: Boolean,
  },
  emits: ['update:modelValue', 'input', 'change'],
  setup(props, { emit }) {
    return () =>
      h('input', {
        class: 'el-input-stub',
        value: props.modelValue,
        placeholder: props.placeholder,
        maxlength: props.maxlength,
        disabled: props.disabled,
        onInput: (e: Event) => {
          const value = (e.target as HTMLInputElement).value
          emit('update:modelValue', value)
          emit('input', value)
        },
      })
  },
})

export const ElButtonStub = defineComponent({
  name: 'ElButton',
  props: { type: String, loading: Boolean, disabled: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        {
          disabled: props.disabled || props.loading,
          'data-type': props.type,
          onClick: (e: MouseEvent) => emit('click', e),
        },
        slots.default?.(),
      )
  },
})

/** 简易对话框替身：modelValue=true 时渲染标题、默认插槽与 footer 插槽 */
export const ElDialogStub = defineComponent({
  name: 'ElDialog',
  props: { modelValue: Boolean, title: String, width: String },
  emits: ['update:modelValue'],
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'el-dialog-stub' }, [
        h('div', { class: 'el-dialog-title' }, props.title ?? ''),
        props.modelValue
          ? h('div', { class: 'el-dialog-body' }, [slots.default?.(), h('div', { class: 'el-dialog-footer' }, slots.footer?.())])
          : null,
      ])
  },
})

export const ElAlertStub = defineComponent({
  name: 'ElAlert',
  props: { title: String, description: String, type: String },
  setup(props, { slots }) {
    return () => h('div', { class: 'el-alert-stub' }, [props.title, props.description, slots.default?.()])
  },
})

export const ElSelectStub = defineComponent({
  name: 'ElSelect',
  props: { modelValue: { type: [String, Number, null], default: null }, disabled: Boolean, placeholder: String },
  emits: ['update:modelValue', 'change'],
  setup(props, { slots }) {
    return () => h('div', { class: 'el-select-stub', 'data-disabled': String(!!props.disabled) }, slots.default?.())
  },
})

export const ElOptionStub = defineComponent({
  name: 'ElOption',
  props: { label: String, value: [String, Number] },
  setup(props) {
    return () => h('span', { class: 'el-option-stub' }, props.label ?? '')
  },
})

export const ElInputNumberStub = defineComponent({
  name: 'ElInputNumber',
  props: {
    modelValue: { type: [Number, null], default: undefined },
    min: Number,
    max: Number,
    disabled: Boolean,
  },
  emits: ['update:modelValue'],
  setup(props, { emit }) {
    return () =>
      h('input', {
        class: 'el-input-number-stub',
        type: 'number',
        value: props.modelValue ?? '',
        disabled: props.disabled,
        onInput: (e: Event) => {
          const raw = (e.target as HTMLInputElement).value
          emit('update:modelValue', raw === '' ? undefined : Number(raw))
        },
      })
  },
})

export const ElUploadStub = defineComponent({
  name: 'ElUpload',
  props: { disabled: Boolean },
  emits: ['change'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-upload-stub' }, [slots.default?.(), slots.tip?.()])
  },
})

export const ElIconStub = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', { class: 'el-icon-stub' }, slots.default?.())
  },
})

export const ElRowStub = defineComponent({
  name: 'ElRow',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-row-stub' }, slots.default?.())
  },
})

export const ElColStub = defineComponent({
  name: 'ElCol',
  setup(_, { slots }) {
    return () => h('div', { class: 'el-col-stub' }, slots.default?.())
  },
})

export const ElDatePickerStub = defineComponent({
  name: 'ElDatePicker',
  props: {
    modelValue: { type: [String, null], default: null },
    placeholder: String,
    type: String,
  },
  emits: ['update:modelValue', 'change'],
  setup(props) {
    return () => h('input', { class: 'el-date-picker-stub', value: props.modelValue ?? '', placeholder: props.placeholder })
  },
})
