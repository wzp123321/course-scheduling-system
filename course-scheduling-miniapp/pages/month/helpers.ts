/**
 * 月度·实际上课视图纯函数（无 wx 依赖，供 jest 单测）。
 * 口径来源：openspec tasks 5.3「逐节课后记录只读展开」+ 契约 §7.2 课次详情。
 */

/** 展开行中最小判定字段（pages/month/index.ts 的 AttendanceLessonRowView 满足此形状） */
export interface NoteRowInput {
  /** 课次 id 字符串（= String(lesson.id)） */
  key: string;
  status: string;
  hasNote: boolean;
  noteText: string;
}

/** 需要拉取课后记录正文的课次 id：已上课次（COMPLETED/PARTIAL）、已有记录、且未拉取过（缓存值含空串=已拉取） */
export const lessonIdsNeedingNote = (
  rows: NoteRowInput[],
  cache: Record<number, string>
): number[] => {
  const ids: number[] = [];
  for (const row of rows) {
    if (row.status !== 'COMPLETED' && row.status !== 'PARTIAL') {
      continue;
    }
    if (!row.hasNote || row.noteText) {
      continue;
    }
    const id = Number(row.key);
    if (!Number.isFinite(id) || cache[id] !== undefined) {
      continue;
    }
    if (ids.indexOf(id) === -1) {
      ids.push(id);
    }
  }
  return ids;
};

/** 实际上课汇总的状态占比条输入（SummaryView 满足此形状） */
export interface StatusBarSummaryLike {
  completedCount: number;
  partialCount: number;
  leaveCount: number;
  waitingCount: number;
}

export interface StatusBarSegment {
  label: string;
  count: number;
  tone: 'success' | 'warning' | 'danger' | 'plain';
}

/** 状态占比条分段：按到课/部分/请假/待点计数占比，四类均为 0 时返回空数组 */
export const statusBarSegments = (summary: StatusBarSummaryLike): StatusBarSegment[] => {
  const defs: StatusBarSegment[] = [
    { label: '到课', count: summary.completedCount, tone: 'success' },
    { label: '部分', count: summary.partialCount, tone: 'warning' },
    { label: '请假', count: summary.leaveCount, tone: 'danger' },
    { label: '待点', count: summary.waitingCount, tone: 'plain' }
  ];
  const total = defs.reduce((sum, item) => sum + item.count, 0);
  if (total <= 0) return [];
  return defs.filter((item) => item.count > 0);
};

/** 学生行最小形状（pages/month/index.ts 的 StudentView 满足此形状） */
export interface NoteStudentLike {
  lessons: { key: string; noteText: string; noteLoading: boolean }[];
}

/** 拉到正文后按课次 key 回填到所有学生行：命中行更新 noteText 并结束 loading，其余行不动 */
export const mergeNoteIntoRows = <T extends NoteStudentLike>(
  students: T[],
  lessonId: number,
  text: string
): T[] => {
  const key = String(lessonId);
  return students.map((s) => ({
    ...s,
    lessons: s.lessons.map((row) =>
      row.key === key ? { ...row, noteText: text, noteLoading: false } : row
    )
  }));
};
