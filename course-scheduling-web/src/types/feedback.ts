/** 使用反馈类别 */
export type FeedbackCategory = 'BUG' | 'SUGGESTION' | 'OTHER'

/** 使用反馈状态（用户可见闭环） */
export type FeedbackStatus = 'NEW' | 'TRIAGED' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'

export interface FeedbackReply {
  author: 'USER' | 'DEVELOPER' | string
  content: string
  createdAt: string
}

export interface FeedbackRecord {
  id: number
  teacherId: number
  teacherName: string
  category: FeedbackCategory | string
  title: string
  content: string
  contact: string
  pageContext: string
  aiQuestions: string[]
  aiAnswers: string[]
  status: FeedbackStatus | string
  developerNote: string
  replies: FeedbackReply[]
  createdAt: string
  updatedAt: string
}

export interface FeedbackAssistReq {
  category: FeedbackCategory | ''
  title: string
  content: string
}

export interface FeedbackAssistVO {
  questions: string[]
  aiUsed: boolean
  notice: string
}

export interface FeedbackCreateReq {
  category: FeedbackCategory
  title: string
  content: string
  contact?: string
  pageContext?: string
  aiQuestions?: string[]
  aiAnswers?: string[]
}

export interface FeedbackReplyReq {
  content: string
}

export interface FeedbackInboxQuery {
  status?: FeedbackStatus | ''
  category?: FeedbackCategory | ''
  keyword?: string
}

export interface FeedbackInboxUpdateReq {
  status: FeedbackStatus
  developerNote?: string
  reply?: string
}
