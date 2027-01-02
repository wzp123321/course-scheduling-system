import { listLessons } from '@/api/lesson'
import { listBills, listRefunds } from '@/api/billing'
import type { PageResult } from '@/types/common'
import type { StudentBillRow, StudentLessonRow, StudentRefundRow } from './studentText'

/**
 * 学生详情抽屉的只读列表数据（frontend-design §4.3.6）：
 * 复用契约 §7.1 GET /api/lessons（studentId + includeDead）、§9.1 GET /api/bills（studentId）、
 * §10.1 GET /api/refunds（studentId）对应的 api/lesson.ts、api/billing.ts 具名函数，
 * 本文件只保留抽屉展示所需的行类型与参数适配。
 */

/** 学生的课次历史（含留痕 / 作废记录，lessonDate DESC 后接无日期的顺延待排） */
export const listStudentLessons = (params: {
  studentId: number
  page: number
  size: number
}): Promise<PageResult<StudentLessonRow>> => {
  return listLessons({
    studentId: params.studentId,
    includeDead: true,
    page: params.page,
    size: params.size,
  })
};

/** 学生的收费单列表（month DESC, id DESC） */
export const listStudentBills = (params: {
  studentId: number
  page: number
  size: number
}): Promise<PageResult<StudentBillRow>> => {
  return listBills({
    studentId: params.studentId,
    page: params.page,
    size: params.size,
  })
};

/** 学生的退费单列表（id DESC） */
export const listStudentRefunds = (params: {
  studentId: number
  page: number
  size: number
}): Promise<PageResult<StudentRefundRow>> => {
  return listRefunds({
    studentId: params.studentId,
    page: params.page,
    size: params.size,
  })
};
