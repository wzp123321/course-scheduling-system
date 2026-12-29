import { beforeEach, describe, expect, it, vi } from 'vitest'

const request = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  delete: vi.fn(),
  upload: vi.fn(),
}))

vi.mock('@/api/request', () => ({ request, default: request }))

import {
  changePassword,
  getMe,
  login,
  register,
  updateProfile,
} from '../auth'
import {
  getBill,
  getRefund,
  listBills,
  listRefundPendings,
  listRefunds,
  markBillPaid,
  markRefundRefunded,
  revokeBillPaid,
  transferRefundPending,
} from '../billing'
import { getDashboardStats } from '../dashboard'
import { uploadImage } from '../file'
import {
  assistFeedback,
  listFeedbackInbox,
  listMyFeedback,
  replyFeedback,
  submitFeedback,
  updateFeedbackInbox,
} from '../feedback'
import {
  batchLessons,
  completeLesson,
  createLessonNote,
  correctLesson,
  correctLessonActual,
  getLesson,
  leaveLesson,
  listLessons,
  partialLesson,
  updateLessonNote,
} from '../lesson'
import { getEnums } from '../meta'
import { listGlobalOperationLogs, listStudentOperationLogs } from '../oplog'
import { getSchedule, getScheduleGrid, saveSchedule } from '../schedule'
import { createSlot, deleteSlot, listSlots, sortSlots, updateSlot } from '../slot'
import {
  addStudentSubject,
  batchUpdateStudentGrade,
  batchUpdateStudentStatus,
  closeStudent,
  createStudent,
  getStudent,
  importStudentsUpsert,
  listStudents,
  pauseStudent,
  reopenStudent,
  resumeStudent,
  updateStudent,
  updateStudentPrice,
  withdrawStudent,
} from '../student'
import { listSubjects } from '../subject'
import {
  getWorkbenchMissedLessons,
  getWorkbenchMonthLessons,
  getWorkbenchOverview,
} from '../workbench'

beforeEach(() => {
  for (const fn of Object.values(request)) fn.mockReset()
  for (const fn of Object.values(request)) fn.mockResolvedValue(undefined)
})

describe('api/auth 契约', () => {
  it('register / login 用 POST 且 skipAuth；teachers/me 用 GET / PUT', () => {
    register({ phone: '13800138000', password: 'password1' })
    expect(request.post).toHaveBeenCalledWith(
      '/auth/register',
      { phone: '13800138000', password: 'password1' },
      { meta: { skipAuth: true } },
    )

    login({ phone: '13800138000', password: 'password1' })
    expect(request.post).toHaveBeenCalledWith(
      '/auth/login',
      { phone: '13800138000', password: 'password1' },
      { meta: { skipAuth: true } },
    )

    getMe()
    expect(request.post).toHaveBeenCalledWith('/teachers/me', undefined)

    updateProfile({ name: '李老师', city: '北京' })
    expect(request.post).toHaveBeenCalledWith('/teachers/me/profile', { name: '李老师', city: '北京' })

    changePassword({ oldPassword: 'old-pass1', newPassword: 'new-pass1' })
    expect(request.post).toHaveBeenCalledWith('/teachers/me/password', {
      oldPassword: 'old-pass1',
      newPassword: 'new-pass1',
    })
  })
})

describe('api/meta、subject、dashboard', () => {
  it('getEnums / listSubjects / getDashboardStats 的路径与参数', () => {
    getEnums()
    expect(request.post).toHaveBeenCalledWith('/meta/enums', undefined)

    listSubjects()
    expect(request.post).toHaveBeenLastCalledWith('/subjects', undefined, { params: undefined })
    listSubjects({ enabledOnly: false })
    expect(request.post).toHaveBeenLastCalledWith('/subjects', undefined, { params: undefined })
    listSubjects({ enabledOnly: true })
    expect(request.post).toHaveBeenLastCalledWith('/subjects', undefined, { params: { enabledOnly: true } })

    getDashboardStats('2027-02')
    expect(request.post).toHaveBeenLastCalledWith('/dashboard/stats', undefined, { params: { month: '2027-02' } })
  })
})

