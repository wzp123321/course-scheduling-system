/**
 * 本地会话存取封装（wx storage 持久化）。
 * 仅做存取，不做任何跳转 / 提示——401 处理统一在 utils/request.ts。
 */
import { Teacher } from '../types/index';

const TOKEN_KEY = 'cs_token';
const TEACHER_KEY = 'cs_teacher';

export function getToken(): string {
  try {
    return (wx.getStorageSync(TOKEN_KEY) as string) || '';
  } catch {
    return '';
  }
}

export function setToken(token: string): void {
  wx.setStorageSync(TOKEN_KEY, token);
}

export function clearToken(): void {
  try {
    wx.removeStorageSync(TOKEN_KEY);
  } catch {
    // 忽略存储异常，保证清理路径不会中断跳转
  }
}

export function getTeacher(): Teacher | null {
  try {
    const raw = wx.getStorageSync(TEACHER_KEY) as string;
    return raw ? (JSON.parse(raw) as Teacher) : null;
  } catch {
    return null;
  }
}

export function setTeacher(teacher: Teacher): void {
  wx.setStorageSync(TEACHER_KEY, JSON.stringify(teacher));
}

export function clearSession(): void {
  clearToken();
  try {
    wx.removeStorageSync(TEACHER_KEY);
  } catch {
    // 同上
  }
}
