/**
 * 今日页纯函数单测（pages/today/helpers.ts）：
 * 日期与金额展示、实上时长前端拦截（契约 §7.3.2）、少上时长与折价公式（§7.3.2）、
 * 请假表单校验（§11.3）、课后记录校验（§7.5.1）、待点统计、视图模型映射与状态文案回退。
 */
import {
  TodayLessonVm,
  calcDeductionCents,
  computeShortMinutes,
  countPendingToday,
  formatDateCn,
  formatYuan,
  fromLessonDetail,
  parseActualMinutes,
  shouldShowMiniappGuide,
  statusTagClass,
  toLessonVm,
  validateActualMinutes,
  validateLeaveForm,
  validateNoteForm
} from '../pages/today/helpers';
import { Lesson, LessonDetail, WorkbenchLesson } from '../types/index';

const wbLesson = (overrides: Partial<WorkbenchLesson> = {}): WorkbenchLesson => {
  return {
    lessonId: 1,
    studentId: 11,
    studentName: '张三',
    subjectId: 2,
    subjectName: '数学',
    lessonDate: '2026-12-31',
    slotName: '上午第一节',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: null,
    shortMinutes: 0,
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    isMakeup: false,
    billId: null,
    operable: true,
    ...overrides
  };
};

const lessonBase = (overrides: Partial<Lesson> = {}): Lesson => {
  return {
    id: 1,
    studentId: 11,
    studentName: '张三',
    subjectId: 2,
    subjectName: '数学',
    courseId: 3,
    lessonDate: '2026-12-31',
    slotId: 4,
    slotName: '上午第一节',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: null,
    shortMinutes: 0,
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    originType: 'NEW',
    originTypeLabel: '新排',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    billId: null,
    billMonth: null,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    remark: '',
    hasNote: false,
    deferredFromDate: null,
    createdAt: '2026-12-01 10:00:00',
    updatedAt: '2026-12-01 10:00:00',
    ...overrides
  };
};

const lessonDetail = (overrides: Partial<LessonDetail> = {}): LessonDetail => {
  return {
    ...lessonBase(),
    note: null,
    operationLogs: [],
    ...overrides
  };
};

describe('formatDateCn / formatYuan', () => {
  test('日期转中文与星期（2026-12-31 为周四）', () => {
    expect(formatDateCn('2026-12-31')).toEqual({ display: '12月31日', week: '周四' });
    expect(formatDateCn('2027-01-05')).toEqual({ display: '1月5日', week: '周二' });
  });

  test('非法日期返回空串', () => {
    expect(formatDateCn('')).toEqual({ display: '', week: '' });
    expect(formatDateCn('bad')).toEqual({ display: '', week: '' });
  });

  test('金额分转元展示：去尾零', () => {
    expect(formatYuan(15000)).toBe('150');
    expect(formatYuan(6667)).toBe('66.67');
    expect(formatYuan(15050)).toBe('150.5');
    expect(formatYuan(0)).toBe('0');
  });
});

describe('部分上课实上时长拦截（§7.3.2：1 ≤ actualMinutes < plannedMinutes）', () => {
  test('parseActualMinutes：仅接受整数字符串', () => {
    expect(parseActualMinutes('60')).toBe(60);
    expect(parseActualMinutes('0')).toBe(0);
    expect(parseActualMinutes('')).toBeNull();
    expect(parseActualMinutes('12.5')).toBeNull();
    expect(parseActualMinutes('abc')).toBeNull();
  });

  test('边界：1 与 planned-1 合法，0 与 ≥planned 非法', () => {
    expect(validateActualMinutes(1, 90)).toBeNull();
    expect(validateActualMinutes(89, 90)).toBeNull();
    expect(validateActualMinutes(null, 90)).toBe('请输入实上时长');
    expect(validateActualMinutes(0, 90)).toBe('实上时长需为大于 0 的整数分钟');
    expect(validateActualMinutes(90, 90)).toContain('少于计划 90 分钟');
    expect(validateActualMinutes(120, 90)).toContain('少于计划 90 分钟');
  });

  test('少上时长 = 计划 − 实上', () => {
    expect(computeShortMinutes(90, 60)).toBe(30);
  });
});

describe('少上折价公式（§7.3.2：round(short/planned × P)，四舍五入到分）', () => {
  test('契约示例：实上 30/计划 120、单价 200 分/分钟 → 折价 15000 分', () => {
    expect(calcDeductionCents(90, 120, 20000)).toBe(15000);
  });

  test('四舍五入', () => {
    expect(calcDeductionCents(1, 3, 100)).toBe(33);
    expect(calcDeductionCents(2, 3, 100)).toBe(67);
    expect(calcDeductionCents(1, 2, 101)).toBe(51);
  });
});

