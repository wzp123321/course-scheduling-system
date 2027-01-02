/**
 * 引导已读 ackGuide 单测（tasks 3.1 / design D2·D6）：
 * - 调用 POST /api/teachers/me/guide-ack，body { scene }，带 X-Source-Client；
 * - 成功后用响应 TeacherVO 写回本地教师缓存（cs_teacher）；
 * - 失败静默（不弹 toast、不写缓存），由调用方吞掉不阻塞。
 */
import { ackGuide } from '../api/auth';
import { getTeacher } from '../utils/auth';
import { Teacher } from '../types/index';

const storage: Record<string, string> = {};
let toastCalls = 0;
let lastRequest: {
  url: string;
  method: string;
  data: unknown;
  header: Record<string, string>;
} | null = null;
let mode: 'success' | 'fail' = 'success';

const teacher = (overrides: Partial<Teacher> = {}): Teacher => {
  return {
    id: 7,
    phone: '13800136204',
    name: '王老师',
    city: '杭州',
    openid: 'o-abc',
    profileCompleted: true,
    lastLoginAt: null,
    createdAt: '2026-12-01 10:00:00',
    adminChecklistDismissedAt: null,
    workbenchGuideSeenAt: null,
    miniappGuideSeenAt: null,
    ...overrides
  };
};

const installWxMock = (responseTeacher: Teacher): void => {
  (globalThis as unknown as { wx: unknown }).wx = {
    getStorageSync: (key: string) => storage[key] || '',
    setStorageSync: (key: string, value: string) => {
      storage[key] = value;
    },
    removeStorageSync: (key: string) => {
      delete storage[key];
    },
    showToast: () => {
      toastCalls += 1;
    },
    reLaunch: () => undefined,
    request: (opts: {
      url: string;
      method: string;
      data: unknown;
      header: Record<string, string>;
      success: (res: { statusCode: number; data: unknown }) => void;
      fail: (err: { errMsg: string }) => void;
    }) => {
      lastRequest = {
        url: opts.url,
        method: opts.method,
        data: opts.data,
        header: opts.header
      };
      if (mode === 'success') {
        opts.success({
          statusCode: 200,
          data: { code: 0, message: 'ok', data: responseTeacher }
        });
      } else {
        opts.fail({ errMsg: 'request:fail' });
      }
    }
  };
};

describe('ackGuide（POST /api/teachers/me/guide-ack）', () => {
  beforeEach(() => {
    Object.keys(storage).forEach((k) => delete storage[k]);
    toastCalls = 0;
    lastRequest = null;
    mode = 'success';
  });

  test('scene=MINIAPP：请求契约正确，成功后写回本地教师缓存', async () => {
    const updated = teacher({ miniappGuideSeenAt: '2026-12-31 10:00:00' });
    installWxMock(updated);

    const res = await ackGuide('MINIAPP');

    expect(res.miniappGuideSeenAt).toBe('2026-12-31 10:00:00');
    expect(lastRequest).not.toBeNull();
    expect(lastRequest!.url).toContain('/api/teachers/me/guide-ack');
    expect(lastRequest!.method).toBe('POST');
    expect(lastRequest!.data).toEqual({ scene: 'MINIAPP' });
    expect(lastRequest!.header['X-Source-Client']).toBe('miniapp');

    const cached = getTeacher();
    expect(cached).not.toBeNull();
    expect(cached!.miniappGuideSeenAt).toBe('2026-12-31 10:00:00');
    // 本地缓存加密存储：不再明文 JSON，经 getTeacher 解密读取
    expect(storage.cs_teacher).toMatch(/^enc:v1:/);
    expect(storage.cs_teacher).not.toContain('miniappGuideSeenAt');
  });

  test('接口失败：静默（不弹 toast）、不写缓存，Promise reject 交调用方吞掉', async () => {
    installWxMock(teacher());
    storage.cs_teacher = JSON.stringify(teacher());
    mode = 'fail';

    await expect(ackGuide('MINIAPP')).rejects.toMatchObject({ code: 50000 });
    expect(toastCalls).toBe(0);
    expect(getTeacher()!.miniappGuideSeenAt).toBeNull();
  });
});
