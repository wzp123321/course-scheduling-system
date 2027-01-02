import { request } from './request'
import type { RequestConfig } from './request'
import type { PageResult } from '@/types/common'
import type {
  StudentBatchGradeReq,
  StudentBatchResultVO,
  StudentBatchStatusReq,
  StudentCreateReq,
  StudentDetailVO,
  StudentImportResultVO,
  StudentImportUpsertResultVO,
  StudentListItemVO,
  StudentListQuery,
  StudentPriceUpdateReq,
  StudentPriceVO,
  StudentReopenReq,
  StudentStateReq,
  StudentStateResultVO,
  StudentSubjectAddReq,
  StudentUpdateReq,
} from '@/types/student'

/**
 * 学生档案与状态操作接口（契约 §5 / frontend-design §3.5 端点 8–18）。
 * 返回值均为已解包 data；业务错误提示由请求层统一弹出；可选 query 由请求层 cleanParams 清洗。
 */

/** #8 POST /api/students 学生列表（姓名模糊 / 年级精确 / 状态筛选，分页，id DESC） */
export const listStudents = (query: StudentListQuery = {}): Promise<PageResult<StudentListItemVO>> => {
  if (query.subjectId) {
    return request.post<PageResult<StudentListItemVO>>('/students/filter', query)
  }
  return request.post<PageResult<StudentListItemVO>>('/students', undefined, { params: query })
};

/** #9 POST /api/students 新增学生（含分学科收费标准；自动生成课程） */
export const createStudent = (req: StudentCreateReq): Promise<StudentDetailVO> => {
  return request.post<StudentDetailVO>('/students/create', req)
};

/** #10 POST /api/students/{id} 学生详情（含课程、课次汇总） */
export const getStudent = (id: number, config?: RequestConfig): Promise<StudentDetailVO> => {
  return request.post<StudentDetailVO>(`/students/${id}`, undefined, config)
};

/** POST /api/students/import 批量导入学生（逐行建档，返回行级结果） */
export const importStudents = (rows: StudentCreateReq[]): Promise<StudentImportResultVO> => {
  return request.post<StudentImportResultVO>('/students/import', { rows })
};

/** 批量导入（支持更新与查重）：姓名+家长电话匹配已有学生则更新档案与已填单价，否则新增 */
export const importStudentsUpsert = (rows: StudentCreateReq[]): Promise<StudentImportUpsertResultVO> => {
  return request.post<StudentImportUpsertResultVO>('/students/import-upsert', { rows })
};

/** POST /api/students/{id}/delete 物理删除学生及其全部关联业务数据 */
export const deleteStudent = (id: number): Promise<null> => {
  return request.post<null>(`/students/${id}/delete`, undefined)
};

/** #11 POST /api/students/{id}/update 编辑档案（不改状态、单价、课程） */
export const updateStudent = (id: number, req: StudentUpdateReq): Promise<StudentDetailVO> => {
  return request.post<StudentDetailVO>(`/students/${id}/update`, req)
};

/** #12 POST /api/students/{id}/prices/{subjectId} 改单价（只影响之后新生成的收费单） */
export const updateStudentPrice = (
  id: number,
  subjectId: number,
  req: StudentPriceUpdateReq,
): Promise<StudentPriceVO> => {
  return request.post<StudentPriceVO>(`/students/${id}/prices/${subjectId}`, req)
};

/** 既有学生新增学科：新增收费标准与一轮在读课程，不生成课次 */
export const addStudentSubject = (id: number, req: StudentSubjectAddReq): Promise<StudentDetailVO> => {
  return request.post<StudentDetailVO>(`/students/${id}/subjects`, req)
};

/** 批量调整年级：把所选在读/暂停学生调整到同一启用年级，整批失败则回滚 */
export const batchUpdateStudentGrade = (req: StudentBatchGradeReq): Promise<StudentBatchResultVO> => {
  return request.post<StudentBatchResultVO>('/students/batch/grade', req)
};

/** 批量状态调整：暂停/恢复/结课，整批失败则回滚 */
export const batchUpdateStudentStatus = (req: StudentBatchStatusReq): Promise<StudentBatchResultVO> => {
  return request.post<StudentBatchResultVO>('/students/batch/status', req)
};

/** #13 POST /api/students/{id}/close 结课（学生与名下课程同步结课） */
export const closeStudent = (id: number, req: StudentStateReq): Promise<StudentStateResultVO> => {
  return request.post<StudentStateResultVO>(`/students/${id}/close`, req)
};

/** #14 POST /api/students/{id}/pause 暂停（未上 PENDING 课次标记暂停待排） */
export const pauseStudent = (id: number, req: StudentStateReq): Promise<StudentStateResultVO> => {
  return request.post<StudentStateResultVO>(`/students/${id}/pause`, req)
};

/** #15 POST /api/students/{id}/resume 暂停恢复（暂停待排课次转顺延待排） */
export const resumeStudent = (id: number, req: StudentStateReq): Promise<StudentStateResultVO> => {
  return request.post<StudentStateResultVO>(`/students/${id}/resume`, req)
};

/** #16 POST /api/students/{id}/withdraw 退课（整退结算，响应 settlement 非空） */
export const withdrawStudent = (id: number, req: StudentStateReq): Promise<StudentStateResultVO> => {
  return request.post<StudentStateResultVO>(`/students/${id}/withdraw`, req)
};

/** #17 POST /api/students/{id}/reopen 复课（按当天单价新建下一轮课程） */
export const reopenStudent = (id: number, req: StudentReopenReq): Promise<StudentStateResultVO> => {
  return request.post<StudentStateResultVO>(`/students/${id}/reopen`, req)
};

/** #18 学生维度操作记录：复用 api/oplog 的同一实现（不重复定义函数） */
export { listStudentOperationLogs } from './oplog'
