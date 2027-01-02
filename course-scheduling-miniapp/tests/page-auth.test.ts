/* eslint-disable @typescript-eslint/no-explicit-any -- 测试夹具说明：Page/Component 配置与页面实例为运行时对象，mock 需动态结构 */
/**
 * 授权绑定页交互单测（页面级）：覆盖已有令牌续期（成功/失败）、微信授权取 code（成功/失败）、
 * 表单校验拦截、绑定提交与成功落地、错误码回填（40102/40104）、无 code 兜底重取、
 * loading 防重入、输入清错。
 */
jest.mock('../api/auth', () => ({
  wechatBind: jest.fn(),
  refreshToken: jest.fn()
}));
jest.mock('../utils/auth', () => ({
  getToken: jest.fn(),
  setToken: jest.fn(),
  setTeacher: jest.fn(),
  clearSession: jest.fn()
}));

import { refreshToken, wechatBind } from '../api/auth';
import { getToken, setTeacher, setToken } from '../utils/auth';

const refreshMock = refreshToken as jest.Mock;
const bindMock = wechatBind as jest.Mock;
const getTokenMock = getToken as jest.Mock;
const setTokenMock = setToken as jest.Mock;
const setTeacherMock = setTeacher as jest.Mock;

interface PageInstance {
  data: Record<string, any>;
  setData: (patch: Record<string, unknown>) => void;
  [key: string]: any;
}

let pageConfig: Record<string, any>;

const wxMock = {
  login: jest.fn(),
  reLaunch: jest.fn(),
  showToast: jest.fn()
};
(globalThis as unknown as { wx: unknown }).wx = wxMock;

const flushAsync = (): Promise<void> => {
  return new Promise((resolve) => setTimeout(resolve, 0));
};

const createPage = (): PageInstance => {
  const inst = {
    ...pageConfig,
    data: JSON.parse(JSON.stringify(pageConfig.data))
  } as PageInstance;
  inst.setData = (patch: Record<string, unknown>) => {
    Object.assign(inst.data, patch);
  };
  return inst;
};

/** wx.login 成功返回指定 code */
const loginReturns = (code: string): void => {
  wxMock.login.mockImplementation((opts: { success?: (res: { code: string }) => void }) => {
    opts.success?.({ code });
  });
};

const teacher = { id: 1, name: '张老师', phone: '13800136204', openid: 'o1' };

beforeAll(() => {
  (globalThis as unknown as { Page: (cfg: Record<string, unknown>) => void }).Page = (cfg) => {
    pageConfig = cfg;
  };
  require('../pages/auth/index');
});

beforeEach(() => {
  jest.clearAllMocks();
  getTokenMock.mockReturnValue('');
  loginReturns('code-1');
});

describe('pages/auth 已有令牌续期', () => {
  test('本地无令牌：不发起续期校验', () => {
    const page = createPage();
    page.onLoad();
    expect(refreshMock).not.toHaveBeenCalled();
    expect(page.data.checking).toBe(false);
  });

  test('续期成功：写回新令牌与教师信息并直达今日课表', async () => {
    getTokenMock.mockReturnValue('old-token');
    refreshMock.mockResolvedValue({ token: 'new-token', teacher });
    const page = createPage();
    page.onLoad();
    expect(page.data.checking).toBe(true);
    await flushAsync();

    expect(refreshMock).toHaveBeenCalledWith('old-token');
    expect(setTokenMock).toHaveBeenCalledWith('new-token');
    expect(setTeacherMock).toHaveBeenCalledWith(teacher);
    expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/today/index' });
  });

  test('续期失败：结束校验态回落授权页，不跳转', async () => {
    getTokenMock.mockReturnValue('expired-token');
    refreshMock.mockRejectedValue({ code: 40101, message: '登录状态已失效' });
    const page = createPage();
    page.onLoad();
    await flushAsync();

    expect(page.data.checking).toBe(false);
    expect(wxMock.reLaunch).not.toHaveBeenCalled();
    expect(setTokenMock).not.toHaveBeenCalled();
  });
});

describe('pages/auth 微信授权', () => {
  test('授权成功：取到 code 进入绑定表单', () => {
    const page = createPage();
    page.onWechatAuth();
    expect(wxMock.login).toHaveBeenCalledTimes(1);
    expect(page.data.step).toBe('bind');
    expect(page.data.wxCode).toBe('code-1');
  });

  test('授权回调无 code：提示失败并留在授权页', () => {
    loginReturns('');
    const page = createPage();
    page.onWechatAuth();
    expect(wxMock.showToast).toHaveBeenCalledWith({ title: '微信授权失败，请重试', icon: 'none' });
    expect(page.data.step).toBe('auth');
  });

  test('wx.login 调用失败：提示失败并留在授权页', () => {
    wxMock.login.mockImplementation((opts: { fail?: () => void }) => {
      opts.fail?.();
    });
    const page = createPage();
    page.onWechatAuth();
    expect(wxMock.showToast).toHaveBeenCalledWith({ title: '微信授权失败，请重试', icon: 'none' });
    expect(page.data.step).toBe('auth');
  });

  test('校验中或提交中点击授权被忽略', () => {
    const page = createPage();
    page.setData({ checking: true });
    page.onWechatAuth();
    page.setData({ checking: false, loading: true });
    page.onWechatAuth();
    expect(wxMock.login).not.toHaveBeenCalled();
  });
});

