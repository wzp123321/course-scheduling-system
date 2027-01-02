import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { WorkbenchStudentVO } from '@/types/workbench'

const workbenchApi = vi.hoisted(() => ({ listWorkbenchStudents: vi.fn() }))
vi.mock('@/api/workbench', () => workbenchApi)
vi.mock('@/components/student/StudentDetailDrawer.vue', async () => {
  const { defineComponent: d, h: createElement } = await import('vue')
  return {
    default: d({
      name: 'StudentDetailDrawerStub',
      props: { modelValue: Boolean, studentId: Number },
      emits: ['update:modelValue', 'edit', 'edit-price'],
      setup(props) {
        return () =>
          createElement('div', {
            class: 'student-detail-drawer-stub',
            'data-open': String(Boolean(props.modelValue)),
            'data-student-id': String(props.studentId ?? ''),
          })
      },
    }),
  }
})

import StudentsDirectory from '../components/StudentsDirectory.vue'

const ElIcon = defineComponent({ name: 'ElIcon', setup: (_, { slots }) => () => h('i', slots.default?.()) })
const ElAvatar = defineComponent({
  name: 'ElAvatar',
  inheritAttrs: false,
  props: { size: { type: [Number, String], default: 40 } },
  setup(props, { slots, attrs }) {
    return () => {
      const { class: cls, ...rest } = attrs
      return h(
        'span',
        { ...rest, class: ['el-avatar', cls], 'data-size': String(props.size) },
        slots.default?.(),
      )
    }
  },
})
const ElInput = defineComponent({
  name: 'ElInput',
  props: { modelValue: String, placeholder: String, clearable: Boolean, prefixIcon: Object },
  emits: ['update:modelValue', 'input', 'clear'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-input-stub' }, slots.prefix?.())
  },
})
const ElSelect = defineComponent({
  name: 'ElSelect',
  props: { modelValue: String },
  emits: ['update:modelValue', 'change'],
  setup(_, { slots }) {
    return () => h('div', { class: 'el-select-stub' }, slots.default?.())
  },
})
const ElOption = defineComponent({
  name: 'ElOption',
  props: { label: String, value: String },
  setup(props) {
    return () => h('option', { value: props.value }, props.label)
  },
})
const ElButton = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean },
  emits: ['click'],
  setup(props, { slots, emit }) {
    return () =>
      h(
        'button',
        { type: 'button', disabled: props.disabled || props.loading, onClick: (event: MouseEvent) => emit('click', event) },
        slots.default?.(),
      )
  },
})
const ElPagination = defineComponent({
  name: 'ElPagination',
  props: { currentPage: Number, pageSize: Number, total: Number, disabled: Boolean },
  emits: ['update:currentPage', 'current-change'],
  setup(props, { emit }) {
    return () => {
      const count = Math.max(1, Math.ceil((props.total ?? 0) / (props.pageSize ?? 10)))
      const go = (page: number) => {
        emit('update:currentPage', page)
        emit('current-change', page)
      }
      return h('div', { class: 'el-pagination-stub' }, [
        h('button', { type: 'button', 'aria-label': '上一页', disabled: (props.currentPage ?? 1) <= 1, onClick: () => go((props.currentPage ?? 1) - 1) }, '上一页'),
        ...Array.from({ length: count }, (_, index) =>
          h('button', { type: 'button', key: index, onClick: () => go(index + 1) }, String(index + 1)),
        ),
        h('button', { type: 'button', 'aria-label': '下一页', disabled: (props.currentPage ?? 1) >= count, onClick: () => go((props.currentPage ?? 1) + 1) }, '下一页'),
      ])
    }
  },
})

const makeStudent = (overrides: Partial<WorkbenchStudentVO> = {}): WorkbenchStudentVO => {
  return {
    id: 1,
    name: '张同学',
    status: 'ACTIVE',
    statusLabel: '在读',
    prices: [
      { subjectId: 1, subjectName: '语文', unitPrice: 12000 },
      { subjectId: 2, subjectName: '数学', unitPrice: 15000 },
    ],
    lastLessonDate: '2026-12-18',
    lastLessonStatus: 'COMPLETED',
    lastLessonStatusLabel: '已完成',
    ...overrides,
  }
};

let wrapper: VueWrapper | null = null

const settle = async (): Promise<void> => {
  for (let i = 0; i < 4; i += 1) {
    await flushPromises()
    await nextTick()
  }
};

const mountDirectory = async () => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/workbench', component: { render: () => h('div') } },
      { path: '/admin/students', name: 'admin-students', component: { render: () => h('div') } },
      { path: '/admin/schedule', name: 'admin-schedule', component: { render: () => h('div') } },
    ],
  })
  await router.push('/workbench?view=students')
  await router.isReady()
  wrapper = mount(StudentsDirectory, {
    attachTo: document.body,
    global: {
      plugins: [pinia, router],
      components: { ElIcon, ElAvatar, ElInput, ElSelect, ElOption, ElButton, ElPagination },
      directives: {
        loading: {
          mounted(el: HTMLElement, binding: { value: unknown }) {
            el.dataset.loading = String(binding.value)
          },
        },
      },
    },
  })
  await settle()
  return { wrapper, router }
};

