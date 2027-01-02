import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'

const elMessage = vi.hoisted(() => ({
  info: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
  error: vi.fn(),
}))
const elMessageBox = vi.hoisted(() => ({ confirm: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage, ElMessageBox: elMessageBox }))

const scheduleApi = vi.hoisted(() => ({ getSchedule: vi.fn(), saveSchedule: vi.fn() }))
vi.mock('@/api/schedule', () => scheduleApi)

const exportApi = vi.hoisted(() => ({ exportScheduleFiles: vi.fn() }))
vi.mock('@/views/admin/schedule/scheduleExportDownload', () => exportApi)

const subjectApi = vi.hoisted(() => ({ listSubjects: vi.fn() }))
vi.mock('@/api/subject', () => subjectApi)

const metaApi = vi.hoisted(() => ({ getEnums: vi.fn() }))
vi.mock('@/api/meta', () => metaApi)

const authApi = vi.hoisted(() => ({
  login: vi.fn(),
  register: vi.fn(),
  getMe: vi.fn(),
  updateProfile: vi.fn(),
  changePassword: vi.fn(),
}))
vi.mock('@/api/auth', () => authApi)

import ScheduleView from '../../ScheduleView.vue'
import { useAuthStore } from '@/stores/auth'
import { draftStorageKey, useScheduleDraft } from '@/composables/useScheduleDraft'
import { makeGrid } from '@/composables/__tests__/fixtures'
import { currentMonth, nextMonth } from '@/utils/date'
import { loadScheduleSelection, saveScheduleSelection } from '../scheduleSelection'
import type { ScheduleGridVO } from '@/types/schedule'
import type { SubjectVO } from '@/types/subject'
import type { TeacherVO } from '@/types/teacher'

const teacher: TeacherVO = {
  id: 1,
  phone: '13800138000',
  name: '李老师',
  city: '北京',
  profileCompleted: true,
  lastLoginAt: null,
  createdAt: '2027-01-01 10:00:00',
}

const makeSubject = (id: number, name: string): SubjectVO => {
  return { id, name, enabled: true, sortOrder: id, studentCount: 0, priceMin: null, priceMax: null }
};

const subjects = [makeSubject(1, '语文'), makeSubject(2, '数学')]

const makeGridFor = (month: string, subjectId: number): ScheduleGridVO => {
  const grid = makeGrid()
  return {
    ...grid,
    month,
    subject: { id: subjectId, name: subjectId === 2 ? '数学' : '语文' },
  }
};

const MonthSwitcherStub = defineComponent({
  name: 'MonthSwitcher',
  props: { modelValue: { type: String, default: '' }, min: String, max: String },
  emits: ['update:modelValue'],
  setup() {
    return () => h('div', { class: 'month-switcher-stub' })
  },
})

const ElSelectStub = defineComponent({
  name: 'ElSelect',
  props: { modelValue: [Number, String], placeholder: String },
  emits: ['update:modelValue'],
  setup(_, { slots }) {
    return () => h('div', { class: 'subject-select-stub' }, slots.default?.())
  },
})

const ElOptionStub = defineComponent({
  name: 'ElOption',
  props: { label: String, value: [Number, String] },
  setup(props) {
    return () => h('div', { class: 'subject-option-stub' }, props.label)
  },
})

const ElTagStub = defineComponent({
  name: 'ElTag',
  props: { type: String, size: String, effect: String },
  setup(_, { slots }) {
    return () => h('span', { class: 'el-tag' }, slots.default?.())
  },
})

const ElButtonStub = defineComponent({
  name: 'ElButton',
  props: { type: String, link: Boolean, loading: Boolean, disabled: Boolean, size: String },
  emits: ['click'],
  setup(_, { slots, emit }) {
    return () => h('button', { class: 'el-button', onClick: () => emit('click') }, slots.default?.())
  },
})

const ElAlertStub = defineComponent({
  name: 'ElAlert',
  props: { type: String, title: String, closable: Boolean, showIcon: Boolean },
  emits: ['close'],
  setup(props) {
    return () => h('div', { class: 'el-alert' }, props.title)
  },
})

const ElIconStub = defineComponent({
  name: 'ElIcon',
  setup: (_, { slots }) => () => h('span', { class: 'el-icon' }, slots.default?.()),
})

const ScheduleExportDialogStub = defineComponent({
  name: 'ScheduleExportDialog',
  props: {
    modelValue: Boolean,
    students: { type: Array, default: () => [] },
    month: String,
    subjectName: String,
    loading: Boolean,
  },
  emits: ['update:modelValue', 'export'],
  setup: () => () => h('div', { class: 'export-dialog-stub' }),
})

