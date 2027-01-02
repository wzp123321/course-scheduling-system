/**
 * 元数据接口（契约 §3.1 / §11.1 / §4.1）。
 * 枚举与字典为服务端唯一来源，前端不得复制枚举定义，仅按 code 引用、按 label 展示。
 */
import { request, buildQueryString } from '../utils/request';
import type {
  DictItem,
  LessonStatus,
  LessonStatusEnumItem,
  MetaDicts,
  MetaEnums,
  Subject
} from '../types/index';

/** §3.1 POST /api/meta/enums 枚举字典（无参数，17 个枚举名见 MetaEnums） */
export const fetchEnums = (): Promise<MetaEnums> => {
  return request<MetaEnums>('/api/meta/enums', 'POST', {});
};

/** §11.1 POST /api/meta/dicts 公共数据字典（本轮仅 grade / attendance_reason，含停用项） */
export const fetchDicts = (): Promise<MetaDicts> => {
  return request<MetaDicts>('/api/meta/dicts', 'POST', {});
};

/**
 * 请假原因类目：字典 attendance_reason（生病/家里有事/天气/其他）。
 * 请假提交的 reasonType 必须为启用项（§11 增量契约），故默认过滤停用项。
 */
export const fetchLeaveReasons = (onlyEnabled = true): Promise<DictItem[]> => {
  return fetchDicts().then((dicts) => {
    const items = dicts.attendance_reason ?? [];
    return onlyEnabled ? items.filter((item) => item.enabled) : items;
  });
};

/** §4.1 POST /api/subjects 学科只读列表（enabledOnly=true 供排课页/工作台选择器） */
export const fetchSubjects = (enabledOnly?: boolean): Promise<Subject[]> => {
  const query = buildQueryString({ enabledOnly });
  return request<Subject[]>(`/api/subjects${query}`, 'POST', {});
};

/**
 * 课次状态文案映射：由枚举 lessonStatus 构建 code → label。
 * PAUSED_PENDING 为派生展示态（derived: true），label 同样来自服务端，不本地硬编码。
 */
export const buildLessonStatusLabelMap = (
  lessonStatus: LessonStatusEnumItem[] | undefined
): Partial<Record<LessonStatus, string>> => {
  const map: Partial<Record<LessonStatus, string>> = {};
  for (const item of lessonStatus ?? []) {
    map[item.code as LessonStatus] = item.label;
  }
  return map;
};
