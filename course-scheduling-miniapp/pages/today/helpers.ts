/**
 * 今日页纯函数（无 wx 依赖，供 jest 单测）。
 * 口径来源：docs/design/api-contract.md §7.3.1–§7.3.3 / §7.5 / §11.3 / §14.1。
 */
import {
  LessonDetail,
  LessonNote,
  LessonStatus,
  Teacher,
  WorkbenchLesson
} from '../../types/index';
import { formatYuan, shortDate, weekdayOf } from '../../utils/month-view';

/** 今日页课次视图模型（页面 setData 用，纯数据） */
export interface TodayLessonVm {
  lessonId: number;
  studentName: string;
  subjectName: string;
  slotName: string;
  slotStart: string;
  slotEnd: string;
  plannedMinutes: number;
  actualMinutes: number | null;
  shortMinutes: number;
  status: string;
  statusLabel: string;
  tagClass: string;
  operable: boolean;
  pausedPending: boolean;
  isMakeup: boolean;
  /** 少上折价金额（分）；WorkbenchLessonVO 不含此字段，仅操作响应后回填 */
  deductionCents: number;
  deductionYuan: string;
  /** 折价单价快照 P（分）；null = 接口未给出，预览退回「由服务端计算」提示 */
  unitPrice: number | null;
  /** WorkbenchLessonVO 无课后记录信息：null = 未知（首次保存 40903 时回退 update） */
  hasNote: boolean | null;
  note: LessonNote | null;
}

/** 日期标签：YYYY-MM-DD → 「12月31日」+ 「周四」（服务端东八区，本地按自然日期解析） */
export const formatDateCn = (date: string): { display: string; week: string } => {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date || '');
  if (!m) {
    return { display: '', week: '' };
  }
  return { display: shortDate(date), week: weekdayOf(date) };
};

/** 金额（分）→ 元展示串：统一复用 utils/month-view 的 formatYuan */
export { formatYuan };

/** 状态 → 标签样式类（视觉口径见原型 statusTag） */
export const statusTagClass = (status: string): string => {
  switch (status) {
    case 'PENDING':
      return 'tag-pending';
    case 'COMPLETED':
      return 'tag-completed';
    case 'PARTIAL':
      return 'tag-partial';
    case 'LEAVE':
      return 'tag-leave';
    default:
      return 'tag-plain';
  }
};

/** 今日待点数：status=PENDING 且非暂停待排 */
export const countPendingToday = (lessons: TodayLessonVm[]): number => {
  return lessons.filter((l) => l.status === 'PENDING' && !l.pausedPending).length;
};

/** 实上时长输入解析：非负整数串 → 整数，其余（空/小数/非数字）→ null */
export const parseActualMinutes = (raw: string): number | null => {
  if (!raw) {
    return null;
  }
  const n = Number(raw);
  if (!Number.isInteger(n)) {
    return null;
  }
  return n;
};

/**
 * 部分上课实上时长前端拦截（契约 §7.3.2：1 ≤ actualMinutes < plannedMinutes）。
 * 等于计划时长应走一键完成，故也拦截。
 */
export const validateActualMinutes = (
  minutes: number | null,
  plannedMinutes: number
): string | null => {
  if (minutes === null) {
    return '请输入实上时长';
  }
  if (minutes < 1) {
    return '实上时长需为大于 0 的整数分钟';
  }
  if (minutes >= plannedMinutes) {
    return `实上时长需少于计划 ${plannedMinutes} 分钟，如已上满请使用一键完成`;
  }
  return null;
};

/** 少上时长 = 计划 − 实上（入参已过 validateActualMinutes） */
export const computeShortMinutes = (plannedMinutes: number, actualMinutes: number): number => {
  return plannedMinutes - actualMinutes;
};

/**
 * 少上折价展示计算（契约 §7.3.2：round(shortMinutes / plannedMinutes × P)，四舍五入到分）。
 * P 来自 WorkbenchLessonVO.unitPrice（单价快照）；为 null 时页面退回提交后由服务端计算。
 */
export const calcDeductionCents = (
  shortMinutes: number,
  plannedMinutes: number,
  unitPriceCents: number
): number => {
  return Math.round((shortMinutes / plannedMinutes) * unitPriceCents);
};

/** 请假表单校验（契约 §11.3：reasonType 须为启用项，reasonDetail trim 后 1–500 字） */
export const validateLeaveForm = (
  reasonType: string,
  reasonDetail: string,
  enabledCodes: string[]
): string | null => {
  if (!reasonType || !enabledCodes.includes(reasonType)) {
    return '请选择原因类目';
  }
  const detail = (reasonDetail || '').trim();
  if (!detail) {
    return '请填写原因说明';
  }
  if (detail.length > 500) {
    return '原因说明不能超过 500 字';
  }
  return null;
};

