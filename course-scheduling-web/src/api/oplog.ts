import { request } from './request'
import type { OperationLogVO, PageQuery, PageResult } from '@/types/common'

export interface StudentOperationLogQuery extends PageQuery {
  /** 可选：按 objectType code 过滤（LESSON / BILL / REFUND / REFUND_PENDING / STUDENT） */
  objectType?: string
}

/**
 * #18 GET /api/students/{id}/operation-logs 学生维度操作记录（契约 §5.7）
 * 合并该学生相关的全部操作记录（课次、收费单、退费单、未挂账退款、学生本身），按 createdAt DESC 倒序分页。
 */
export function listStudentOperationLogs(
  id: number,
  query: StudentOperationLogQuery = {},
): Promise<PageResult<OperationLogVO>> {
  return request.get<PageResult<OperationLogVO>>(`/students/${id}/operation-logs`, { params: query })
}
