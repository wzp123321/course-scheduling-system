/**
 * 领域类型定义（一次性定全，后续波次不改本文件）。
 * 字段唯一来源：docs/design/api-contract.md（含 §11 增量契约）。
 * 金额单位「分」，时长单位「分钟」，时间均为东八区字符串。
 */

// ---------- 枚举 code（唯一来源 POST /api/meta/enums，前端仅按 code 引用） ----------

export type LessonStatus =
  | 'PENDING'
  | 'COMPLETED'
  | 'PARTIAL'
  | 'DEFERRED_PENDING'
  | 'DEFERRED_SCHEDULED'
  | 'RESCHEDULED'
  | 'LEAVE'
  | 'CANCELLED'
  | 'PAUSED_PENDING';

export type BillStatus = 'UNPAID' | 'PAID' | 'CANCELLED';
export type BillItemType = 'NORMAL' | 'PRIOR_MONTH';
export type DeductionState = 'PENDING' | 'BILLED' | 'UNBILLED_REFUND' | null;
export type OriginType = 'NEW' | 'RESCHEDULE' | 'DEFER' | 'MAKEUP';
export type RefundPendingStatus = 'PENDING' | 'PROCESSED';
export type ReasonState = 'STRUCTURED' | 'LEGACY' | 'MISSING' | 'NONE';

// ---------- 公共对象 ----------

export interface Attachment {
  id: number;
  url: string;
}

export interface OperationLog {
  id: number;
  studentId: number | null;
  studentName: string | null;
  objectType: string;
  objectTypeLabel: string;
  objectId: number;
  action: string;
  actionLabel: string;
  fromStatus: string | null;
  fromStatusLabel: string | null;
  toStatus: string | null;
  toStatusLabel: string | null;
  remark: string;
  extra: Record<string, unknown> | null;
  attachments: Attachment[];
  actorId: number;
  actorName: string;
  sourceClient: string;
  sourceClientLabel: string;
  traceId: string | null;
  reasonType: string | null;
  reasonTypeLabel: string | null;
  reasonDetail: string | null;
  reasonSourceLogId: number | null;
  createdAt: string;
}

export interface PageResult<T> {
  list: T[];
  total: number;
  page: number;
  size: number;
}

export interface DictItem {
  code: string;
  label: string;
  sortOrder: number;
  enabled: boolean;
}

// ---------- 账号 / 教师 ----------

export interface Teacher {
  id: number;
  phone: string;
  name: string;
  city: string;
  openid: string | null;
  profileCompleted: boolean;
  lastLoginAt: string | null;
  createdAt: string;
  /** 管理端新手指引清单关闭时间（未关闭为 null） */
  adminChecklistDismissedAt: string | null;
  /** 工作台一次性指引已读时间（未读为 null） */
  workbenchGuideSeenAt: string | null;
  /** 小程序一次性 4 格导览已读时间（未读为 null） */
  miniappGuideSeenAt: string | null;
}

/** §2.1 LoginResultVO（登录 / 微信绑定 / 令牌续期共用） */
export interface LoginResult {
  token: string;
  teacher: Teacher;
}

// ---------- 课次 ----------

export interface LessonNote {
  lessonId: number;
  content: string;
  homework: string;
  feedback: string;
  createdAt: string;
  updatedAt: string;
}

/** §1.6 LessonListItemVO（含 §11.3 追加的 deferredFromDate） */
export interface Lesson {
  id: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  courseId: number;
  lessonDate: string | null;
  slotId: number | null;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  plannedMinutes: number;
  actualMinutes: number | null;
  shortMinutes: number;
  status: string;
  statusLabel: string;
  pausedPending: boolean;
  originType: string;
  originTypeLabel: string;
  isMakeup: boolean;
  originLessonId: number | null;
  originLessonDate: string | null;
  billId: number | null;
  billMonth: string | null;
  deductionState: string | null;
  deductionStateLabel: string | null;
  deductionAmount: number;
  remark: string;
  hasNote: boolean;
  deferredFromDate: string | null;
  createdAt: string;
  updatedAt: string;
}

