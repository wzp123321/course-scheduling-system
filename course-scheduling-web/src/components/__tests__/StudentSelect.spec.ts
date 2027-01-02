import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'

const studentApi = vi.hoisted(() => ({
  listStudents: vi.fn(),
  getStudent: vi.fn(),
}))
vi.mock('@/api/student', () => studentApi)

import StudentSelect from '../StudentSelect.vue'

const ElSelect = defineComponent({
  name: 'ElSelect',
  props: {
    modelValue: [Number, String],
    remoteMethod: Function,
    loading: Boolean,
    placeholder: String,
    clearable: Boolean,
    disabled: Boolean,
    filterable: Boolean,
    remote: Boolean,
  },
  emits: ['update:modelValue', 'focus'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-select-stub' }, slots.default?.())
  },
})

const ElOption = defineComponent({
  name: 'ElOption',
  props: { label: String, value: [Number, String] },
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'el-option-stub', 'data-value': String(props.value) }, slots.default?.() ?? props.label)
  },
})

const page = (list: Array<{ id: number; name: string; gradeLabel: string }>) => {
  return { list, total: list.length, page: 1, size: 20 }
};

const zhang = { id: 3, name: '张伟', gradeLabel: '高一' }
const li = { id: 4, name: '李娜', gradeLabel: '高二' }

const mountSelect = (props: Record<string, unknown> = {}) => {
  return mount(StudentSelect, {
    props,
    global: { components: { ElSelect, ElOption } },
  })
};

const selectStub = (wrapper: ReturnType<typeof mountSelect>) => {
  return wrapper.findComponent(ElSelect)
};