describe('api/student 契约', () => {
  it('列表 / 建档 / 详情 / 编辑路径与方法', () => {
    const query = { keyword: '张', page: 1, size: 20 }
    listStudents(query)
    expect(request.post).toHaveBeenCalledWith('/students', undefined, { params: query })

    listStudents({ ...query, subjectId: 2 })
    expect(request.post).toHaveBeenLastCalledWith('/students/filter', { ...query, subjectId: 2 })

    createStudent({ name: '张伟', gradeCode: 'SENIOR_1', prices: [{ subjectId: 1, unitPrice: 20000 }] })
    expect(request.post).toHaveBeenCalledWith('/students/create', {
      name: '张伟',
      gradeCode: 'SENIOR_1',
      prices: [{ subjectId: 1, unitPrice: 20000 }],
    })

    const config = { meta: { silentError: true } }
    getStudent(9, config)
    expect(request.post).toHaveBeenCalledWith('/students/9', undefined, config)

    updateStudent(9, { name: '张伟', gradeCode: 'SENIOR_2' })
    expect(request.post).toHaveBeenCalledWith('/students/9/update', { name: '张伟', gradeCode: 'SENIOR_2' })

    updateStudentPrice(9, 2, { unitPrice: 18000 })
    expect(request.post).toHaveBeenCalledWith('/students/9/prices/2', { unitPrice: 18000 })

    addStudentSubject(9, { subjectId: 2, unitPrice: 18000 })
    expect(request.post).toHaveBeenCalledWith('/students/9/subjects', { subjectId: 2, unitPrice: 18000 })

    importStudentsUpsert([{ name: '张伟', gradeCode: 'SENIOR_1', prices: [{ subjectId: 1, unitPrice: 20000 }] }])
    expect(request.post).toHaveBeenLastCalledWith('/students/import-upsert', {
      rows: [{ name: '张伟', gradeCode: 'SENIOR_1', prices: [{ subjectId: 1, unitPrice: 20000 }] }],
    })

    batchUpdateStudentGrade({ studentIds: [1, 2], targetGradeCode: 'SENIOR_2' })
    expect(request.post).toHaveBeenLastCalledWith('/students/batch/grade', {
      studentIds: [1, 2],
      targetGradeCode: 'SENIOR_2',
    })

    batchUpdateStudentStatus({
      studentIds: [1, 2],
      action: 'pause',
      reasonType: 'FAMILY',
      reasonDetail: '家里有事',
    })
    expect(request.post).toHaveBeenLastCalledWith('/students/batch/status', {
      studentIds: [1, 2],
      action: 'pause',
      reasonType: 'FAMILY',
      reasonDetail: '家里有事',
    })
  })

  it('五类状态操作路径与请求体（复课含 prices）', () => {
    const req = { remark: '原因', attachmentIds: [1, 2] }
    closeStudent(9, req)
    expect(request.post).toHaveBeenCalledWith('/students/9/close', req)
    pauseStudent(9, req)
    expect(request.post).toHaveBeenCalledWith('/students/9/pause', req)
    resumeStudent(9, req)
    expect(request.post).toHaveBeenCalledWith('/students/9/resume', req)
    withdrawStudent(9, req)
    expect(request.post).toHaveBeenCalledWith('/students/9/withdraw', req)

    const reopen = { ...req, prices: [{ subjectId: 1, unitPrice: 21000 }] }
    reopenStudent(9, reopen)
    expect(request.post).toHaveBeenCalledWith('/students/9/reopen', reopen)
  })

  it('学生维度操作记录复用 oplog 路径', () => {
    listStudentOperationLogs(9, { page: 1, size: 10, objectType: 'LESSON' })
    expect(request.post).toHaveBeenCalledWith('/students/9/operation-logs', undefined, {
      params: { page: 1, size: 10, objectType: 'LESSON' },
    })
  })

  it('全局操作记录查询端点', () => {
    listGlobalOperationLogs({
      page: 1,
      size: 20,
      studentId: 9,
      objectType: 'BILL',
      action: 'BILL_MARK_PAID',
      fromDate: '2026-12-01',
      toDate: '2026-12-31',
      keyword: '收款',
    })
    expect(request.post).toHaveBeenCalledWith('/operation-logs', undefined, {
      params: {
        page: 1,
        size: 20,
        studentId: 9,
        objectType: 'BILL',
        action: 'BILL_MARK_PAID',
        fromDate: '2026-12-01',
        toDate: '2026-12-31',
        keyword: '收款',
      },
    })
  })
})

