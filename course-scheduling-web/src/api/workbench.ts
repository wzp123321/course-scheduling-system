import { request } from './request'
import type { PageResult } from '@/types/common'
import type {
  AttendanceMonthVO,
  AttendanceQuery,
  WorkbenchMissedLessonsVO,
  WorkbenchMissedQuery,
  WorkbenchMonthLessonsVO,
  WorkbenchMonthSummaryVO,
  WorkbenchMonthQuery,
  WorkbenchOverviewVO,
  WorkbenchQuery,
  WorkbenchStudentQuery,
  WorkbenchStudentVO,
} from '@/types/workbench'

/**
 * 工作台查询接口（契约 §14 / frontend-design §3.5 端点 45–47）。
 * 只读取、不改数据；可选 query 由请求层 cleanParams 清洗；写操作复用 api/lesson.ts 与 api/billing.ts。
 */

/** #45 POST /api/workbench/overview 顶部指标 + 今日课表 + 待办（不传参则服务端按东八区今天默认） */
export const getWorkbenchOverview = (query: WorkbenchQuery = {}): Promise<WorkbenchOverviewVO> => {
  return request.post<WorkbenchOverviewVO>('/workbench/overview', undefined, { params: query })
};

/** #46 POST /api/workbench/month-lessons 本月排课（学科筛选 / 查看 + 已过日期补点） */
export const getWorkbenchMonthLessons = (query: WorkbenchMonthQuery = {}): Promise<WorkbenchMonthLessonsVO> => {
  return request.post<WorkbenchMonthLessonsVO>('/workbench/month-lessons', undefined, { params: query })
};

/** #47 POST /api/workbench/missed-lessons 上月漏点（默认服务端当前月的上一自然月） */
export const getWorkbenchMissedLessons = (query: WorkbenchMissedQuery = {}): Promise<WorkbenchMissedLessonsVO> => {
  return request.post<WorkbenchMissedLessonsVO>('/workbench/missed-lessons', undefined, { params: query })
};

/** POST /api/workbench/attendance 上课情况（只读月度网格、顺延清单、汇总） */
export const getWorkbenchAttendance = (query: AttendanceQuery = {}): Promise<AttendanceMonthVO> => {
  return request.post<AttendanceMonthVO>('/workbench/attendance', undefined, { params: query })
};

/** POST /api/workbench/month-summary 月度概况（已上按课程日期、实收按收款日期） */
export const getWorkbenchMonthSummary = (query: { month?: string } = {}): Promise<WorkbenchMonthSummaryVO> => {
  return request.post<WorkbenchMonthSummaryVO>('/workbench/month-summary', undefined, { params: query })
};

/** POST /api/workbench/students 工作台快捷学生目录（仅当前教师名下） */
export const listWorkbenchStudents = (
  query: WorkbenchStudentQuery = {},
): Promise<PageResult<WorkbenchStudentVO>> => {
  return request.post<PageResult<WorkbenchStudentVO>>('/workbench/students', undefined, { params: query })
};
