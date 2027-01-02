/**
 * 工作台只读查询接口（契约 §14.1 / §14.2 / §11.4）。
 * 全部为 POST 查询：查询参数按契约走 query string，请求体留空 JSON。
 */
import { request, buildQueryString } from '../utils/request';
import {
  AttendanceResult,
  MonthLessonsResult,
  WorkbenchOverview
} from '../types/index';

/** §14.1 工作台概览：今日课表 + 统计 + 待办。date/month 缺省由服务端取今天。 */
export const fetchOverview = (date?: string, month?: string): Promise<WorkbenchOverview> => {
  const query = buildQueryString({ date, month });
  return request<WorkbenchOverview>(`/api/workbench/overview${query}`, 'POST', {});
};

/**
 * §14.2 本月排课：month=YYYY-MM，可按学科筛选，分页拉取（size ≤ 100，
 * 整月超限时客户端按页合并，禁止一次 size=500）。
 */
export const fetchMonthLessons = (
  month: string,
  subjectId?: number,
  page = 1,
  size = 100
): Promise<MonthLessonsResult> => {
  const query = buildQueryString({ month, page, size, subjectId });
  return request<MonthLessonsResult>(`/api/workbench/month-lessons${query}`, 'POST', {});
};

/** §11.4 月度上课情况（汇总 + 按学生明细 + 顺延清单） */
export const fetchAttendance = (month: string, studentId?: number): Promise<AttendanceResult> => {
  const query = buildQueryString({ month, studentId });
  return request<AttendanceResult>(`/api/workbench/attendance${query}`, 'POST', {});
};
