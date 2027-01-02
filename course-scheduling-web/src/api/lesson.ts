import { request } from './request'
import type { RequestConfig } from './request'
import type { PageResult } from '@/types/common'
import type {
  LessonActionVO,
  LessonBatchReq,
  LessonBatchResultVO,
  LessonBackfillReq,
  LessonCompleteReq,
  LessonCorrectReq,
  LessonDetailVO,
  LessonLeaveReq,
  LessonLegacyQuery,
  LessonListQuery,
  LessonListItemVO,
  LessonNoteReq,
  LessonNoteVO,
  LessonPartialReq,
} from '@/types/lesson'

/**
 * 课次接口（契约 §7.1–7.5 / frontend-design §3.5 端点 24–31）。
 * 返回值均为已解包 data；业务错误提示由请求层统一弹出；可选 query 由请求层 cleanParams 清洗。
 */

/** #24 POST /api/lessons 课次列表（月份/日期区间/学生/学科/状态/含留痕，分页） */
export const listLessons = (query: LessonListQuery = {}): Promise<PageResult<LessonListItemVO>> => {
  return request.post<PageResult<LessonListItemVO>>('/lessons', undefined, { params: query })
};

/** 管理端历史遗留待上课列表（早于上月的待上课且未暂停待排，跨月份分页） */
export const listLegacyPendingLessons = (
  query: LessonLegacyQuery = {},
): Promise<PageResult<LessonListItemVO>> => {
  return request.post<PageResult<LessonListItemVO>>('/lessons/legacy-pending', query)
};

/** #25 POST /api/lessons/{id} 课次详情（含课后记录 note 与对象维度操作记录 operationLogs） */
export const getLesson = (id: number, config?: RequestConfig): Promise<LessonDetailVO> => {
  return request.post<LessonDetailVO>(`/lessons/${id}`, undefined, config)
};

/** #26 POST /api/lessons/{id}/complete 完成（PENDING → COMPLETED，可选课后记录） */
export const completeLesson = (id: number, req: LessonCompleteReq): Promise<LessonActionVO> => {
  return request.post<LessonActionVO>(`/lessons/${id}/complete`, req)
};

/** #27 POST /api/lessons/{id}/partial 部分上课（PENDING → PARTIAL，须传 actualMinutes） */
export const partialLesson = (id: number, req: LessonPartialReq): Promise<LessonActionVO> => {
  return request.post<LessonActionVO>(`/lessons/${id}/partial`, req)
};

/** #28 POST /api/lessons/{id}/leave 请假（PENDING → LEAVE，并生成一条顺延待排） */
export const leaveLesson = (id: number, req: LessonLeaveReq): Promise<LessonActionVO> => {
  return request.post<LessonActionVO>(`/lessons/${id}/leave`, req)
};

/** #29 POST /api/lessons/{id}/correct 后台纠错（已完成/部分上课 ↔ 请假，无日期限制） */
export const correctLesson = (id: number, req: LessonCorrectReq): Promise<LessonActionVO> => {
  return request.post<LessonActionVO>(`/lessons/${id}/correct`, req)
};

/** 实上时长纠错（已完成 ↔ 部分上课，或部分上课调整实上时长；不改请假与顺延记录） */
export const correctLessonActual = (id: number, req: LessonCorrectReq): Promise<LessonActionVO> => {
  return request.post<LessonActionVO>(`/lessons/${id}/correct-actual`, req)
};

/** 批量完成或请假：服务端逐节复用既有规则，任一节失败整批回滚 */
export const batchLessons = (req: LessonBatchReq): Promise<LessonBatchResultVO> => {
  return request.post<LessonBatchResultVO>('/lessons/batch', req)
};

/** 管理端历史遗留待上课补录（仅管理后台来源，复用既有状态流转） */
export const backfillLesson = (id: number, req: LessonBackfillReq): Promise<LessonActionVO> => {
  return request.post<LessonActionVO>(`/lessons/${id}/backfill`, req)
};

/** #30 POST /api/lessons/{id}/note 课后记录补录（课次须 COMPLETED/PARTIAL 且尚无记录） */
export const createLessonNote = (id: number, req: LessonNoteReq): Promise<LessonNoteVO> => {
  return request.post<LessonNoteVO>(`/lessons/${id}/note`, req)
};

/** #31 POST /api/lessons/{id}/note/update 课后记录修改（全量覆盖三项） */
export const updateLessonNote = (id: number, req: LessonNoteReq): Promise<LessonNoteVO> => {
  return request.post<LessonNoteVO>(`/lessons/${id}/note/update`, req)
};
