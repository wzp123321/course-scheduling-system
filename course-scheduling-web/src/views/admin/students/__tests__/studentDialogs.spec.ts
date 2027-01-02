import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { ElMessage } from 'element-plus'

const studentApi = vi.hoisted(() => ({
  deleteStudent: vi.fn(),
  updateStudentPrice: vi.fn(),
  addStudentSubject: vi.fn(),
  importStudentsUpsert: vi.fn(),
}))
vi.mock('@/api/student', () => studentApi)

const subjectApi = vi.hoisted(() => ({ listSubjects: vi.fn() }))
vi.mock('@/api/subject', () => subjectApi)

const dictsStore = vi.hoisted(() => ({
  ensureLoaded: vi.fn(() => Promise.resolve()),
  items: vi.fn(() => [{ value: 'G1', label: '一年级' }]),
  options: vi.fn(() => [{ value: 'G1', label: '一年级' }]),
}))
vi.mock('@/stores/dicts', () => ({ useDictsStore: () => dictsStore }))

const enumsStore = vi.hoisted(() => ({ options: vi.fn(() => [{ value: 'M', label: '男' }]) }))
vi.mock('@/stores/enums', () => ({ useEnumsStore: () => enumsStore }))

const excel = vi.hoisted(() => ({
  downloadStudentTemplate: vi.fn(() => Promise.resolve()),
  parseStudentImportFile: vi.fn(),
}))
vi.mock('../studentExcel', () => excel)

import { ApiError } from '@/api/error'
import {
  ElAlertStub,
  ElButtonStub,
  ElDialogStub,
  ElFormItemStub,
  ElFormStub,
  ElIconStub,
  ElInputNumberStub,
  ElInputStub,
  ElOptionStub,
  ElSelectStub,
  ElUploadStub,
} from '@/components/__tests__/epFormStubs'
import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import StudentDeleteDialog from '../StudentDeleteDialog.vue'
import StudentImportDialog from '../StudentImportDialog.vue'
import StudentPriceDialog from '../StudentPriceDialog.vue'
import StudentSubjectDialog from '../StudentSubjectDialog.vue'
import WithdrawResultDialog from '../WithdrawResultDialog.vue'
import type { StudentListItemVO, StudentStateResultVO } from '@/types/student'

const dialogComponents = {
  ElDialog: ElDialogStub,
  ElAlert: ElAlertStub,
  ElForm: ElFormStub,
  ElFormItem: ElFormItemStub,
  ElInput: ElInputStub,
  ElButton: ElButtonStub,
  ElSelect: ElSelectStub,
  ElOption: ElOptionStub,
  ElInputNumber: ElInputNumberStub,
  ElUpload: ElUploadStub,
  ElIcon: ElIconStub,
  ElTable: ElTableStub,
  ElTableColumn: ElTableColumnStub,
}

const makeStudent = (overrides: Partial<StudentListItemVO> = {}): StudentListItemVO => {
  return {
    id: 9,
    name: '小明',
    gender: 'M',
    genderLabel: '男',
    gradeCode: 'G1',
    gradeLabel: '一年级',
    status: 'ACTIVE',
    statusLabel: '在读',
    parentName: '',
    parentPhone: '13800000000',
    school: '',
    address: '',
    remark: '',
    prices: [],
    createdAt: '',
    updatedAt: '',
    ...overrides,
  }
};

const successSpy = vi.spyOn(ElMessage, 'success')
const warningSpy = vi.spyOn(ElMessage, 'warning')

const subjects = [
  { id: 1, name: '语文', enabled: true, sortOrder: 1, studentCount: 20, priceMin: 8000, priceMax: 10000 },
  { id: 2, name: '数学', enabled: true, sortOrder: 2, studentCount: 0, priceMin: null, priceMax: null },
]

beforeEach(() => {
  vi.clearAllMocks()
  subjectApi.listSubjects.mockResolvedValue(subjects)
})