describe('api/lesson 契约', () => {
  it('列表 / 详情与 5 个动作端点', () => {
    listLessons({ month: '2027-02', status: 'PENDING' })
    expect(request.post).toHaveBeenCalledWith('/lessons', undefined, { params: { month: '2027-02', status: 'PENDING' } })

    const config = { meta: { silentError: true } }
    getLesson(7, config)
    expect(request.post).toHaveBeenCalledWith('/lessons/7', undefined, config)

    completeLesson(7, { remark: '完成' })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/complete', { remark: '完成' })
    partialLesson(7, { actualMinutes: 60 })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/partial', { actualMinutes: 60 })
    leaveLesson(7, { reasonType: 'ILLNESS', reasonDetail: '发烧', remark: '病假' })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/leave', { reasonType: 'ILLNESS', reasonDetail: '发烧', remark: '病假' })
    correctLesson(7, { targetStatus: 'LEAVE', reasonType: 'FAMILY', reasonDetail: '家中有事', remark: '纠错' })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/correct', { targetStatus: 'LEAVE', reasonType: 'FAMILY', reasonDetail: '家中有事', remark: '纠错' })
    correctLessonActual(7, { targetStatus: 'PARTIAL', actualMinutes: 60, remark: '调整实上时长' })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/correct-actual', { targetStatus: 'PARTIAL', actualMinutes: 60, remark: '调整实上时长' })
    batchLessons({ lessonIds: [7, 8], action: 'COMPLETED', remark: '批量完成' })
    expect(request.post).toHaveBeenCalledWith('/lessons/batch', { lessonIds: [7, 8], action: 'COMPLETED', remark: '批量完成' })
  })

  it('课后备注新增用 POST、修改用 PUT', () => {
    createLessonNote(7, { content: '表现不错' })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/note', { content: '表现不错' })
    updateLessonNote(7, { content: '修改后的内容' })
    expect(request.post).toHaveBeenCalledWith('/lessons/7/note/update', { content: '修改后的内容' })
  })
})

describe('api/schedule 与 slot 契约', () => {
  it('排课网格查询、保存与别名', () => {
    const params = { subjectId: 1, month: '2027-02' }
    const config = { meta: { silentError: true } }
    getSchedule(params, config)
    expect(request.post).toHaveBeenCalledWith('/schedule', undefined, { params, ...config })
    expect(getScheduleGrid).toBe(getSchedule)

    const payload = {
      subjectId: 1,
      month: '2027-02',
      changes: [{ clientId: 'c1', type: 'ADD' as const, studentId: 3, date: '2027-02-06', slotId: 2 }],
    }
    saveSchedule(payload, config)
    expect(request.post).toHaveBeenCalledWith('/schedule/save', payload, config)
  })

  it('时段列表 / 新增 / 编辑 / 删除 / 排序', () => {
    listSlots()
    expect(request.post).toHaveBeenCalledWith('/slots', undefined)

    createSlot({ name: '上午', startTime: '09:00', endTime: '10:30' })
    expect(request.post).toHaveBeenCalledWith('/slots/create', { name: '上午', startTime: '09:00', endTime: '10:30' })

    updateSlot(5, { name: '下午', startTime: '14:00', endTime: '15:30' })
    expect(request.post).toHaveBeenCalledWith('/slots/5', { name: '下午', startTime: '14:00', endTime: '15:30' })

    deleteSlot(5)
    expect(request.post).toHaveBeenCalledWith('/slots/5/delete', undefined)

    sortSlots({ slotIds: [3, 1, 2] })
    expect(request.post).toHaveBeenCalledWith('/slots/sort', { slotIds: [3, 1, 2] })
  })
})

describe('api/billing 契约', () => {
  it('收费单列表 / 详情 / 标记已收 / 撤销收款', () => {
    listBills({ month: '2027-02', status: 'UNPAID' })
    expect(request.post).toHaveBeenCalledWith('/bills', undefined, { params: { month: '2027-02', status: 'UNPAID' } })

    listBills()
    expect(request.post).toHaveBeenLastCalledWith('/bills', undefined, { params: {} })

    getBill(3)
    expect(request.post).toHaveBeenCalledWith('/bills/3', undefined)

    markBillPaid(3, { paidDate: '2027-02-05', remark: '现金', attachmentIds: [9] })
    expect(request.post).toHaveBeenCalledWith('/bills/3/mark-paid', {
      paidDate: '2027-02-05',
      remark: '现金',
      attachmentIds: [9],
    })

    revokeBillPaid(3, { remark: '撤销', attachmentIds: [] })
    expect(request.post).toHaveBeenCalledWith('/bills/3/revoke-paid', { remark: '撤销', attachmentIds: [] })
  })

  it('退费单与未挂账退款（跨月，无月份过滤）', () => {
    listRefunds({ status: 'PENDING_REFUND', page: 2 })
    expect(request.post).toHaveBeenCalledWith('/refunds', undefined, { params: { status: 'PENDING_REFUND', page: 2 } })

    getRefund(4)
    expect(request.post).toHaveBeenCalledWith('/refunds/4', undefined)

    markRefundRefunded(4, { refundDate: '2027-02-06', remark: '已转账' })
    expect(request.post).toHaveBeenCalledWith('/refunds/4/mark-refunded', {
      refundDate: '2027-02-06',
      remark: '已转账',
    })

    listRefundPendings({ status: 'PENDING' })
    expect(request.post).toHaveBeenCalledWith('/refund-pendings', undefined, { params: { status: 'PENDING' } })

    transferRefundPending(6, { remark: '已转线下', attachmentIds: [3] })
    expect(request.post).toHaveBeenCalledWith('/refund-pendings/6/transfer', {
      remark: '已转线下',
      attachmentIds: [3],
    })
  })
})