describe('请假表单校验（§11.3）', () => {
  const codes = ['ILLNESS', 'FAMILY', 'WEATHER', 'OTHER'];

  test('通过', () => {
    expect(validateLeaveForm('ILLNESS', ' 感冒发烧 ', codes)).toBeNull();
  });

  test('类目必填且须为启用项', () => {
    expect(validateLeaveForm('', '感冒', codes)).toBe('请选择原因类目');
    expect(validateLeaveForm('DISABLED_CODE', '感冒', codes)).toBe('请选择原因类目');
  });

  test('说明 trim 后 1–500 字必填', () => {
    expect(validateLeaveForm('ILLNESS', '   ', codes)).toBe('请填写原因说明');
    expect(validateLeaveForm('ILLNESS', 'a'.repeat(501), codes)).toBe('原因说明不能超过 500 字');
    expect(validateLeaveForm('ILLNESS', 'a'.repeat(500), codes)).toBeNull();
  });
});

describe('课后记录校验（§7.5.1）', () => {
  test('至少一项非空', () => {
    expect(validateNoteForm('', '', '')).toBe('请至少填写一项内容');
    expect(validateNoteForm('  ', '', '')).toBe('请至少填写一项内容');
    expect(validateNoteForm('内容', '', '')).toBeNull();
  });

  test('长度上限 content 500 / homework 200 / feedback 300', () => {
    expect(validateNoteForm('a'.repeat(501), '', '')).toBe('本节课内容不能超过 500 字');
    expect(validateNoteForm('', 'a'.repeat(201), '')).toBe('作业不能超过 200 字');
    expect(validateNoteForm('', '', 'a'.repeat(301))).toBe('简要反馈不能超过 300 字');
    expect(validateNoteForm('a'.repeat(500), 'b'.repeat(200), 'c'.repeat(300))).toBeNull();
  });
});

describe('待点统计与状态标签', () => {
  const vm = (status: string, pausedPending = false): TodayLessonVm => {
    return {
      lessonId: 1,
      studentName: '张三',
      subjectName: '数学',
      slotName: '',
      slotStart: '09:00',
      slotEnd: '10:30',
      plannedMinutes: 90,
      actualMinutes: null,
      shortMinutes: 0,
      status,
      statusLabel: status,
      tagClass: statusTagClass(status),
      operable: status === 'PENDING',
      pausedPending,
      isMakeup: false,
      deductionCents: 0,
      deductionYuan: '0',
      unitPrice: null,
      hasNote: null,
      note: null
    };
  };

  test('待点 = PENDING 且非暂停待排', () => {
    const list = [vm('PENDING'), vm('PENDING', true), vm('COMPLETED'), vm('PARTIAL')];
    expect(countPendingToday(list)).toBe(1);
  });

  test('状态标签样式映射', () => {
    expect(statusTagClass('PENDING')).toBe('tag-pending');
    expect(statusTagClass('COMPLETED')).toBe('tag-completed');
    expect(statusTagClass('PARTIAL')).toBe('tag-partial');
    expect(statusTagClass('LEAVE')).toBe('tag-leave');
    expect(statusTagClass('PAUSED_PENDING')).toBe('tag-plain');
    expect(statusTagClass('UNKNOWN')).toBe('tag-plain');
  });
});

describe('首次 4 格导览展示判断（tasks 3.2 / design D6）', () => {
  test('教师信息未就绪（未绑定 / 无缓存）→ 不展示', () => {
    expect(shouldShowMiniappGuide(null)).toBe(false);
  });

  test('未读（miniappGuideSeenAt 为空）→ 展示', () => {
    expect(shouldShowMiniappGuide({ miniappGuideSeenAt: null })).toBe(true);
    expect(shouldShowMiniappGuide({ miniappGuideSeenAt: '' })).toBe(true);
  });

  test('已读（miniappGuideSeenAt 有值）→ 不展示', () => {
    expect(shouldShowMiniappGuide({ miniappGuideSeenAt: '2026-12-31 10:00:00' })).toBe(false);
  });
});

describe('视图模型映射', () => {
  test('toLessonVm：状态文案优先服务端枚举映射，回退 statusLabel', () => {
    const labelMap = { PENDING: '待上课' } as Record<string, string>;
    expect(toLessonVm(wbLesson(), labelMap).statusLabel).toBe('待上课');
    expect(toLessonVm(wbLesson({ statusLabel: '服务端文案' }), {}).statusLabel).toBe('服务端文案');
    expect(toLessonVm(wbLesson(), {}).operable).toBe(true);
  });

  test('fromLessonDetail：回填折价与课后记录，出 PENDING 态后 operable=false', () => {
    const detail = lessonDetail({
      status: 'PARTIAL',
      statusLabel: '部分上课',
      actualMinutes: 30,
      shortMinutes: 60,
      deductionAmount: 6667,
      hasNote: true,
      note: { lessonId: 1, content: '内容', homework: '', feedback: '', createdAt: '', updatedAt: '' }
    });
    const mapped = fromLessonDetail(detail, {});
    expect(mapped.status).toBe('PARTIAL');
    expect(mapped.deductionCents).toBe(6667);
    expect(mapped.deductionYuan).toBe('66.67');
    expect(mapped.hasNote).toBe(true);
    expect(mapped.note?.content).toBe('内容');
    expect(mapped.operable).toBe(false);
  });
});
