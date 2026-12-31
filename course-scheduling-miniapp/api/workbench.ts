/**
 * 工作台只读查询接口（契约 §14.1 / §14.2 / §11.4）。
 * 全部为 POST 查询：查询参数按契约走 query string，请求体留空 JSON。
 */
import { request } from '../utils/request';
import {
  AttendanceResult,
  MonthLessonsResult,
  WorkbenchOverview
} from '../types/index';

/** §14.1 工作台概览：今日课表 + 统计 + 待办。date/month 缺省由服务端取今天。 */
export function fetchOverview(date?: string, month?: string): Promise<WorkbenchOverview> {
  const params: string[] = [];
  if (date) {
    params.push(`date=${encodeURIComponent(date)}`);
  }
  if (month) {
    params.push(`month=${encodeURIComponent(month)}`);
  }
  const qs = params.length > 0 ? `?${params.join('&')}` : '';
  return request<WorkbenchOverview>(`/api/workbench/overview${qs}`, 'POST', {});
}

/**
 * §14.2 本月排课：month=YYYY-MM，可按学科筛选，分页拉取（size ≤ 100，
 * 整月超限时客户端按页合并，禁止一次 size=500）。
 */
export function fetchMonthLessons(
  month: string,
  subjectId?: number,
  page = 1,
  size = 100
): Promise<MonthLessonsResult> {
  const params: string[] = [`month=${encodeURIComponent(month)}`, `page=${page}`, `size=${size}`];
  if (subjectId !== undefined) {
    params.push(`subjectId=${subjectId}`);
  }
  return request<MonthLessonsResult>(`/api/workbench/month-lessons?${params.join('&')}`, 'POST', {});
}

/** §11.4 月度上课情况（汇总 + 按学生明细 + 顺延清单） */
export function fetchAttendance(month: string, studentId?: number): Promise<AttendanceResult> {
  const params: string[] = [`month=${encodeURIComponent(month)}`];
  if (studentId !== undefined) {
    params.push(`studentId=${studentId}`);
  }
  return request<AttendanceResult>(`/api/workbench/attendance?${params.join('&')}`, 'POST', {});
}
