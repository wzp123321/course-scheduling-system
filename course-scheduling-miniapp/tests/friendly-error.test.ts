/**
 * 小程序友好错误文案：错误码不得出现在页面提示中，网络/服务异常只给通俗提示。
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

const storage: Record<string, string> = {};
let respond: (options: WxRequestOptions) => void;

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
const { friendlyErrorText } = require('../utils/error') as typeof import('../utils/error');
// eslint-disable-next-line @typescript-eslint/no-var-requires
const { request } = require('../utils/request') as typeof import('../utils/request');

const toastTitles = (): string[] => {
  return wxMock.showToast.mock.calls.map((call) => (call[0] as { title: string }).title);
};

beforeEach(() => {
  jest.useFakeTimers();
  jest.clearAllMocks();
  Object.keys(storage).forEach((key) => delete storage[key]);
  respond = () => undefined;
});

afterEach(() => {
  jest.runOnlyPendingTimers();
  jest.useRealTimers();
});

test('错误码映射为教师可读文案且不含数字码', () => {
  const samples = [
    { code: 40001, message: '参数校验失败: name size 20' },
    { code: 40005, message: 'Upload invalid: magic mismatch' },
    { code: 40102, message: 'LOGIN_FAILED(40102)' },
    { code: 42201, message: 'STATE_NOT_ALLOWED' },
    { code: 42901, message: '请求过于频繁' },
    { code: 50000, message: 'NullPointerException at ...' },
    { code: 99999, message: 'unknown internal code 99999' }
  ];
  for (const sample of samples) {
    const text = friendlyErrorText(sample);
    expect(text).toBeTruthy();
    expect(text).not.toMatch(/\d{4,5}/);
    expect(text).not.toMatch(/request:fail|Exception|HTTP/i);
  }
});

test('业务错误只弹友好提示，不展示后端错误码或技术 message', async () => {
  respond = (options) => {
    options.success({
      statusCode: 200,
      data: { code: 42901, message: 'RATE_LIMITED 42901', data: null }
    });
  };

  await expect(request('/api/lessons/query', 'POST', {})).rejects.toMatchObject({
    code: 42901,
    message: '操作太频繁，请稍后再试'
  });
  expect(toastTitles()).toEqual(['操作太频繁，请稍后再试']);
});

test('网络失败不展示 request:fail 原始 errMsg', async () => {
  respond = (options) => {
    options.fail({ errMsg: 'request:fail url not in domain list' });
  };

  await expect(request('/api/lessons/query', 'POST', {})).rejects.toMatchObject({
    code: 50000,
    message: '网络异常，请检查网络后重试'
  });
  expect(toastTitles()).toEqual(['网络异常，请检查网络后重试']);
});
