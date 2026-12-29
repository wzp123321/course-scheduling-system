export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  size: number
}

export interface PageQuery {
  page?: number
  size?: number
}

export interface FieldError {
  field: string
  message: string
}

export interface AttachmentVO {
  id: number
  url: string
}

export interface UploadResultVO {
  id: number
  url: string
  originalName: string
  sizeBytes: number
}

export interface EnumItem {
  code: string
  label: string
  objectType?: string
  derived?: boolean
}

export type EnumDict = Record<string, EnumItem[]>

export interface DictItem {
  code: string
  label: string
  sortOrder: number
  enabled: boolean
}

export type DictMap = Record<string, DictItem[]>

/** 行政区划联动项（省市区预制数据） */
export interface RegionVO {
  code: string
  name: string
  parentCode: string
  level: number
}

export interface OperationLogVO {
  id: number
  studentId: number
  studentName: string | null
  objectType: string
  objectTypeLabel: string
  objectId: number
  action: string
  actionLabel: string
  fromStatus: string | null
  fromStatusLabel: string | null
  toStatus: string | null
  toStatusLabel: string | null
  remark: string
  extra: Record<string, unknown> | null
  attachments: AttachmentVO[]
  actorId: number
  actorName: string
  sourceClient: string
  sourceClientLabel: string
  traceId: string | null
  createdAt: string
  reasonType?: string | null
  reasonTypeLabel?: string | null
  reasonDetail?: string | null
  reasonSourceLogId?: number | null
}

export interface Option {
  label: string
  value: string
}

/** StatusTag 的 kind：状态域（frontend-design §3.6.3） */
export type StatusKind =
  | 'lesson'
  | 'student'
  | 'course'
  | 'bill'
  | 'refund'
  | 'refundPending'
  | 'deduction'
  | 'billItemType'

/** OpConfirmDialog 确认载荷（frontend-design §3.6.1）：remark 已 trim，attachmentIds = attachments.map(a => a.id) */
export interface OpConfirmPayload {
  remark: string
  attachments: UploadResultVO[]
  attachmentIds: number[]
}