describe('views/admin/students/StudentDeleteDialog', () => {
  it('姓名不匹配时校验拦截，不调用删除接口', async () => {
    const wrapper = mount(StudentDeleteDialog, {
      props: { modelValue: true, student: makeStudent() },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    await wrapper.find('input').setValue('小刚')
    await wrapper.findAll('button').find((b) => b.text() === '永久删除')!.trigger('click')
    await flushPromises()
    expect(studentApi.deleteStudent).not.toHaveBeenCalled()
  })

  it('姓名匹配时调用删除接口，成功后 emit done 并关闭弹窗', async () => {
    studentApi.deleteStudent.mockResolvedValue(undefined)
    const wrapper = mount(StudentDeleteDialog, {
      props: { modelValue: true, student: makeStudent() },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    expect(wrapper.text()).toContain('小明')
    await wrapper.find('input').setValue('小明')
    await wrapper.findAll('button').find((b) => b.text() === '永久删除')!.trigger('click')
    await flushPromises()

    expect(studentApi.deleteStudent).toHaveBeenCalledWith(9)
    expect(wrapper.emitted('done')).toEqual([[9]])
    expect(wrapper.emitted('update:modelValue')).toEqual([[false]])
    expect(successSpy).toHaveBeenCalledWith('学生档案已删除')
  })

  it('服务端拒绝时在表单上展示错误信息，不关闭弹窗', async () => {
    studentApi.deleteStudent.mockRejectedValue(new ApiError(42210, '该学生已有教学记录，不可删除'))
    const wrapper = mount(StudentDeleteDialog, {
      props: { modelValue: true, student: makeStudent() },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    await wrapper.find('input').setValue('小明')
    await wrapper.findAll('button').find((b) => b.text() === '永久删除')!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('该学生已有教学记录，不可删除')
    expect(wrapper.emitted('done')).toBeUndefined()
  })
})

describe('views/admin/students/WithdrawResultDialog', () => {
  const makeResult = (): StudentStateResultVO => {
    return {
      studentId: 9,
      fromStatus: 'ACTIVE',
      fromStatusLabel: '在读',
      toStatus: 'WITHDRAWN',
      toStatusLabel: '退课',
      courseIds: [1, 2],
      affectedLessonCount: 6,
      settlement: {
        refunds: [{ refundId: 31, billId: 201, billMonth: '2026-12', totalAmount: 32000 }],
        cancelledBillIds: [202],
        recalculatedBills: [
          {
            billId: 203,
            month: '2027-01',
            oldTotalAmount: 48000,
            newTotalAmount: 16000,
            items: [
              {
                id: 1,
                subjectId: 1,
                subjectName: '语文',
                itemType: 'NORMAL',
                itemTypeLabel: '正常',
                sourceMonth: '2027-01',
                lessonCount: 2,
                unitPrice: 8000,
                subtotal: 16000,
              },
            ],
          },
        ],
        voidedLessonCount: 3,
        offlineCollectLessons: [
          { lessonId: 77, lessonDate: '2026-12-28', subjectId: 1, subjectName: '语文', unitPrice: 8000 },
        ],
        refundPendingIds: [41, 42],
      },
    }
  };

  it('按结算区块渲染摘要、退费单、取消单、重算单、未挂账退款与线下收取提示', () => {
    const wrapper = mount(WithdrawResultDialog, {
      props: { modelValue: true, studentName: '小明', result: makeResult() },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    const text = wrapper.text()
    expect(text).toContain('小明 · 状态：在读 → 退课 · 受影响课次 6 节（作废 3 节）')
    expect(text).toContain('2026-12 收费单 · ¥320（待退，退费单 #31）')
    expect(text).toContain('收费单 #202（已取消）')
    expect(text).toContain('2027-01 收费单：原 ¥480 → 新 ¥160')
    expect(text).toContain('语文 2 节 × ¥80')
    expect(text).toContain('已生成未挂账退款 2 笔（#41、#42）')
    expect(text).toContain('2026-12-28 语文 · ¥80/节')
  })

  it('无结算时只展示状态摘要，空区块不渲染', () => {
    const result = makeResult()
    result.settlement = null
    result.affectedLessonCount = 0
    const wrapper = mount(WithdrawResultDialog, {
      props: { modelValue: true, result },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    expect(wrapper.text()).toContain('状态：在读 → 退课 · 受影响课次 0 节')
    expect(wrapper.text()).not.toContain('退费单')
    expect(wrapper.text()).not.toContain('未挂账退款')
  })

  it('点击「知道了」关闭弹窗', async () => {
    const wrapper = mount(WithdrawResultDialog, {
      props: { modelValue: true, result: makeResult() },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    await wrapper.findAll('button').find((b) => b.text() === '知道了')!.trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([[false]])
  })
})

describe('views/admin/students/StudentPriceDialog', () => {
  const mountOpened = async (prices = [{ subjectId: 1, subjectName: '语文', unitPrice: 8000 }]) => {
    const wrapper = mount(StudentPriceDialog, {
      props: { modelValue: false, studentId: 9, studentName: '小明', prices },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    return wrapper
  };

  it('打开时默认选中首个学科并回填当前单价', async () => {
    const wrapper = await mountOpened()
    expect(wrapper.text()).toContain('小明')
    expect(wrapper.text()).toContain('当前单价 ¥80/节。新单价仅影响之后生成的收费单。')
    expect(wrapper.findComponent(ElSelectStub).attributes('data-disabled')).toBe('true')
  })

  it('保存时按分提交，成功后 emit saved 并关闭', async () => {
    studentApi.updateStudentPrice.mockResolvedValue({ subjectId: 1, subjectName: '语文', unitPrice: 900000 })
    const wrapper = await mountOpened()
    await wrapper.findComponent(ElInputNumberStub).vm.$emit('update:modelValue', 9000)
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '保存')!.trigger('click')
    await flushPromises()

    expect(studentApi.updateStudentPrice).toHaveBeenCalledWith(9, 1, { unitPrice: 900000 })
    expect(wrapper.emitted('saved')![0][0]).toMatchObject({ unitPrice: 900000 })
    expect(wrapper.emitted('update:modelValue')).toEqual([[false]])
    expect(successSpy).toHaveBeenCalledWith('单价已更新')
  })

  it('服务端字段错误回填到单价输入项', async () => {
    studentApi.updateStudentPrice.mockRejectedValue(
      new ApiError(40001, '参数校验失败', { fieldErrors: [{ field: 'unitPrice', message: '单价必须大于 0' }] }),
    )
    const wrapper = await mountOpened()
    await wrapper.findComponent(ElInputNumberStub).vm.$emit('update:modelValue', 1)
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '保存')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('单价必须大于 0')
  })
})

describe('views/admin/students/StudentSubjectDialog', () => {
  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function mountOpened(existingSubjectIds: number[]) {
    const wrapper = mount(StudentSubjectDialog, {
      props: { modelValue: false, studentId: 9, studentName: '小明', existingSubjectIds },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    return wrapper
  }

  it('只列出未配置的启用学科，仅剩一门时自动选中', async () => {
    const wrapper = await mountOpened([1])
    const options = wrapper.findAll('.el-option-stub').map((o) => o.text())
    expect(options).toEqual(['数学'])
    expect(wrapper.findComponent(ElSelectStub).attributes('data-disabled')).toBe('true')
    expect(subjectApi.listSubjects).toHaveBeenCalledWith({ enabledOnly: true })
  })

  it('提交按分调用新增学科接口，成功后 emit saved 并关闭', async () => {
    studentApi.addStudentSubject.mockResolvedValue({ ...makeStudent(), courses: [] })
    const wrapper = await mountOpened([1])
    await wrapper.findComponent(ElInputNumberStub).vm.$emit('update:modelValue', 100)
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '确认新增')!.trigger('click')
    await flushPromises()

    expect(studentApi.addStudentSubject).toHaveBeenCalledWith(9, { subjectId: 2, unitPrice: 10000 })
    expect(wrapper.emitted('saved')).toHaveLength(1)
    expect(successSpy).toHaveBeenCalledWith('学科已新增，可前往排课页为该学科排课')
  })

  it('没有可新增的启用学科时提示并禁用提交', async () => {
    const wrapper = await mountOpened([1, 2])
    expect(wrapper.text()).toContain('当前没有尚未配置的启用学科，无需新增。')
    const submit = wrapper.findAll('button').find((b) => b.text() === '确认新增')!
    expect(submit.attributes('disabled')).toBeDefined()
  })
})

describe('views/admin/students/StudentImportDialog', () => {
  // eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
  async function mountOpened() {
    const wrapper = mount(StudentImportDialog, {
      props: { modelValue: false },
      global: { plugins: [createPinia()], components: dialogComponents },
    })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    return wrapper
  }

  it('解析成功后展示待导入行数，确认导入后展示结果并 emit done', async () => {
    excel.parseStudentImportFile.mockResolvedValue({
      rows: [{ name: '小明', gradeCode: 'G1', prices: [{ subjectId: 1, unitPrice: 8000 }] }],
      errors: [],
    })
    studentApi.importStudentsUpsert.mockResolvedValue({
      total: 1,
      created: 1,
      updated: 0,
      failed: 0,
      errors: [],
    })
    const wrapper = await mountOpened()
    wrapper.findComponent(ElUploadStub).vm.$emit('change', { raw: new File(['x'], 'students.xlsx') })
    await flushPromises()

    expect(wrapper.text()).toContain('students.xlsx')
    expect(wrapper.text()).toContain('已解析 1 行待导入')
    expect(wrapper.text()).toContain('确认导入（1）')

    await wrapper.findAll('button').find((b) => b.text() === '确认导入（1）')!.trigger('click')
    await flushPromises()
    expect(studentApi.importStudentsUpsert).toHaveBeenCalledWith([
      { name: '小明', gradeCode: 'G1', prices: [{ subjectId: 1, unitPrice: 8000 }] },
    ])
    expect(wrapper.text()).toContain('导入完成：新增 1 条，更新 0 条，失败 0 条')
    expect(wrapper.emitted('done')).toHaveLength(1)
    expect(successSpy).toHaveBeenCalledWith('导入完成：新增 1 名，更新 0 名')
  })

  it('解析失败时展示错误列表且不允许导入', async () => {
    excel.parseStudentImportFile.mockResolvedValue({
      rows: [],
      errors: ['第 3 行：住址缺少省/市/区'],
    })
    const wrapper = await mountOpened()
    wrapper.findComponent(ElUploadStub).vm.$emit('change', { raw: new File(['x'], 'bad.xlsx') })
    await flushPromises()

    expect(wrapper.text()).toContain('解析错误（1）')
    expect(wrapper.text()).toContain('第 3 行：住址缺少省/市/区')
    const submit = wrapper.findAll('button').find((b) => b.text().startsWith('确认导入'))!
    expect(submit.attributes('disabled')).toBeDefined()
    expect(studentApi.importStudentsUpsert).not.toHaveBeenCalled()
  })

  it('部分失败时不弹成功提示，并展示失败行表格', async () => {
    excel.parseStudentImportFile.mockResolvedValue({
      rows: [{ name: '小明', gradeCode: 'G1', prices: [] }],
      errors: [],
    })
    studentApi.importStudentsUpsert.mockResolvedValue({
      total: 1,
      created: 0,
      updated: 0,
      failed: 1,
      errors: [{ row: 2, name: '小明', message: '姓名与家长电话重复' }],
    })
    const wrapper = await mountOpened()
    wrapper.findComponent(ElUploadStub).vm.$emit('change', { raw: new File(['x'], 'students.xlsx') })
    await flushPromises()
    await wrapper.findAll('button').find((b) => b.text() === '确认导入（1）')!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('导入完成：新增 0 条，更新 0 条，失败 1 条')
    expect(wrapper.text()).toContain('姓名与家长电话重复')
    expect(successSpy).not.toHaveBeenCalled()
    expect(warningSpy).not.toHaveBeenCalled()
  })
})
