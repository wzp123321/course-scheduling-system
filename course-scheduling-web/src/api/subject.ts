import { request } from './request'
import type { SubjectVO } from '@/types/subject'

/**
 * #7 POST /api/subjects 学科只读列表（契约 §4.1）
 * `enabledOnly` 仅传 `true`（不传即全部学科）；无任何学科写接口。
 */
export const listSubjects = (params?: { enabledOnly?: boolean }): Promise<SubjectVO[]> => {
  return request.post<SubjectVO[]>('/subjects', undefined, {
    params: params?.enabledOnly === true ? { enabledOnly: true } : undefined,
  })
};
