import { request } from './request'
import type { OperationLogVO, PageQuery, PageResult } from '@/types/common'

export interface StudentOperationLogQuery extends PageQuery {
  /** 可选：按 objectType code 过滤（LESSON / BILL / REFUND / REFUND_PENDING / STUDENT） */
  objectType?: string
}

export interface GlobalOperationLogQuery extends PageQuery {
  studentId?: number
  objectType?: string
  action?: string
  sourceClient?: string
  actorId?: number
  fromDate?: string
  toDate?: string
  keyword?: string
}

/** POST /api/operation-logs 全局操作记录分页查询（教师隔离，组合筛选均可空） */
export const listGlobalOperationLogs = (
  query: GlobalOperationLogQuery = {},
): Promise<PageResult<OperationLogVO>> => {
  return request.post<PageResult<OperationLogVO>>('/operation-logs', undefined, { params: query })
};

/**
 * #18 POST /api/students/{id}/operation-logs 学生维度操作记录（契约 §5.7）
 * 合并该学生相关的全部操作记录（课次、收费单、退费单、未挂账退款、学生本身），按 createdAt DESC 倒序分页。
 */
export const listStudentOperationLogs = (
  id: number,
  query: StudentOperationLogQuery = {},
): Promise<PageResult<OperationLogVO>> => {
  return request.post<PageResult<OperationLogVO>>(`/students/${id}/operation-logs`, undefined, { params: query })
};
