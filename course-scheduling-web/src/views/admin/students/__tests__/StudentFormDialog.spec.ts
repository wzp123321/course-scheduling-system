import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { ElMessage } from 'element-plus'

const studentApi = vi.hoisted(() => ({ createStudent: vi.fn(), getStudent: vi.fn(), updateStudent: vi.fn() }))
vi.mock('@/api/student', () => studentApi)

const stores = vi.hoisted(() => ({
  enums: {
    options: vi.fn(() => [
      { value: 'M', label: '男' },
      { value: 'F', label: '女' },
    ]),
    ensureLoaded: vi.fn(() => Promise.resolve()),
  },
  dicts: {
    options: vi.fn(() => [{ value: 'G1', label: '一年级' }]),
    ensureLoaded: vi.fn(() => Promise.resolve()),
  },
  regions: {
    options: vi.fn(() => []),
    load: vi.fn(() => Promise.resolve()),
    nameOf: vi.fn(() => ''),
    parseAddress: vi.fn(() => Promise.resolve({ provinceCode: '', cityCode: '', districtCode: '', detail: '' })),
  },
  subjects: {
    loadEnabled: vi.fn(() => Promise.resolve([] as Array<{ id: number; name: string }>)),
  },
}))
vi.mock('@/stores/enums', () => ({ useEnumsStore: () => stores.enums }))
vi.mock('@/stores/dicts', () => ({ useDictsStore: () => stores.dicts }))
vi.mock('@/stores/regions', () => ({ useRegionsStore: () => stores.regions }))
vi.mock('@/stores/subjects', () => ({ useSubjectsStore: () => stores.subjects }))

import { ApiError } from '@/api/error'
import {
  ElButtonStub,
  ElColStub,
  ElDialogStub,
  ElFormItemStub,
  ElFormStub,
  ElInputNumberStub,
  ElInputStub,
  ElOptionStub,
  ElRowStub,
  ElSelectStub,
} from '@/components/__tests__/epFormStubs'
import StudentFormDialog from '../StudentFormDialog.vue'
import type { StudentDetailVO } from '@/types/student'

const components = {
  ElDialog: ElDialogStub,
  ElForm: ElFormStub,
  ElFormItem: ElFormItemStub,
  ElInput: ElInputStub,
  ElButton: ElButtonStub,
  ElSelect: ElSelectStub,
  ElOption: ElOptionStub,
  ElInputNumber: ElInputNumberStub,
  ElRow: ElRowStub,
  ElCol: ElColStub,
}

const successSpy = vi.spyOn(ElMessage, 'success')

const makeDetail = (overrides: Partial<StudentDetailVO> = {}): StudentDetailVO => {
  return {
    id: 9,
    name: '小明',
    gender: 'M',
    genderLabel: '男',
    gradeCode: 'G1',
    gradeLabel: '一年级',
    status: 'ACTIVE',
    statusLabel: '在读',
    parentName: '明爸',
    parentPhone: '13800000000',
    school: '实小',
    address: '',
    remark: '备注原文',
    prices: [{ subjectId: 1, subjectName: '语文', unitPrice: 8000 }],
    courses: [],
    summary: {
      taughtCount: 0,
      completedCount: 0,
      partialCount: 0,
      pendingCount: 0,
      pausedPendingCount: 0,
      deferredPendingCount: 0,
      liveLessonCount: 0,
    },
    createdAt: '',
    updatedAt: '',
    ...overrides,
  }
};

const mountOpened = async (studentId: number | null = null) => {
  const wrapper = mount(StudentFormDialog, {
    props: { modelValue: false, studentId },
    global: { components },
  })
  await wrapper.setProps({ modelValue: true })
  await flushPromises()
  return wrapper
};

const selectByPlaceholder = (wrapper: Awaited<ReturnType<typeof mountOpened>>, placeholder: string) => {
  return wrapper.findAllComponents(ElSelectStub).find((c) => c.props('placeholder') === placeholder)!
};

const saveButton = (wrapper: Awaited<ReturnType<typeof mountOpened>>) => {
  return wrapper.findAll('button').find((b) => b.text() === '保存')!
};

beforeEach(() => {
  vi.clearAllMocks()
  stores.subjects.loadEnabled.mockResolvedValue([{ id: 1, name: '语文' }])
})

