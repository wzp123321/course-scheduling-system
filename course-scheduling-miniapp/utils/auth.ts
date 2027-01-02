/**
 * 本地会话存取封装（wx storage 持久化，密文存储）。
 * token 与教师信息经 utils/secure-storage 加密后写入，避免本机存储中明文可见。
 * 仅做存取，不做任何跳转 / 提示——401 处理统一在 utils/request.ts。
 */
import { Teacher } from '../types/index';
import { decryptStorageText, encryptStorageText } from './secure-storage';

const TOKEN_KEY = 'cs_token';
const TEACHER_KEY = 'cs_teacher';

const readPlain = (key: string): string => {
  try {
    const raw = wx.getStorageSync(key) as string;
    if (!raw) {
      return '';
    }
    const plain = decryptStorageText(raw);
    return plain === null ? '' : plain;
  } catch {
    return '';
  }
};

const writePlain = (key: string, value: string): void => {
  wx.setStorageSync(key, encryptStorageText(value));
};

export const getToken = (): string => {
  return readPlain(TOKEN_KEY);
};

export const setToken = (token: string): void => {
  writePlain(TOKEN_KEY, token);
};

export const clearToken = (): void => {
  try {
    wx.removeStorageSync(TOKEN_KEY);
  } catch {
    // 忽略存储异常，保证清理路径不会中断跳转
  }
};

export const getTeacher = (): Teacher | null => {
  try {
    const raw = readPlain(TEACHER_KEY);
    return raw ? (JSON.parse(raw) as Teacher) : null;
  } catch {
    return null;
  }
};

export const setTeacher = (teacher: Teacher): void => {
  writePlain(TEACHER_KEY, JSON.stringify(teacher));
};

export const clearSession = (): void => {
  clearToken();
  try {
    wx.removeStorageSync(TEACHER_KEY);
  } catch {
    // 同上
  }
};
