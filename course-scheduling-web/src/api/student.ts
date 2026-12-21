import { request } from './request'
import type { RequestConfig } from './request'
import type { PageResult } from '@/types/common'
import type {
  StudentCreateReq,
  StudentDetailVO,
  StudentListItemVO,
  StudentListQuery,
  StudentPriceUpdateReq,
  StudentPriceVO,
  StudentReopenReq,
  StudentStateReq,
  StudentStateResultVO,
  StudentUpdateReq,
} from '@/types/student'

/**
 * 学生档案与状态操作接口（契约 §5 / frontend-design §3.5 端点 8–18）。
 * 返回值均为已解包 data；业务错误提示由请求层统一弹出；可选 query 由请求层 cleanParams 清洗。
 */

/** #8 GET /api/students 学生列表（姓名模糊 / 年级精确 / 状态筛选，分页，id DESC） */
export function listStudents(query: StudentListQuery = {}): Promise<PageResult<StudentListItemVO>> {
  return request.get<PageResult<StudentListItemVO>>('/students', { params: query })
}

/** #9 POST /api/students 新增学生（含分学科收费标准；自动生成课程） */
export function createStudent(req: StudentCreateReq): Promise<StudentDetailVO> {
  return request.post<StudentDetailVO>('/students', req)
}

/** #10 GET /api/students/{id} 学生详情（含课程、课次汇总） */
export function getStudent(id: number, config?: RequestConfig): Promise<StudentDetailVO> {
  return request.get<StudentDetailVO>(`/students/${id}`, config)
}

/** #11 PUT /api/students/{id} 编辑档案（不改状态、单价、课程） */
export function updateStudent(id: number, req: StudentUpdateReq): Promise<StudentDetailVO> {
  return request.put<StudentDetailVO>(`/students/${id}`, req)
}

/** #12 PUT /api/students/{id}/prices/{subjectId} 改单价（只影响之后新生成的收费单） */
export function updateStudentPrice(
  id: number,
  subjectId: number,
  req: StudentPriceUpdateReq,
): Promise<StudentPriceVO> {
  return request.put<StudentPriceVO>(`/students/${id}/prices/${subjectId}`, req)
}

/** #13 POST /api/students/{id}/close 结课（学生与名下课程同步结课） */
export function closeStudent(id: number, req: StudentStateReq): Promise<StudentStateResultVO> {
  return request.post<StudentStateResultVO>(`/students/${id}/close`, req)
}

/** #14 POST /api/students/{id}/pause 暂停（未上 PENDING 课次标记暂停待排） */
export function pauseStudent(id: number, req: StudentStateReq): Promise<StudentStateResultVO> {
  return request.post<StudentStateResultVO>(`/students/${id}/pause`, req)
}

/** #15 POST /api/students/{id}/resume 暂停恢复（暂停待排课次转顺延待排） */
export function resumeStudent(id: number, req: StudentStateReq): Promise<StudentStateResultVO> {
  return request.post<StudentStateResultVO>(`/students/${id}/resume`, req)
}

/** #16 POST /api/students/{id}/withdraw 退课（整退结算，响应 settlement 非空） */
export function withdrawStudent(id: number, req: StudentStateReq): Promise<StudentStateResultVO> {
  return request.post<StudentStateResultVO>(`/students/${id}/withdraw`, req)
}

/** #17 POST /api/students/{id}/reopen 复课（按当天单价新建下一轮课程） */
export function reopenStudent(id: number, req: StudentReopenReq): Promise<StudentStateResultVO> {
  return request.post<StudentStateResultVO>(`/students/${id}/reopen`, req)
}

/** #18 学生维度操作记录：复用 api/oplog 的同一实现（不重复定义函数） */
export { listStudentOperationLogs } from './oplog'
