import { cleanParams, request } from '@/api/request'
import type { PageResult } from '@/types/common'
import type { StudentBillRow, StudentLessonRow, StudentRefundRow } from './studentText'

/**
 * 学生详情抽屉的只读列表数据（frontend-design §4.3.6）：
 * 契约 §7.1 GET /api/lessons（studentId + includeDead）、§9.1 GET /api/bills（studentId）、§10.1 GET /api/refunds（studentId）。
 * 说明：课次 / 收费单 / 退费单三个 api 模块不在本泳道的交付范围，这里按冻结契约直接发起只读请求；
 * 对应 api 模块（api/lesson.ts、api/billing.ts）落地后可改为调用同一实现的具名函数。
 */

/** 学生的课次历史（含留痕 / 作废记录，lessonDate DESC 后接无日期的顺延待排） */
export function listStudentLessons(params: {
  studentId: number
  page: number
  size: number
}): Promise<PageResult<StudentLessonRow>> {
  return request.get<PageResult<StudentLessonRow>>('/lessons', {
    params: cleanParams({ studentId: params.studentId, includeDead: true, page: params.page, size: params.size }),
  })
}

/** 学生的收费单列表（month DESC, id DESC） */
export function listStudentBills(params: {
  studentId: number
  page: number
  size: number
}): Promise<PageResult<StudentBillRow>> {
  return request.get<PageResult<StudentBillRow>>('/bills', {
    params: cleanParams({ studentId: params.studentId, page: params.page, size: params.size }),
  })
}

/** 学生的退费单列表（id DESC） */
export function listStudentRefunds(params: {
  studentId: number
  page: number
  size: number
}): Promise<PageResult<StudentRefundRow>> {
  return request.get<PageResult<StudentRefundRow>>('/refunds', {
    params: cleanParams({ studentId: params.studentId, page: params.page, size: params.size }),
  })
}
