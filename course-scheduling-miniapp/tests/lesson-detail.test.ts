/**
 * 课次详情联动纯函数单测：
 * - 今日页课后记录保存通道决策与详情预填合并（pages/today/helpers.ts，tasks 4.2 / 契约 §7.2 §7.5）
 * - 月度页逐节课后记录只读展开的取数决策与正文回填（pages/month/helpers.ts，tasks 5.3）
 */
import { mergeNotePrefill, noteSaveChannel } from '../pages/today/helpers';
import { lessonIdsNeedingNote, mergeNoteIntoRows } from '../pages/month/helpers';
import { LessonNote } from '../types/index';

const note = (overrides: Partial<LessonNote> = {}): LessonNote => {
  return {
    lessonId: 1,
    content: '讲了二次函数',
    homework: '练习册 P10',
    feedback: '掌握良好',
    createdAt: '2026-12-31 10:00:00',
    updatedAt: '2026-12-31 10:00:00',
    ...overrides
  };
};

describe('课后记录保存通道决策（tasks 4.2：详情预填后直接定通道）', () => {
  test('hasNote=true → update，false → save', () => {
    expect(noteSaveChannel(true)).toBe('update');
    expect(noteSaveChannel(false)).toBe('save');
  });

  test('hasNote 未知（null，详情预填失败）→ 先 save，撞 40903 再回退 update', () => {
    expect(noteSaveChannel(null)).toBe('save');
  });
});

describe('课次详情预填合并（tasks 4.2：不覆盖用户已输入文字）', () => {
  test('空表单完整回填三项', () => {
    const merged = mergeNotePrefill(
      { noteContent: '', noteHomework: '', noteFeedback: '' },
      note()
    );
    expect(merged).toEqual({
      noteContent: '讲了二次函数',
      noteHomework: '练习册 P10',
      noteFeedback: '掌握良好'
    });
  });

  test('用户已输入的字段不被覆盖，空字段仍回填', () => {
    const merged = mergeNotePrefill(
      { noteContent: '我自己先写的', noteHomework: '', noteFeedback: '' },
      note()
    );
    expect(merged.noteContent).toBe('我自己先写的');
    expect(merged.noteHomework).toBe('练习册 P10');
    expect(merged.noteFeedback).toBe('掌握良好');
  });

  test('无记录（note=null）保持原样', () => {
    const current = { noteContent: '', noteHomework: '', noteFeedback: '' };
    expect(mergeNotePrefill(current, null)).toEqual(current);
  });

  test('已有记录的部分字段为空串时不阻塞其余字段回填', () => {
    const merged = mergeNotePrefill(
      { noteContent: '', noteHomework: '', noteFeedback: '' },
      note({ homework: '', feedback: '' })
    );
    expect(merged).toEqual({ noteContent: '讲了二次函数', noteHomework: '', noteFeedback: '' });
  });
});

describe('月度·实际上课课后记录取数决策（tasks 5.3：逐节只读展开）', () => {
  const rows = [
    { key: '101', status: 'COMPLETED', hasNote: true, noteText: '' },
    { key: '102', status: 'PARTIAL', hasNote: true, noteText: '' },
    { key: '103', status: 'COMPLETED', hasNote: false, noteText: '' },
    { key: '104', status: 'LEAVE', hasNote: true, noteText: '' },
    { key: '105', status: 'PENDING', hasNote: true, noteText: '' }
  ];

  test('仅已上（COMPLETED/PARTIAL）且有记录的课次需要拉取', () => {
    expect(lessonIdsNeedingNote(rows, {})).toEqual([101, 102]);
  });

  test('已展示正文（noteText 非空）的行不重复拉取', () => {
    const filled = rows.map((r) => (r.key === '101' ? { ...r, noteText: '已展示' } : r));
    expect(lessonIdsNeedingNote(filled, {})).toEqual([102]);
  });

  test('缓存命中（含空串=已拉取且无正文）不再拉取', () => {
    expect(lessonIdsNeedingNote(rows, { 101: '缓存正文', 102: '' })).toEqual([]);
  });

  test('同一课次行重复出现时去重', () => {
    expect(lessonIdsNeedingNote([rows[0], rows[0]], {})).toEqual([101]);
  });
});

describe('正文回填（tasks 5.3：按课次 key 更新，其余行不动）', () => {
  const student = (id: number, keys: string[]): {
    studentId: number;
    lessons: { key: string; noteText: string; noteLoading: boolean }[];
  } => {
    return {
      studentId: id,
      lessons: keys.map((key) => ({ key, noteText: '', noteLoading: true }))
    };
  };

  test('命中行更新正文并结束 loading，跨学生同名 key 全部更新', () => {
    const students = [student(1, ['101', '102']), student(2, ['101'])];
    const merged = mergeNoteIntoRows(students, 101, '讲了二次函数');
    expect(merged[0].lessons[0]).toEqual({ key: '101', noteText: '讲了二次函数', noteLoading: false });
    expect(merged[0].lessons[1]).toEqual({ key: '102', noteText: '', noteLoading: true });
    expect(merged[1].lessons[0]).toEqual({ key: '101', noteText: '讲了二次函数', noteLoading: false });
  });

  test('未命中任何行时返回等价数据（不抛错）', () => {
    const students = [student(1, ['102'])];
    const merged = mergeNoteIntoRows(students, 999, 'x');
    expect(merged[0].lessons[0]).toEqual({ key: '102', noteText: '', noteLoading: true });
  });

  test('空正文也可回填（清 loading）', () => {
    const students = [student(1, ['101'])];
    const merged = mergeNoteIntoRows(students, 101, '');
    expect(merged[0].lessons[0].noteLoading).toBe(false);
    expect(merged[0].lessons[0].noteText).toBe('');
  });
});