beforeEach(() => {
  vi.useFakeTimers()
  studentApi.listStudents.mockReset().mockResolvedValue(page([zhang, li]))
  studentApi.getStudent.mockReset()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('components/StudentSelect 远程搜索', () => {
  it('挂载即拉取第一页 20 条；keyword 为空时不传空串', async () => {
    const wrapper = mountSelect()
    await flushPromises()
    expect(studentApi.listStudents).toHaveBeenCalledWith({ keyword: undefined, page: 1, size: 20 })
    const options = wrapper.findAll('.el-option-stub')
    expect(options).toHaveLength(2)
    expect(options[0].text()).toContain('张伟')
    expect(options[0].text()).toContain('高一')
    expect(selectStub(wrapper).props('loading')).toBe(false)
  })

  it('远程搜索防抖 300ms，仅最后一次关键字生效（trim）', async () => {
    const wrapper = mountSelect()
    await flushPromises()
    studentApi.listStudents.mockClear()

    const remoteMethod = selectStub(wrapper).props('remoteMethod') as (keyword: string) => void
    remoteMethod('张')
    remoteMethod(' 李 ')
    await nextTick()
    expect(selectStub(wrapper).props('loading')).toBe(true)
    vi.advanceTimersByTime(299)
    expect(studentApi.listStudents).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    await flushPromises()
    expect(studentApi.listStudents).toHaveBeenCalledTimes(1)
    expect(studentApi.listStudents).toHaveBeenCalledWith({ keyword: '李', page: 1, size: 20 })
    expect(selectStub(wrapper).props('loading')).toBe(false)
  })

  it('聚焦时若尚无选项则重新拉取', async () => {
    studentApi.listStudents.mockReset().mockResolvedValue(page([]))
    const wrapper = mountSelect()
    await flushPromises()
    expect(studentApi.listStudents).toHaveBeenCalledTimes(1)

    selectStub(wrapper).vm.$emit('focus')
    await flushPromises()
    expect(studentApi.listStudents).toHaveBeenCalledTimes(2)
  })

  it('搜索失败保留上次选项并复位 loading', async () => {
    const wrapper = mountSelect()
    await flushPromises()
    const before = wrapper.findAll('.el-option-stub').map((o) => o.text())
    expect(before).toHaveLength(2)

    studentApi.listStudents.mockRejectedValueOnce(new Error('network'))
    const remoteMethod = selectStub(wrapper).props('remoteMethod') as (keyword: string) => void
    remoteMethod('张')
    vi.advanceTimersByTime(300)
    await flushPromises()
    expect(wrapper.findAll('.el-option-stub').map((o) => o.text())).toEqual(before)
    expect(selectStub(wrapper).props('loading')).toBe(false)
  })

  it('乱序响应只采纳最后一次搜索', async () => {
    const first = deferredPage()
    const second = deferredPage()
    studentApi.listStudents.mockReset()
    studentApi.listStudents.mockResolvedValueOnce(page([])) // onMounted
    const wrapper = mountSelect()
    await flushPromises()
    studentApi.listStudents.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)

    const remoteMethod = selectStub(wrapper).props('remoteMethod') as (keyword: string) => void
    remoteMethod('a')
    vi.advanceTimersByTime(300)
    remoteMethod('b')
    vi.advanceTimersByTime(300)

    second.resolve(page([li]))
    await flushPromises()
    expect(wrapper.findAll('.el-option-stub').map((o) => o.text())).toEqual([expect.stringContaining('李娜')])

    first.resolve(page([zhang]))
    await flushPromises()
    expect(wrapper.findAll('.el-option-stub').map((o) => o.text())).toEqual([expect.stringContaining('李娜')])
  })

  it('卸载时取消待执行的防抖搜索', async () => {
    const wrapper = mountSelect()
    await flushPromises()
    studentApi.listStudents.mockClear()
    const remoteMethod = selectStub(wrapper).props('remoteMethod') as (keyword: string) => void
    remoteMethod('张')
    wrapper.unmount()
    vi.advanceTimersByTime(500)
    expect(studentApi.listStudents).not.toHaveBeenCalled()
  })
})

describe('components/StudentSelect 取值与回显', () => {
  it('选中数字 / 字符串 / 清空分别 emit 归一化后的值', async () => {
    const wrapper = mountSelect()
    await flushPromises()

    selectStub(wrapper).vm.$emit('update:modelValue', '3')
    await flushPromises()
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([3])
    expect(wrapper.emitted('change')?.[0]).toEqual([3])

    selectStub(wrapper).vm.$emit('update:modelValue', '')
    await flushPromises()
    expect(wrapper.emitted('update:modelValue')?.[1]).toEqual([null])
    expect(wrapper.emitted('change')?.[1]).toEqual([null])

    selectStub(wrapper).vm.$emit('update:modelValue', 'not-a-number')
    await flushPromises()
    expect(wrapper.emitted('update:modelValue')?.[2]).toEqual([null])
  })

  it('当前选中的 id 不在搜索结果时调用 getStudent 补名称并置于选项首位', async () => {
    studentApi.listStudents.mockReset().mockResolvedValue(page([]))
    studentApi.getStudent.mockResolvedValue({ id: 9, name: '王芳', gradeLabel: '高三' })
    const wrapper = mountSelect({ modelValue: 9 })
    await flushPromises()
    expect(studentApi.getStudent).toHaveBeenCalledTimes(1)
    expect(studentApi.getStudent).toHaveBeenCalledWith(9, { meta: { silentError: true } })
    const options = wrapper.findAll('.el-option-stub')
    expect(options[0].text()).toContain('王芳')
    expect(options[0].text()).toContain('高三')
    expect(selectStub(wrapper).props('modelValue')).toBe(9)
  })

  it('首次列表已包含初始选中学生：直接回显，不请求详情', async () => {
    studentApi.listStudents.mockReset().mockResolvedValue(page([zhang, li]))
    const wrapper = mountSelect({ modelValue: 3 })
    await flushPromises()
    expect(studentApi.getStudent).not.toHaveBeenCalled()
    expect(wrapper.findAll('.el-option-stub')).toHaveLength(2)
    expect(selectStub(wrapper).props('modelValue')).toBe(3)
  })

  it('初始列表未返回前外部设置 modelValue：列表命中时不再请求详情', async () => {
    const pending = deferredPage()
    studentApi.listStudents.mockReset().mockReturnValue(pending.promise)
    const wrapper = mountSelect()
    await flushPromises()
    await wrapper.setProps({ modelValue: 3 })
    await flushPromises()
    expect(studentApi.getStudent).not.toHaveBeenCalled()

    pending.resolve(page([zhang]))
    await flushPromises()
    expect(studentApi.getStudent).not.toHaveBeenCalled()
    expect(wrapper.findAll('.el-option-stub')).toHaveLength(1)
    expect(wrapper.find('.el-option-stub').text()).toContain('张伟')
  })

  it('初始列表未命中：等列表完成后再请求一次详情', async () => {
    const pending = deferredPage()
    studentApi.listStudents.mockReset().mockReturnValue(pending.promise)
    studentApi.getStudent.mockResolvedValue({ id: 9, name: '王芳', gradeLabel: '高三' })
    const wrapper = mountSelect({ modelValue: 9 })
    await flushPromises()
    expect(studentApi.getStudent).not.toHaveBeenCalled()

    pending.resolve(page([]))
    await flushPromises()
    expect(studentApi.getStudent).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('.el-option-stub')[0].text()).toContain('王芳')
  })

  it('搜索结果已加载后切换选中 id：命中选项时不再请求详情', async () => {
    studentApi.listStudents.mockReset().mockResolvedValue(page([zhang]))
    const wrapper = mountSelect()
    await flushPromises()
    await wrapper.setProps({ modelValue: 3 })
    await flushPromises()
    expect(studentApi.getStudent).not.toHaveBeenCalled()
    expect(wrapper.findAll('.el-option-stub')).toHaveLength(1)
  })

  it('详情请求失败时不保留占位选项，也不抛错', async () => {
    studentApi.listStudents.mockReset().mockResolvedValue(page([]))
    studentApi.getStudent.mockRejectedValue(new Error('not found'))
    const wrapper = mountSelect({ modelValue: 9 })
    await flushPromises()
    expect(wrapper.findAll('.el-option-stub')).toHaveLength(0)
  })

  it('modelValue 变为 null 时清空保留的选中项', async () => {
    studentApi.listStudents.mockReset().mockResolvedValue(page([]))
    studentApi.getStudent.mockResolvedValue({ id: 9, name: '王芳', gradeLabel: '高三' })
    const wrapper = mountSelect({ modelValue: 9 })
    await flushPromises()
    expect(wrapper.findAll('.el-option-stub')).toHaveLength(1)

    await wrapper.setProps({ modelValue: null })
    await flushPromises()
    expect(wrapper.findAll('.el-option-stub')).toHaveLength(0)
  })
})

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function deferredPage() {
  let resolve!: (value: ReturnType<typeof page>) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<ReturnType<typeof page>>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}
