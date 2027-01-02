/**
 * 请求层 401 单飞刷新与重放（utils/request.ts）：
 * - 401 先用过期令牌调 /api/auth/refresh 换新令牌并重放原请求一次；
 * - 并发 401 共享同一次刷新（只发一个 refresh 请求）；
 * - 刷新失败 / 重放仍 401 → 清会话并回授权页；
 * - 业务体 code=40101（HTTP 200）同样走刷新。
 */
// 标记为模块作用域：避免测试文件顶层 mock 变量互相污染全局声明
export {};
interface WxRequestOptions {
  url: string;
  method: string;
  data: unknown;
  header: Record<string, string>;
  success: (res: { statusCode: number; data: unknown }) => void;
  fail: (err: { errMsg: string }) => void;
}

type Handler = (options: WxRequestOptions) => void;

const storage: Record<string, string> = {};
let respond: Handler;

const wxMock = {
  request: jest.fn((options: WxRequestOptions) => respond(options)),
  getStorageSync: jest.fn((key: string) => storage[key] || ''),
  setStorageSync: jest.fn((key: string, value: string) => {
    storage[key] = value;
  }),
  removeStorageSync: jest.fn((key: string) => {
    delete storage[key];
  }),
  reLaunch: jest.fn(),
  showToast: jest.fn()
};

(globalThis as unknown as { wx: unknown }).wx = wxMock;

// eslint-disable-next-line @typescript-eslint/no-var-requires
const { request, BASE_URL } = require('../utils/request') as typeof import('../utils/request');
// eslint-disable-next-line @typescript-eslint/no-var-requires
const { getToken } = require('../utils/auth') as typeof import('../utils/auth');

const ok = (data: unknown) => {
  return { statusCode: 200, data: { code: 0, message: 'ok', data } };
};

const unauthorized = () => {
  return { statusCode: 401, data: { code: 40101, message: '登录已过期', data: null } };
};

beforeEach(() => {
  jest.clearAllMocks();
  Object.keys(storage).forEach((key) => delete storage[key]);
  storage.cs_token = 'old-token';
  storage.cs_teacher = '{"id":1}';
  respond = () => undefined;
});

test('401 时单飞刷新换新令牌并用新令牌重放原请求', async () => {
  const calls: Array<{ url: string; auth: string }> = [];
  respond = (options) => {
    calls.push({ url: options.url, auth: options.header.Authorization || '' });
    if (options.url.endsWith('/api/auth/refresh')) {
      expect(options.data).toEqual({ token: 'old-token' });
      expect(options.header['X-Source-Client']).toBe('miniapp');
      options.success(ok({ token: 'new-token', teacher: { id: 1 } }));
      return;
    }
    if (options.header.Authorization === 'Bearer new-token') {
      options.success(ok([{ lessonId: 11 }]));
      return;
    }
    options.success(unauthorized());
  };

  const data = await request('/api/lessons/notes/batch', 'POST', { lessonIds: [11] });

  expect(data).toEqual([{ lessonId: 11 }]);
  // 本地缓存已加密：不再以明文保存，读取经 getToken 解密
  expect(storage.cs_token).not.toBe('new-token');
  expect(storage.cs_token).toMatch(/^enc:v1:/);
  expect(getToken()).toBe('new-token');
  expect(calls.map((c) => `${c.url} ${c.auth}`)).toEqual([
    `${BASE_URL}/api/lessons/notes/batch Bearer old-token`,
    `${BASE_URL}/api/auth/refresh `,
    `${BASE_URL}/api/lessons/notes/batch Bearer new-token`
  ]);
  expect(wxMock.reLaunch).not.toHaveBeenCalled();
});

test('并发 401 共享同一次刷新，多个请求都用新令牌重放成功', async () => {
  let refreshCount = 0;
  let releaseRefresh: (() => void) | null = null;
  const pendingRefresh: Array<() => void> = [];
  respond = (options) => {
    if (options.url.endsWith('/api/auth/refresh')) {
      refreshCount += 1;
      pendingRefresh.push(() => options.success(ok({ token: 'new-token' })));
      // 模拟异步响应：等两个请求都发出后才回 refresh
      setTimeout(() => {
        releaseRefresh = releaseRefresh || (() => {});
        pendingRefresh.forEach((fn) => fn());
      }, 0);
      return;
    }
    if (options.header.Authorization === 'Bearer new-token') {
      options.success(ok(options.url.split('/').pop()));
      return;
    }
    options.success(unauthorized());
  };

  const [first, second] = await Promise.all([
    request('/api/one', 'POST', {}),
    request('/api/two', 'POST', {})
  ]);

  expect(first).toEqual('one');
  expect(second).toEqual('two');
  expect(refreshCount).toBe(1);
  // 本地缓存已加密：不再以明文保存，读取经 getToken 解密
  expect(storage.cs_token).not.toBe('new-token');
  expect(storage.cs_token).toMatch(/^enc:v1:/);
  expect(getToken()).toBe('new-token');
  expect(releaseRefresh).not.toBeNull();
});

test('刷新失败时清会话回授权页并错误标记 isUnauthorized', async () => {
  respond = (options) => {
    if (options.url.endsWith('/api/auth/refresh')) {
      options.success({ statusCode: 401, data: { code: 40101, message: '登录已过期', data: null } });
      return;
    }
    options.success(unauthorized());
  };

  await expect(request('/api/workbench/overview', 'POST', {})).rejects.toMatchObject({
    code: 40101,
    isUnauthorized: true
  });
  expect(storage.cs_token).toBeUndefined();
  expect(storage.cs_teacher).toBeUndefined();
  expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/auth/index' });
});

test('重放后仍 401 不再刷新，直接清会话回授权页', async () => {
  let refreshCount = 0;
  respond = (options) => {
    if (options.url.endsWith('/api/auth/refresh')) {
      refreshCount += 1;
      options.success(ok({ token: 'new-token' }));
      return;
    }
    options.success(unauthorized());
  };

  await expect(request('/api/one', 'POST', {})).rejects.toMatchObject({ isUnauthorized: true });
  expect(refreshCount).toBe(1);
  expect(wxMock.reLaunch).toHaveBeenCalled();
});

test('业务体 code=40101（HTTP 200）同样触发刷新', async () => {
  respond = (options) => {
    if (options.url.endsWith('/api/auth/refresh')) {
      options.success(ok({ token: 'new-token' }));
      return;
    }
    if (options.header.Authorization === 'Bearer new-token') {
      options.success(ok('replayed'));
      return;
    }
    options.success({ statusCode: 200, data: { code: 40101, message: '登录已过期', data: null } });
  };

  await expect(request('/api/one', 'POST', {})).resolves.toBe('replayed');
});

test('无令牌时不发刷新请求，直接清会话回授权页', async () => {
  delete storage.cs_token;
  let refreshCount = 0;
  respond = (options) => {
    if (options.url.endsWith('/api/auth/refresh')) {
      refreshCount += 1;
    }
    options.success(unauthorized());
  };

  await expect(request('/api/one', 'POST', {})).rejects.toMatchObject({ isUnauthorized: true });
  expect(refreshCount).toBe(0);
  expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/auth/index' });
});
