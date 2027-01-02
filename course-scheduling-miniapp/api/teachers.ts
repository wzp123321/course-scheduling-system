/**
 * 教师信息接口（契约 §2.3）。
 * 小程序侧只读使用：拉取当前教师信息用于「我的」页展示与本地会话刷新。
 */
import { request } from '../utils/request';
import { Teacher } from '../types/index';

/** §2.3 `POST /api/teachers/me` 当前教师信息（TeacherVO） */
export const fetchMe = (): Promise<Teacher> => {
  return request<Teacher>('/api/teachers/me', 'POST', {});
};
