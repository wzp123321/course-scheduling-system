/* eslint-disable @typescript-eslint/no-explicit-any -- 测试夹具说明：Page/Component 配置与页面实例为运行时对象，mock 需动态结构 */
/**
 * 「我的」页交互单测（页面级）：覆盖缓存展示与静默刷新、刷新失败保留缓存、
 * 未登录跳授权页、新手指引重看开关、前往后台文案引导、
 * 解绑微信（确认/取消/失败/防重入）、退出登录（确认/取消）。
 */
jest.mock('../api/auth', () => ({ wechatUnbind: jest.fn(), logout: jest.fn() }));
jest.mock('../api/teachers', () => ({ fetchMe: jest.fn() }));
jest.mock('../utils/auth', () => ({
  getTeacher: jest.fn(),
  setTeacher: jest.fn(),
  clearSession: jest.fn()
}));

import { logout, wechatUnbind } from '../api/auth';
import { fetchMe } from '../api/teachers';
import { clearSession, getTeacher, setTeacher } from '../utils/auth';

const unbindMock = wechatUnbind as jest.Mock;
const logoutMock = logout as jest.Mock;
const fetchMeMock = fetchMe as jest.Mock;
const getTeacherMock = getTeacher as jest.Mock;
const setTeacherMock = setTeacher as jest.Mock;
const clearSessionMock = clearSession as jest.Mock;

interface PageInstance {
  data: Record<string, any>;
  setData: (patch: Record<string, unknown>) => void;
  [key: string]: any;
}

let pageConfig: Record<string, any>;

const wxMock = {
  reLaunch: jest.fn(),
  showToast: jest.fn(),
  showModal: jest.fn()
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

/** 让 wx.showModal 以指定确认结果回调 */
const modalConfirms = (confirm: boolean): void => {
  wxMock.showModal.mockImplementation((opts: { success?: (res: { confirm: boolean }) => void }) => {
    opts.success?.({ confirm });
  });
};

const cachedTeacher = { id: 1, name: '张老师', phone: '13800136204', openid: 'o1' };

beforeAll(() => {
  const configs: Record<string, any>[] = [];
  (globalThis as unknown as { Page: (cfg: Record<string, unknown>) => void }).Page = (cfg) => {
    configs.push(cfg as Record<string, any>);
  };
  // 依赖的授权页同样会在有 Page 时注册，按数据特征取「我的」页配置
  require('../pages/mine/index');
  pageConfig = configs.find((cfg) => cfg.data && 'phoneMasked' in cfg.data) as Record<string, any>;
});

beforeEach(() => {
  jest.clearAllMocks();
  getTeacherMock.mockReturnValue(cachedTeacher);
  fetchMeMock.mockResolvedValue(cachedTeacher);
  unbindMock.mockResolvedValue({});
  modalConfirms(true);
});

describe('pages/mine 展示与引导', () => {
  test('onShow 渲染缓存中的姓名、掩码手机号与绑定状态', () => {
    const page = createPage();
    page.onShow();
    expect(page.data).toMatchObject({
      name: '张老师',
      phoneMasked: '138****6204',
      wechatBound: '已绑定'
    });
  });

  test('静默刷新返回最新教师信息：写回缓存并更新展示（已解绑）', async () => {
    const latest = { ...cachedTeacher, name: '张老师（新）', openid: null };
    fetchMeMock.mockResolvedValue(latest);
    const page = createPage();
    page.onShow();
    await flushAsync();

    expect(setTeacherMock).toHaveBeenCalledWith(latest);
    expect(page.data).toMatchObject({ name: '张老师（新）', wechatBound: '未绑定' });
  });

  test('刷新失败保留本地缓存展示', async () => {
    fetchMeMock.mockRejectedValue(new Error('网络错误'));
    const page = createPage();
    page.onShow();
    await flushAsync();

    expect(page.data).toMatchObject({
      name: '张老师',
      phoneMasked: '138****6204',
      wechatBound: '已绑定'
    });
  });

  test('本地无教师缓存：直接跳授权页且不请求刷新', () => {
    getTeacherMock.mockReturnValue(null);
    const page = createPage();
    page.onShow();
    expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/auth/index' });
    expect(fetchMeMock).not.toHaveBeenCalled();
  });

  test('重看新手指引：开关导览弹层不写已读标记', () => {
    const page = createPage();
    expect(page.data.guideVisible).toBe(false);
    page.onOpenGuide();
    expect(page.data.guideVisible).toBe(true);
    page.onCloseGuide();
    expect(page.data.guideVisible).toBe(false);
  });

  test('前往电脑端后台：只弹文案提示不跳转', () => {
    const page = createPage();
    page.onGoAdmin();
    expect(wxMock.showToast).toHaveBeenCalledWith({
      title: '请使用电脑浏览器访问管理后台',
      icon: 'none',
      duration: 2200
    });
    expect(wxMock.reLaunch).not.toHaveBeenCalled();
  });
});

describe('pages/mine 解绑与退出', () => {
  test('解绑微信：确认后调用接口、清会话并回授权页', async () => {
    const page = createPage();
    page.onUnbind();
    expect(wxMock.showModal).toHaveBeenCalled();
    expect(page.data.submitting).toBe(true);
    await flushAsync();

    expect(unbindMock).toHaveBeenCalledTimes(1);
    expect(clearSessionMock).toHaveBeenCalledTimes(1);
    expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/auth/index' });
  });

  test('解绑微信：取消确认不调用接口', () => {
    modalConfirms(false);
    const page = createPage();
    page.onUnbind();
    expect(unbindMock).not.toHaveBeenCalled();
    expect(page.data.submitting).toBe(false);
    expect(wxMock.reLaunch).not.toHaveBeenCalled();
  });

  test('解绑失败：复位 submitting 留在当前页', async () => {
    unbindMock.mockRejectedValue(new Error('网络错误'));
    const page = createPage();
    page.onUnbind();
    await flushAsync();

    expect(page.data.submitting).toBe(false);
    expect(clearSessionMock).not.toHaveBeenCalled();
    expect(wxMock.reLaunch).not.toHaveBeenCalled();
  });

  test('解绑提交中再次点击不重复弹确认框', () => {
    const page = createPage();
    page.setData({ submitting: true });
    page.onUnbind();
    expect(wxMock.showModal).not.toHaveBeenCalled();
  });

  test('退出登录：确认后调用服务端登出并清会话回授权页；取消则不动', async () => {
    logoutMock.mockResolvedValue(null);
    const page = createPage();
    modalConfirms(false);
    page.onLogout();
    expect(clearSessionMock).not.toHaveBeenCalled();
    expect(wxMock.reLaunch).not.toHaveBeenCalled();

    modalConfirms(true);
    page.onLogout();
    await flushAsync();
    expect(logoutMock).toHaveBeenCalledTimes(1);
    expect(clearSessionMock).toHaveBeenCalledTimes(1);
    expect(wxMock.reLaunch).toHaveBeenCalledWith({ url: '/pages/auth/index' });
  });
});