describe('api/workbench 契约', () => {
  it('overview / month-lessons / missed-lessons 查询参数透传', () => {
    getWorkbenchOverview()
    expect(request.post).toHaveBeenCalledWith('/workbench/overview', undefined, { params: {} })

    getWorkbenchOverview({ date: '2027-02-06' })
    expect(request.post).toHaveBeenLastCalledWith('/workbench/overview', undefined, { params: { date: '2027-02-06' } })

    getWorkbenchMonthLessons({ month: '2027-02', subjectId: 1, includeDead: true })
    expect(request.post).toHaveBeenCalledWith('/workbench/month-lessons', undefined, {
      params: { month: '2027-02', subjectId: 1, includeDead: true },
    })

    getWorkbenchMissedLessons({ month: '2027-01' })
    expect(request.post).toHaveBeenCalledWith('/workbench/missed-lessons', undefined, { params: { month: '2027-01' } })
  })
})

describe('api/file 图片上传', () => {
  it('表单字段为 file，仅文件存在时上报进度百分比', async () => {
    request.upload.mockImplementation(async (_url: string, _form: FormData, config: { onUploadProgress?: (e: { loaded: number; total?: number }) => void }) => {
      config.onUploadProgress?.({ loaded: 50, total: 100 })
      return { id: 1, url: '/uploads/1.jpg', originalName: 'a.jpg', sizeBytes: 10 }
    })
    const progress = vi.fn()
    const file = new File(['abc'], 'a.jpg', { type: 'image/jpeg' })
    const result = await uploadImage(file, progress)

    expect(request.upload).toHaveBeenCalledTimes(1)
    const [url, form, config] = request.upload.mock.calls[0]
    expect(url).toBe('/files/upload')
    expect(form).toBeInstanceOf(FormData)
    expect((form as FormData).get('file')).toBe(file)
    expect(typeof config.onUploadProgress).toBe('function')
    expect(progress).toHaveBeenCalledWith(50)
    expect(result).toEqual({ id: 1, url: '/uploads/1.jpg', originalName: 'a.jpg', sizeBytes: 10 })
  })

  it('无 progress 回调 / 无 total 时不抛错', async () => {
    request.upload.mockImplementation(async (_url: string, _form: FormData, config: { onUploadProgress?: (e: { loaded: number; total?: number }) => void }) => {
      config.onUploadProgress?.({ loaded: 20 })
      return { id: 2, url: '/uploads/2.jpg', originalName: 'b.png', sizeBytes: 20 }
    })
    const file = new File(['abc'], 'b.png', { type: 'image/png' })
    await expect(uploadImage(file)).resolves.toMatchObject({ id: 2 })
  })
})

describe('api/feedback 使用反馈契约', () => {
  it('AI 辅助提问与提交/我的反馈/追加说明路径', () => {
    assistFeedback({ category: 'BUG', title: '标题', content: '描述' })
    expect(request.post).toHaveBeenLastCalledWith('/feedback/assist', {
      category: 'BUG',
      title: '标题',
      content: '描述',
    })

    submitFeedback({ category: 'SUGGESTION', title: '建议', content: '希望能筛选' })
    expect(request.post).toHaveBeenLastCalledWith('/feedback', {
      category: 'SUGGESTION',
      title: '建议',
      content: '希望能筛选',
    })

    listMyFeedback()
    expect(request.post).toHaveBeenLastCalledWith('/feedback/mine', {})

    replyFeedback(7, { content: '补充说明' })
    expect(request.post).toHaveBeenLastCalledWith('/feedback/7/reply', { content: '补充说明' })
  })

  it('开发者收件箱请求携带口令请求头', () => {
    listFeedbackInbox('secret', { status: 'NEW', keyword: '排课' })
    expect(request.post).toHaveBeenLastCalledWith(
      '/feedback/inbox/list',
      { status: 'NEW', keyword: '排课' },
      { headers: { 'X-Feedback-Inbox-Token': 'secret' } },
    )

    updateFeedbackInbox('secret', 7, { status: 'RESOLVED', reply: '已修复' })
    expect(request.post).toHaveBeenLastCalledWith(
      '/feedback/inbox/7/update',
      { status: 'RESOLVED', reply: '已修复' },
      { headers: { 'X-Feedback-Inbox-Token': 'secret' } },
    )
  })
})