/** 课后记录校验（契约 §7.5.1：content ≤500 / homework ≤200 / feedback ≤300，至少一项非空） */
export const validateNoteForm = (
  content: string,
  homework: string,
  feedback: string
): string | null => {
  const c = (content || '').trim();
  const h = (homework || '').trim();
  const f = (feedback || '').trim();
  if (!c && !h && !f) {
    return '请至少填写一项内容';
  }
  if (c.length > 500) {
    return '本节课内容不能超过 500 字';
  }
  if (h.length > 200) {
    return '作业不能超过 200 字';
  }
  if (f.length > 300) {
    return '简要反馈不能超过 300 字';
  }
  return null;
};

/** 工作台课次 → 页面视图模型；状态文案优先取服务端枚举映射，回退 statusLabel */
export const toLessonVm = (
  lesson: WorkbenchLesson,
  labelMap: Partial<Record<LessonStatus, string>>
): TodayLessonVm => {
  const status = lesson.status as LessonStatus;
  return {
    lessonId: lesson.lessonId,
    studentName: lesson.studentName,
    subjectName: lesson.subjectName,
    slotName: lesson.slotName,
    slotStart: lesson.slotStart,
    slotEnd: lesson.slotEnd,
    plannedMinutes: lesson.plannedMinutes,
    actualMinutes: lesson.actualMinutes,
    shortMinutes: lesson.shortMinutes,
    status: lesson.status,
    statusLabel: labelMap[status] ?? lesson.statusLabel,
    tagClass: statusTagClass(lesson.status),
    operable: lesson.operable,
    pausedPending: lesson.pausedPending,
    isMakeup: lesson.isMakeup,
    deductionCents: 0,
    deductionYuan: '0',
    unitPrice: lesson.unitPrice ?? null,
    hasNote: null,
    note: null
  };
};

/**
 * 课后记录保存通道决策（tasks 4.2）：
 * 详情预填成功后 hasNote 明确 → true 走 update、false 走 save；
 * 预填失败仍为 null（未知）→ 先走 save，撞 40903 再回退 update（页面兜底保留）。
 */
export const noteSaveChannel = (hasNote: boolean | null): 'save' | 'update' => {
  return hasNote === true ? 'update' : 'save';
};

/**
 * 课次详情预填合并：已有记录内容仅回填当前为空的输入框，
 * 不覆盖用户在详情返回前已输入的文字。
 */
export const mergeNotePrefill = (
  current: { noteContent: string; noteHomework: string; noteFeedback: string },
  note: LessonNote | null
): { noteContent: string; noteHomework: string; noteFeedback: string } => {
  return {
    noteContent: current.noteContent || (note?.content ?? ''),
    noteHomework: current.noteHomework || (note?.homework ?? ''),
    noteFeedback: current.noteFeedback || (note?.feedback ?? '')
  };
};

/**
 * 小程序首次 4 格导览是否展示（design D6）：
 * 教师信息就绪（已绑定、本地缓存存在）且 miniappGuideSeenAt 为空才展示；已读不展示。
 */
export const shouldShowMiniappGuide = (
  teacher: Pick<Teacher, 'miniappGuideSeenAt'> | null
): boolean => {
  return !!teacher && !teacher.miniappGuideSeenAt;
};

/** 操作响应 LessonDetailVO → 页面视图模型（本地刷新用；出 PENDING 态后 operable 置 false） */
export const fromLessonDetail = (
  detail: LessonDetail,
  labelMap: Partial<Record<LessonStatus, string>>
): TodayLessonVm => {
  const status = detail.status as LessonStatus;
  return {
    lessonId: detail.id,
    studentName: detail.studentName,
    subjectName: detail.subjectName,
    slotName: detail.slotName,
    slotStart: detail.slotStart,
    slotEnd: detail.slotEnd,
    plannedMinutes: detail.plannedMinutes,
    actualMinutes: detail.actualMinutes,
    shortMinutes: detail.shortMinutes,
    status: detail.status,
    statusLabel: labelMap[status] ?? detail.statusLabel,
    tagClass: statusTagClass(detail.status),
    operable: false,
    pausedPending: detail.pausedPending,
    isMakeup: detail.isMakeup,
    deductionCents: detail.deductionAmount,
    deductionYuan: formatYuan(detail.deductionAmount),
    unitPrice: null,
    hasNote: detail.hasNote,
    note: detail.note
  };
};