const settle = async (): Promise<void> => {
  for (let i = 0; i < 3; i += 1) {
    await flushPromises()
    await nextTick()
  }
};

const mountView = async () => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.token = 't-1'
  auth.teacher = teacher

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/admin/schedule', name: 'schedule', component: { render: () => h('div') } }],
  })
  await router.push('/admin/schedule')
  await router.isReady()

  const wrapper = mount(ScheduleView, {
    global: {
      plugins: [pinia, router],
      components: {
        ElSelect: ElSelectStub,
        ElOption: ElOptionStub,
        ElTag: ElTagStub,
        ElButton: ElButtonStub,
        ElAlert: ElAlertStub,
        ElIcon: ElIconStub,
      },
      stubs: {
        MonthSwitcher: MonthSwitcherStub,
        StudentPool: true,
        DeferredPool: true,
        ScheduleGrid: true,
        DeferredConfirmDialog: true,
        ScheduleResultDialog: true,
        ScheduleExportDialog: ScheduleExportDialogStub,
      },
      directives: { loading: {} },
    },
  })
  await settle()
  return wrapper
};

beforeEach(() => {
  localStorage.clear()
  for (const fn of Object.values(elMessage)) fn.mockClear()
  elMessageBox.confirm.mockReset()
  scheduleApi.getSchedule.mockReset()
  scheduleApi.saveSchedule.mockReset()
  exportApi.exportScheduleFiles.mockReset().mockResolvedValue(1)
  subjectApi.listSubjects.mockReset().mockResolvedValue(subjects)
  metaApi.getEnums.mockReset().mockResolvedValue({})
  for (const fn of Object.values(authApi)) fn.mockReset()
  scheduleApi.getSchedule.mockImplementation(async (params: { month: string; subjectId: number }) =>
    makeGridFor(params.month, params.subjectId),
  )
})

describe('views/admin/ScheduleView 排序选择恢复', () => {
  it('无持久化记录：默认下月 + 首个启用学科，并保存选择', async () => {
    const defaultMonth = nextMonth(currentMonth())
    const wrapper = await mountView()

    expect(wrapper.findComponent(ElSelectStub).props('modelValue')).toBe(1)
    expect(wrapper.findComponent(MonthSwitcherStub).props('modelValue')).toBe(defaultMonth)
    expect(scheduleApi.getSchedule).toHaveBeenCalledWith({ subjectId: 1, month: defaultMonth })
    expect(loadScheduleSelection(1)).toEqual({ month: defaultMonth, subjectId: 1 })
    expect(elMessage.info).not.toHaveBeenCalled()

    wrapper.unmount()
  })

  it('选当月 / 切学科后刷新：恢复选择并立即提示恢复草稿', async () => {
    const thisMonth = currentMonth()
    const first = await mountView()

    first.findComponent(MonthSwitcherStub).vm.$emit('update:modelValue', thisMonth)
    await settle()
    first.findComponent(ElSelectStub).vm.$emit('update:modelValue', 2)
    await settle()
    expect(loadScheduleSelection(1)).toEqual({ month: thisMonth, subjectId: 2 })

    // 模拟该组合下已有未保存草稿
    const ctx = { teacherId: 1, month: thisMonth, subjectId: 2 }
    const seed = useScheduleDraft()
    seed.init(makeGridFor(thisMonth, 2), ctx)
    seed.addFromPool(3, '2027-02-07', 2)
    expect(localStorage.getItem(draftStorageKey(ctx))).not.toBeNull()

    first.unmount()
    scheduleApi.getSchedule.mockClear()
    elMessage.info.mockClear()

    const second = await mountView()
    expect(scheduleApi.getSchedule).toHaveBeenCalledWith({ subjectId: 2, month: thisMonth })
    expect(second.findComponent(MonthSwitcherStub).props('modelValue')).toBe(thisMonth)
    expect(second.findComponent(ElSelectStub).props('modelValue')).toBe(2)
    expect(elMessage.info).toHaveBeenCalledWith('已恢复未保存草稿（1 项变更）')

    second.unmount()
  })

  it('持久化的学科已不可用时回退首个启用学科并覆盖记录', async () => {
    const thisMonth = currentMonth()
    saveScheduleSelection(1, { month: thisMonth, subjectId: 99 })
    const wrapper = await mountView()

    expect(scheduleApi.getSchedule).toHaveBeenCalledWith({ subjectId: 1, month: thisMonth })
    expect(wrapper.findComponent(ElSelectStub).props('modelValue')).toBe(1)
    expect(loadScheduleSelection(1)).toEqual({ month: thisMonth, subjectId: 1 })

    wrapper.unmount()
  })

  it('其他教师的选择记录不影响当前教师', async () => {
    const defaultMonth = nextMonth(currentMonth())
    saveScheduleSelection(2, { month: '2027-03', subjectId: 2 })
    const wrapper = await mountView()

    expect(scheduleApi.getSchedule).toHaveBeenCalledWith({ subjectId: 1, month: defaultMonth })
    expect(loadScheduleSelection(1)).toEqual({ month: defaultMonth, subjectId: 1 })
    expect(loadScheduleSelection(2)).toEqual({ month: '2027-03', subjectId: 2 })

    wrapper.unmount()
  })
})

