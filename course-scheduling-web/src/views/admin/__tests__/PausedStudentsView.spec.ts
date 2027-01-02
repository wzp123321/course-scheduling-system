import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

const studentApi = vi.hoisted(() => ({ listStudents: vi.fn(), getStudent: vi.fn() }))
vi.mock('@/api/student', () => studentApi)

import { ElTableColumnStub, ElTableStub } from '@/components/agent/__tests__/epTableStubs'
import PausedStudentsView from '../PausedStudentsView.vue'
import type { StudentListItemVO } from '@/types/student'

const ActionDialogStub = defineComponent({
  name: 'StudentActionDialog',
  props: { modelValue: Boolean, student: Object, action: String },
  emits: ['update:modelValue', 'success'],
  setup() {
    return () => h('div', { class: 'action-dialog-stub' })
  },
})

const makeStudent = (): StudentListItemVO => {
  return {
    id: 9, name: '小明', gender: 'M', genderLabel: '男', gradeCode: 'G1', gradeLabel: '一年级',
    status: 'PAUSED', statusLabel: '暂停', parentName: '', parentPhone: '13800000000', school: '',
    address: '', remark: '', prices: [], createdAt: '', updatedAt: '',
  }
};

beforeEach(() => {
  vi.clearAllMocks()
  studentApi.listStudents.mockResolvedValue({ list: [makeStudent()], total: 1, page: 1, size: 20 })
  studentApi.getStudent.mockResolvedValue({
    ...makeStudent(),
    courses: [],
    summary: { taughtCount: 1, completedCount: 1, partialCount: 0, pendingCount: 2, pausedPendingCount: 2, deferredPendingCount: 1, liveLessonCount: 4 },
  })
})

describe('views/admin/PausedStudentsView', () => {
  it('列出暂停学生及待复课数量，并可打开恢复弹窗', async () => {
    const wrapper = mount(PausedStudentsView, {
      global: {
        plugins: [ElementPlus],
        stubs: { ElTable: ElTableStub, ElTableColumn: ElTableColumnStub, StudentActionDialog: ActionDialogStub },
      },
    })
    await flushPromises()

    expect(studentApi.listStudents).toHaveBeenCalledWith({ status: 'PAUSED', page: 1, size: 20 })
    const row = wrapper.find('.el-table__row')
    expect(row.text()).toContain('小明')
    expect(row.text()).toContain('暂停待排 2 节')
    expect(row.text()).toContain('顺延待排 1 节')

    await wrapper.findAll('button').find((b) => b.text() === '恢复上课')!.trigger('click')
    const dialog = wrapper.findComponent(ActionDialogStub)
    expect(dialog.props('action')).toBe('resume')
    expect(dialog.props('student')).toMatchObject({ id: 9 })
    dialog.vm.$emit('success', {})
    await flushPromises()
    expect(studentApi.listStudents).toHaveBeenCalledTimes(2)
  })
})