/** §1.6 LessonDetailVO */
export interface LessonDetail extends Lesson {
  note: LessonNote | null;
  operationLogs: OperationLog[];
}

/** §1.6 LessonActionVO */
export interface LessonAction {
  lesson: LessonDetail;
  deferredLessonId: number | null;
  cancelledDeferredLessonId: number | null;
}

export interface LessonNoteInput {
  content?: string;
  homework?: string;
  feedback?: string;
}

export interface CompleteLessonPayload {
  remark?: string;
  attachmentIds?: number[];
  note?: LessonNoteInput;
}

export interface PartialLessonPayload extends CompleteLessonPayload {
  actualMinutes: number;
}

export interface LeaveLessonPayload {
  reasonType: string;
  reasonDetail: string;
  remark?: string;
  attachmentIds?: number[];
}

// ---------- 工作台 ----------

/** §14 WorkbenchLessonVO */
export interface WorkbenchLesson {
  lessonId: number;
  studentId: number;
  studentName: string;
  subjectId: number;
  subjectName: string;
  lessonDate: string;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  plannedMinutes: number;
  actualMinutes: number | null;
  shortMinutes: number;
  status: string;
  statusLabel: string;
  pausedPending: boolean;
  isMakeup: boolean;
  billId: number | null;
  operable: boolean;
  /** 折价单价快照 P（分），无则 null；部分上课折价实时预览用（契约 §14 WorkbenchLessonVO） */
  unitPrice?: number | null;
}

export interface WorkbenchOverviewStats {
  todayLessonCount: number;
  monthPendingCount: number;
  todoCount: number;
  missedCount: number;
}

/** §1.6 RefundPendingVO */
export interface RefundPending {
  id: number;
  studentId: number;
  studentName: string;
  sourceLessonId: number;
  sourceMonth: string;
  sourceLessonDate: string | null;
  subjectId: number;
  subjectName: string;
  shortMinutes: number;
  plannedMinutes: number;
  amount: number;
  status: RefundPendingStatus;
  statusLabel: string;
  processedAt: string | null;
  remark: string;
  createdAt: string;
}

/** §14.1 WorkbenchOverviewVO */
export interface WorkbenchOverview {
  date: string;
  month: string;
  stats: WorkbenchOverviewStats;
  todayLessons: WorkbenchLesson[];
  todos: RefundPending[];
}

/** §14.2 工作台本月排课响应 */
export interface MonthLessonsResult {
  month: string;
  subjectId: number | null;
  total: number;
  lessons: WorkbenchLesson[];
  page: number;
  size: number;
  weeklyCounts: number[];
}

// ---------- 月度上课情况（§11.4） ----------

export interface AttendanceSlot {
  key: string;
  slotName: string;
  slotStart: string;
  slotEnd: string;
}

export interface AttendanceReason {
  state: ReasonState;
  type: string | null;
  typeLabel: string | null;
  detail: string | null;
  attachments: Attachment[];
}

export interface MakeupInfo {
  lessonId: number;
  lessonDate: string;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  status: string;
}

export interface AttendanceLesson {
  lesson: Lesson;
  reason: AttendanceReason;
  relatedDeferredLessonId: number | null;
  originalDate: string | null;
  makeup: MakeupInfo | null;
  actorName: string;
  operatedAt: string;
  action: string;
  actionLabel: string;
}

/** §11.4 summary：月度上课情况汇总 */
export interface AttendanceSummary {
  completedCount: number;
  partialCount: number;
  leaveCount: number;
  pausedPendingCount: number;
  waitingCount: number;
  attendedCount: number;
  notAttendedCount: number;
  actualMinutes: number;
  shortMinutes: number;
  makeupAttendedCount: number;
}

