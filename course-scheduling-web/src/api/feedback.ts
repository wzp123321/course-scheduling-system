import { request } from './request'
import type {
  FeedbackAssistReq,
  FeedbackAssistVO,
  FeedbackCreateReq,
  FeedbackInboxQuery,
  FeedbackInboxUpdateReq,
  FeedbackRecord,
  FeedbackReplyReq,
} from '@/types/feedback'

/** 使用反馈：教师提交、AI 辅助提问、我的反馈、开发者收件箱闭环。 */

export const assistFeedback = (req: FeedbackAssistReq): Promise<FeedbackAssistVO> => {
  return request.post<FeedbackAssistVO>('/feedback/assist', req)
};

export const submitFeedback = (req: FeedbackCreateReq): Promise<FeedbackRecord> => {
  return request.post<FeedbackRecord>('/feedback', req)
};

export const listMyFeedback = (): Promise<FeedbackRecord[]> => {
  return request.post<FeedbackRecord[]>('/feedback/mine', {})
};

export const replyFeedback = (id: number, req: FeedbackReplyReq): Promise<FeedbackRecord> => {
  return request.post<FeedbackRecord>(`/feedback/${id}/reply`, req)
};

export const listFeedbackInbox = (
  token: string,
  query: FeedbackInboxQuery = {},
): Promise<FeedbackRecord[]> => {
  return request.post<FeedbackRecord[]>('/feedback/inbox/list', query, {
    headers: { 'X-Feedback-Inbox-Token': token },
  })
};

export const updateFeedbackInbox = (
  token: string,
  id: number,
  req: FeedbackInboxUpdateReq,
): Promise<FeedbackRecord> => {
  return request.post<FeedbackRecord>(`/feedback/inbox/${id}/update`, req, {
    headers: { 'X-Feedback-Inbox-Token': token },
  })
};