describe('views/admin/ScheduleView 按学生导出排课', () => {
  it('工具栏打开导出弹窗，并把勾选学生（且仅这些学生）交给 Excel 导出', async () => {
    const wrapper = await mountView()
    const exportButton = wrapper.findAll('button').find((button) => button.text().includes('导出课表'))
    expect(exportButton).toBeTruthy()
    await exportButton!.trigger('click')
    await nextTick()

    const dialog = wrapper.findComponent(ScheduleExportDialogStub)
    expect(dialog.props('modelValue')).toBe(true)
    expect(dialog.props('loading')).toBe(false)
    expect(dialog.props('month')).toBe(nextMonth(currentMonth()))
    expect(dialog.props('subjectName')).toBe('语文')
    expect(dialog.props('students')).toEqual([
      expect.objectContaining({ id: 3, name: '张伟', gradeLabel: '高一' }),
    ])

    const month = dialog.props('month') as string
    dialog.vm.$emit('export', { studentIds: [3], format: 'xlsx' })
    await settle()

    expect(exportApi.exportScheduleFiles).toHaveBeenCalledTimes(1)
    const [students, matrix, meta, format] = exportApi.exportScheduleFiles.mock.calls[0]
    expect(students).toHaveLength(1)
    expect(students[0]).toMatchObject({ id: 3, name: '张伟', gradeLabel: '高一' })
    expect(students[0].lessons[0]).toMatchObject({ date: '2027-02-06', subjectName: '语文', statusLabel: '待上课' })
    expect(matrix.slots.map((slot: { name: string }) => slot.name)).toEqual(['上午', '下午'])
    expect(matrix.days.map((day: { date: string }) => day.date)).toEqual(['2027-02-06', '2027-02-07'])
    expect(matrix.days[0].cells.map((cell: { studentNames: string[] }) => cell.studentNames)).toEqual([['张伟'], []])
    expect(meta).toMatchObject({ month, subjectName: '语文' })
    expect(meta.generatedAt).toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/)
    expect(format).toBe('xlsx')
    expect(dialog.props('modelValue')).toBe(false)
    expect(elMessage.success).toHaveBeenCalledWith('已导出 1 名学生的排课表 Excel')
    wrapper.unmount()
  })

  it('只选择无课学生导出图片时，网格为空且不包含未选学生姓名', async () => {
    scheduleApi.getSchedule.mockImplementation(async (params: { month: string; subjectId: number }) => {
      const grid = makeGridFor(params.month, params.subjectId)
      grid.students.push({ id: 4, name: '李四', gradeCode: 'SENIOR_2', gradeLabel: '高二', unitPrice: 18000 })
      return grid
    })
    const wrapper = await mountView()
    await wrapper.findAll('button').find((button) => button.text().includes('导出课表'))!.trigger('click')
    await nextTick()
    const dialog = wrapper.findComponent(ScheduleExportDialogStub)
    expect(dialog.props('students')).toHaveLength(2)

    dialog.vm.$emit('export', { studentIds: [4], format: 'png' })
    await settle()

    const [students, matrix, meta, format] = exportApi.exportScheduleFiles.mock.calls[0]
    expect(format).toBe('png')
    expect(students).toHaveLength(1)
    expect(students[0]).toMatchObject({ id: 4, name: '李四' })
    expect(students[0].lessons).toEqual([])
    expect(meta).toMatchObject({ month: dialog.props('month'), subjectName: '语文' })
    expect(matrix.days.flatMap((day: { cells: { studentNames: string[] }[] }) => day.cells.flatMap((cell) => cell.studentNames))).toEqual([])
    expect(JSON.stringify(matrix)).not.toContain('张伟')
    expect(elMessage.success).toHaveBeenCalledWith('排课表图片已生成，请查看浏览器下载')
    wrapper.unmount()
  })
})