describe('views/admin/students/StudentFormDialog 新增', () => {
  it('打开即加载启用学科并展示每个学科的单价行；无启用学科时禁止保存', async () => {
    const wrapper = await mountOpened(null)
    expect(wrapper.find('.el-dialog-title').text()).toBe('新增学生')
    expect(wrapper.findAll('.el-form-item').some((item) => item.text().includes('语文'))).toBe(true)

    stores.subjects.loadEnabled.mockResolvedValue([])
    const noSubject = await mountOpened(null)
    expect(noSubject.text()).toContain('暂无启用学科，无法建档')
    expect(saveButton(noSubject).attributes('disabled')).toBeDefined()
  })

  it('姓名为空被校验拦截，不调用新增接口', async () => {
    const wrapper = await mountOpened(null)
    await saveButton(wrapper).trigger('click')
    await flushPromises()
    expect(studentApi.createStudent).not.toHaveBeenCalled()
  })

  it('未填学科单价时不提交', async () => {
    const wrapper = await mountOpened(null)
    await wrapper.find('input[placeholder="学生姓名"]').setValue('小明')
    selectByPlaceholder(wrapper, '请选择年级').vm.$emit('update:modelValue', 'G1')
    await flushPromises()
    await saveButton(wrapper).trigger('click')
    await flushPromises()
    expect(studentApi.createStudent).not.toHaveBeenCalled()
  })

  it('校验通过后按分提交单价并创建学生，成功后 emit saved 并关闭', async () => {
    studentApi.createStudent.mockResolvedValue(makeDetail())
    const wrapper = await mountOpened(null)
    await wrapper.find('input[placeholder="学生姓名"]').setValue(' 小明 ')
    selectByPlaceholder(wrapper, '请选择年级').vm.$emit('update:modelValue', 'G1')
    await wrapper.findComponent(ElInputNumberStub).vm.$emit('update:modelValue', 80)
    await flushPromises()
    await saveButton(wrapper).trigger('click')
    await flushPromises()

    expect(studentApi.createStudent).toHaveBeenCalledWith({
      name: '小明',
      gender: undefined,
      gradeCode: 'G1',
      address: '',
      parentName: '',
      parentPhone: '',
      school: '',
      remark: '',
      prices: [{ subjectId: 1, unitPrice: 8000 }],
    })
    expect(wrapper.emitted('saved')).toHaveLength(1)
    expect(wrapper.emitted('update:modelValue')).toContainEqual([false])
    expect(successSpy).toHaveBeenCalledWith('已新增学生，已自动开设课程')
  })

  it('服务端字段错误回填到对应表单项', async () => {
    studentApi.createStudent.mockRejectedValue(
      new ApiError(40001, '参数校验失败', { fieldErrors: [{ field: 'name', message: '学生姓名已存在' }] }),
    )
    const wrapper = await mountOpened(null)
    await wrapper.find('input[placeholder="学生姓名"]').setValue('小明')
    selectByPlaceholder(wrapper, '请选择年级').vm.$emit('update:modelValue', 'G1')
    await wrapper.findComponent(ElInputNumberStub).vm.$emit('update:modelValue', 80)
    await flushPromises()
    await saveButton(wrapper).trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('学生姓名已存在')
  })
})

describe('views/admin/students/StudentFormDialog 编辑', () => {
  it('打开后按详情回填档案字段，保存只提交档案不带 prices', async () => {
    studentApi.getStudent.mockResolvedValue(makeDetail())
    studentApi.updateStudent.mockResolvedValue(makeDetail({ name: '小明改' }))
    const wrapper = await mountOpened(9)
    expect(wrapper.find('.el-dialog-title').text()).toBe('编辑学生')
    expect(studentApi.getStudent).toHaveBeenCalledWith(9)
    expect((wrapper.find('input[placeholder="学生姓名"]').element as HTMLInputElement).value).toBe('小明')
    expect((wrapper.find('input[placeholder="选填"]').element as HTMLInputElement).value).toBe('明爸')

    await wrapper.find('input[placeholder="学生姓名"]').setValue('小明改')
    await saveButton(wrapper).trigger('click')
    await flushPromises()

    expect(studentApi.updateStudent).toHaveBeenCalledWith(9, {
      name: '小明改',
      gender: 'M',
      gradeCode: 'G1',
      address: '',
      parentName: '明爸',
      parentPhone: '13800000000',
      school: '实小',
      remark: '备注原文',
    })
    expect(successSpy).toHaveBeenCalledWith('已保存学生资料')
  })
})