export interface AttendanceDeferralInfo {
  items: AttendanceLesson[];
  currentPendingCount: number;
  currentScheduledCount: number;
  historyPendingCount: number;
  historyPendingMonths: { month: string; count: number }[];
}

export interface AttendanceResult {
  month: string;
  today: string;
  slots: AttendanceSlot[];
  lessons: AttendanceLesson[];
  summary: AttendanceSummary;
  deferrals: AttendanceDeferralInfo;
}

/** 按学生聚合的实际上课明细（客户端从 AttendanceResult.lessons 分组投影，非服务端结构） */
export interface StudentAttendance {
  studentId: number;
  studentName: string;
  lessons: AttendanceLesson[];
  attendedCount: number;
  leaveCount: number;
  actualMinutes: number;
}

// ---------- 收费单 ----------

export interface BillItem {
  id: number;
  subjectId: number;
  subjectName: string;
  itemType: BillItemType;
  itemTypeLabel: string;
  sourceMonth: string;
  lessonCount: number;
  unitPrice: number;
  subtotal: number;
}

export interface BillDeduction {
  id: number;
  lessonId: number;
  subjectId: number;
  subjectName: string;
  sourceMonth: string;
  sourceLessonDate: string | null;
  shortMinutes: number;
  plannedMinutes: number;
  deductionAmount: number;
}

/** §1.6 BillListItemVO */
export interface Bill {
  id: number;
  month: string;
  studentId: number;
  studentName: string;
  totalAmount: number;
  status: BillStatus;
  statusLabel: string;
  paidDate: string | null;
  remark: string;
  items: BillItem[];
  deductionTotal: number;
  deductions: BillDeduction[];
  createdAt: string;
  updatedAt: string;
}

/** §1.6 BillDetailVO */
export interface BillDetail extends Bill {
  operationLogs: OperationLog[];
}

// ---------- 文件上传 ----------

export interface UploadResult {
  id: number;
  url: string;
  originalName: string;
  sizeBytes: number;
}

// ---------- 元数据（§3.1 枚举字典 / §11.1 数据字典 / §4.1 学科） ----------

/** §3.1 枚举项通用形状 {code,label} */
export interface EnumItem {
  code: string;
  label: string;
}

/** §3.1 operationAction 项额外带 objectType */
export interface OperationActionEnumItem extends EnumItem {
  objectType: string;
}

/** §3.1 lessonStatus 中派生展示态项额外带 derived（PAUSED_PENDING） */
export interface LessonStatusEnumItem extends EnumItem {
  derived?: boolean;
}

/** §3.1 POST /api/meta/enums 响应 data：枚举名 → 枚举项数组 */
export interface MetaEnums {
  lessonStatus: LessonStatusEnumItem[];
  studentStatus: EnumItem[];
  courseStatus: EnumItem[];
  billStatus: EnumItem[];
  billItemType: EnumItem[];
  refundStatus: EnumItem[];
  refundPendingStatus: EnumItem[];
  originType: EnumItem[];
  deductionState: EnumItem[];
  sourceClient: EnumItem[];
  objectType: EnumItem[];
  operationAction: OperationActionEnumItem[];
  gender: EnumItem[];
  scheduleChangeType: EnumItem[];
  scheduleConflictReason: EnumItem[];
  billGenerateAction: EnumItem[];
  deferredOutcome: EnumItem[];
}

/** §11.1 字典类型（本轮仅 grade、attendance_reason） */
export type MetaDictType = 'grade' | 'attendance_reason';

/** §11.1 POST /api/meta/dicts 响应 data（项为 DictItem，含停用项，按 sortOrder 升序） */
export type MetaDicts = Record<MetaDictType, DictItem[]>;

/** §4.1 SubjectVO（学科只读列表项，非分页） */
export interface Subject {
  id: number;
  name: string;
  enabled: boolean;
  sortOrder: number;
  studentCount: number;
  priceMin: number | null;
  priceMax: number | null;
}