beforeEach(() => {
  workbenchApi.listWorkbenchStudents.mockReset().mockResolvedValue({
    list: [
      makeStudent(),
      makeStudent({ id: 2, name: '李同学', status: 'PAUSED', statusLabel: '暂停', lastLessonDate: null, lastLessonStatus: null, lastLessonStatusLabel: null }),
    ],
    total: 2,
    page: 1,
    size: 10,
  })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
})

describe('views/workbench/components/StudentsDirectory', () => {
  it('加载当前教师快捷目录，展示学科收费、最近已上课程，并可打开学生档案', async () => {
    const mounted = await mountDirectory()
    const view = mounted.wrapper

    expect(workbenchApi.listWorkbenchStudents).toHaveBeenCalledWith({
      keyword: undefined,
      status: undefined,
      page: 1,
      size: 10,
    })
    expect(view.findAll('.sd-table tbody tr')).toHaveLength(2)
    expect(view.find('.sd-table').text()).toContain('张同学')
    expect(view.find('.sd-table').text()).toContain('语文')
    expect(view.find('.sd-table').text()).toContain('¥150 / 节')
    expect(view.find('.sd-table').text()).toContain('12月18日')
    expect(view.find('.sd-table').text()).toContain('已完成')
    expect(view.find('.sd-empty').exists()).toBe(false)
    const avatars = view.findAll('.sd-student .role-avatar--student')
    expect(avatars).toHaveLength(2)
    expect(avatars[0].classes()).toContain('el-avatar')
    expect(avatars[0].attributes('data-size')).toBe('24')

    const profileButton = view.findAll('button').find((b) => b.text() === '查看档案')
    await profileButton!.trigger('click')
    const drawer = view.find('.student-detail-drawer-stub')
    expect(drawer.attributes('data-open')).toBe('true')
    expect(drawer.attributes('data-student-id')).toBe('1')
  })

  it('学生姓名为空时列表显示占位符且头像仍渲染', async () => {
    workbenchApi.listWorkbenchStudents.mockResolvedValue({
      list: [makeStudent({ id: 9, name: '' })],
      total: 1,
      page: 1,
      size: 10,
    })
    const { wrapper: view } = await mountDirectory()
    const cell = view.find('.sd-student')
    expect(cell.text()).toContain('未命名学生')
    expect(cell.find('.role-avatar--student').exists()).toBe(true)
    expect(cell.find('.el-avatar').exists()).toBe(true)
  })

  it('搜姓名会重置页码并携带 keyword；状态筛选携带 status', async () => {
    const { wrapper: view } = await mountDirectory()
    const input = view.findComponent(ElInput)
    input.vm.$emit('update:modelValue', '李')
    input.vm.$emit('input', '李')
    await new Promise((resolve) => setTimeout(resolve, 320))
    await settle()
    expect(workbenchApi.listWorkbenchStudents).toHaveBeenLastCalledWith({
      keyword: '李',
      status: undefined,
      page: 1,
      size: 10,
    })

    const select = view.findComponent(ElSelect)
    select.vm.$emit('update:modelValue', 'PAUSED')
    select.vm.$emit('change', 'PAUSED')
    await settle()
    expect(workbenchApi.listWorkbenchStudents).toHaveBeenLastCalledWith({
      keyword: '李',
      status: 'PAUSED',
      page: 1,
      size: 10,
    })
  })

  it('复课与新增学生只带意图进入管理端既有表单，不在工作台直接写数据', async () => {
    const { wrapper: view, router } = await mountDirectory()
    const reopen = view.findAll('button').find((b) => b.text() === '复课')
    expect(reopen).toBeTruthy()
    await reopen!.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/admin/students')
    expect(router.currentRoute.value.query).toEqual({ intent: 'resume', studentId: '2' })

    await router.push('/workbench?view=students')
    await settle()
    const add = view.findAll('button').find((b) => b.text().includes('新增学生'))
    await add!.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ intent: 'create' })
  })

  it('空结果给出对应提示，加载失败后可重试恢复', async () => {
    workbenchApi.listWorkbenchStudents.mockRejectedValueOnce(new Error('boom'))
    const { wrapper: view } = await mountDirectory()
    expect(view.find('.sd-error').text()).toContain('学生目录加载失败')
    await view.find('.sd-error button').trigger('click')
    await settle()
    expect(view.find('.sd-error').exists()).toBe(false)
    expect(view.findAll('.sd-table tbody tr')).toHaveLength(2)

    workbenchApi.listWorkbenchStudents.mockResolvedValueOnce({ list: [], total: 0, page: 1, size: 10 })
    const input = view.findComponent(ElInput)
    input.vm.$emit('update:modelValue', '不存在')
    input.vm.$emit('input', '不存在')
    await new Promise((resolve) => setTimeout(resolve, 320))
    await settle()
    expect(view.find('.sd-empty').text()).toContain('没有匹配的学生')
  })
})