describe('pages/auth 绑定提交', () => {
  test('空表单提交：展示两处字段错误且不调用接口', () => {
    const page = createPage();
    page.onSubmit();
    expect(page.data.phoneError).toBe('请输入手机号');
    expect(page.data.passwordError).toBe('请输入电脑端登录密码');
    expect(bindMock).not.toHaveBeenCalled();
    expect(page.data.loading).toBe(false);
  });

  test('手机号格式非法：只提示手机号错误', () => {
    const page = createPage();
    page.onPhoneInput({ detail: { value: '1380013620' } });
    page.onPasswordInput({ detail: { value: 'secret123' } });
    page.onSubmit();
    expect(page.data.phoneError).toBe('请输入正确的 11 位手机号');
    expect(page.data.passwordError).toBe('');
    expect(bindMock).not.toHaveBeenCalled();
  });

  test('绑定成功：提交 login code + 手机号（trim）+ 密码，落地令牌并跳今日课表', async () => {
    bindMock.mockResolvedValue({ token: 'jwt-token', teacher });
    const page = createPage();
    page.onWechatAuth();
    page.onPhoneInput({ detail: { value: ' 13800136204 ' } });
    page.onPasswordInput({ detail: { value: 'secret123' } });
    page.onSubmit();
    expect(page.data.loading).toBe(true);
    await flushAsync();

    expect(bindMock).toHaveBeenCalledWith('code-1', '13800136204', 'secret123');
    expect(setTokenMock).toHaveBeenCalledWith('jwt-token');
    expect(setTeacherMock).toHaveBeenCalledWith(teacher);
    expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/today/index' });
  });

  test('40102 密码错误：回填错误文案并复位 loading，保留 code 可重试', async () => {
    bindMock.mockRejectedValue({ code: 40102, message: '手机号或密码错误' });
    const page = createPage();
    page.onWechatAuth();
    page.onPhoneInput({ detail: { value: '13800136204' } });
    page.onPasswordInput({ detail: { value: 'wrong-pwd' } });
    page.onSubmit();
    await flushAsync();

    expect(page.data.loading).toBe(false);
    expect(page.data.submitError).toBe('手机号或密码错误，连续失败后需等待 60 秒再试');
    expect(page.data.wxCode).toBe('code-1');
    expect(wxMock.reLaunch).not.toHaveBeenCalled();
  });

  test('40104 微信授权失败：清空已失效 code，下次提交重新取', async () => {
    bindMock.mockRejectedValue({ code: 40104, message: 'code 失效' });
    const page = createPage();
    page.onWechatAuth();
    page.onPhoneInput({ detail: { value: '13800136204' } });
    page.onPasswordInput({ detail: { value: 'secret123' } });
    page.onSubmit();
    await flushAsync();

    expect(page.data.loading).toBe(false);
    expect(page.data.submitError).toBe('微信授权失败，请重新提交');
    expect(page.data.wxCode).toBe('');
  });

  test('无 code 时提交兜底重新 wx.login 取 code 再绑定', async () => {
    bindMock.mockResolvedValue({ token: 'jwt-token', teacher });
    const page = createPage();
    page.onPhoneInput({ detail: { value: '13800136204' } });
    page.onPasswordInput({ detail: { value: 'secret123' } });
    loginReturns('fresh-code');
    page.onSubmit();
    await flushAsync();

    expect(wxMock.login).toHaveBeenCalledTimes(1);
    expect(page.data.wxCode).toBe('fresh-code');
    expect(bindMock).toHaveBeenCalledWith('fresh-code', '13800136204', 'secret123');
  });

  test('兜底重新取 code 失败：提示错误并复位 loading', async () => {
    const page = createPage();
    page.onPhoneInput({ detail: { value: '13800136204' } });
    page.onPasswordInput({ detail: { value: 'secret123' } });
    wxMock.login.mockImplementation((opts: { fail?: () => void }) => {
      opts.fail?.();
    });
    page.onSubmit();
    await flushAsync();

    expect(page.data.loading).toBe(false);
    expect(page.data.submitError).toBe('微信授权失败，请重试');
    expect(bindMock).not.toHaveBeenCalled();
  });

  test('提交中再次点击不重复请求', async () => {
    let resolveBind: (v: { token: string; teacher: typeof teacher }) => void = () => {};
    bindMock.mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveBind = resolve;
        })
    );
    const page = createPage();
    page.onWechatAuth();
    page.onPhoneInput({ detail: { value: '13800136204' } });
    page.onPasswordInput({ detail: { value: 'secret123' } });

    page.onSubmit();
    page.onSubmit();
    expect(bindMock).toHaveBeenCalledTimes(1);
    resolveBind({ token: 'jwt-token', teacher });
    await flushAsync();
  });

  test('输入手机号 / 密码时清空对应字段错误', () => {
    const page = createPage();
    page.onSubmit();
    expect(page.data.phoneError).toBe('请输入手机号');

    page.onPhoneInput({ detail: { value: '1' } });
    expect(page.data.phoneError).toBe('');
    expect(page.data.passwordError).toBe('请输入电脑端登录密码');

    page.onPasswordInput({ detail: { value: 'p' } });
    expect(page.data.passwordError).toBe('');
  });
});
