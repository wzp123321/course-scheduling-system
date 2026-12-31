/**
 * 统一请求层。
 * 口径依据：
 * - docs/design/api-contract.md §0/§1.5：全部 /api 请求须带 X-Source-Client（含查询），写请求由后端落 operation_log.source_client；
 * - openspec/changes/miniapp-teacher-mobile/design.md §4：注入 Authorization；401 / 40101 先单飞调 /api/auth/refresh 换发令牌并重放一次，
 *   刷新失败才清令牌回授权页；40003 单独提示。
 * 错误提示只弹一次（并发失败不重复弹），静默模式由调用方（如轮询 / 刷新）声明。
 */

/** 网关地址：上线前替换为实际 HTTPS 域名（需在微信公众平台配置合法域名）。 */
export const BASE_URL = 'https://youkebu.xyz';

export const SOURCE_CLIENT = 'miniapp';

// 小程序运行时全局定时器（wx.setTimeout 未进 API typings，用全局 setTimeout 等价）
declare function setTimeout(cb: () => void, ms: number): number;

/** 统一响应体（契约 §1.1，字段名为 code，非 errcode） */
export interface ApiResponse<T> {
  code: number;
  message: string;
  data: T;
}

/** request 层 reject 的错误对象 */
export interface ApiError {
  code: number;
  message: string;
  httpStatus: number;
  /** 40003：来源端缺失/非法，属客户端缺陷 */
  isSourceClientInvalid: boolean;
  /** 401：令牌无效/过期，已清本地会话并跳转授权页 */
  isUnauthorized: boolean;
}

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE';

// 令牌存取见 utils/auth.ts
import { getToken, setToken, clearSession } from './auth';

let toastVisible = false;

/** 提示不重复弹：并发请求同时失败时只弹第一条。 */
export function showErrorOnce(message: string): void {
  if (toastVisible) {
    return;
  }
  toastVisible = true;
  const text = message.length > 16 ? `${message.slice(0, 16)}…` : message;
  wx.showToast({ title: text || '请求失败', icon: 'none', duration: 1600 });
  setTimeout(() => {
    toastVisible = false;
  }, 1600);
}

/** 清本地令牌并回到授权页（reLaunch 关闭所有页面栈）。 */
export function redirectToAuth(): void {
  wx.reLaunch({ url: '/pages/auth/index' });
}

/** 登录失效统一收口：清会话（含教师缓存）并回授权页。 */
function failUnauthorized(): void {
  clearSession();
  redirectToAuth();
}

let refreshInFlight: Promise<string | null> | null = null;

/**
 * 401 单飞刷新：用过期令牌调 POST /api/auth/refresh 换发新令牌并写回本地。
 * 并发 401 共享同一次刷新（只发一个 refresh 请求）；失败返回 null，由调用方清会话回授权页。
 */
function refreshTokenOnce(expiredToken: string): Promise<string | null> {
  if (!refreshInFlight) {
    refreshInFlight = new Promise<string | null>((resolve) => {
      wx.request({
        url: `${BASE_URL}/api/auth/refresh`,
        method: 'POST',
        data: { token: expiredToken },
        header: { 'content-type': 'application/json', 'X-Source-Client': SOURCE_CLIENT },
        success(res) {
          const body = res.data as ApiResponse<{ token: string }> | undefined;
          if (res.statusCode === 200 && body && body.code === 0 && body.data && body.data.token) {
            setToken(body.data.token);
            resolve(body.data.token);
          } else {
            resolve(null);
          }
        },
        fail() {
          resolve(null);
        }
      });
    }).then(
      (token) => {
        refreshInFlight = null;
        return token;
      },
      () => {
        refreshInFlight = null;
        return null;
      }
    );
  }
  return refreshInFlight;
}

/** 供非 request 通道（如 uploadImage）复用：401 后尝试换发新令牌，失败返回 null。 */
export function refreshAccessToken(expiredToken: string): Promise<string | null> {
  return refreshTokenOnce(expiredToken);
}

function buildError(
  code: number,
  message: string,
  httpStatus: number
): ApiError {
  return {
    code,
    message,
    httpStatus,
    isSourceClientInvalid: code === 40003,
    isUnauthorized: code === 40101 || httpStatus === 401
  };
}

export interface RequestOptions {
  /** 静默模式：失败不弹提示（竞态丢弃 / 后台刷新场景使用） */
  silent?: boolean;
}

export function request<T>(
  path: string,
  method: Method,
  data?: unknown,
  options?: RequestOptions
): Promise<T> {
  return doRequest<T>(path, method, data, options, true);
}

/**
 * 请求实现：allowRefresh=true 时遇到 401/40101 先单飞刷新并重放一次（重放时置 false 防循环）；
 * 刷新失败或不可刷新才清会话回授权页。
 */
function doRequest<T>(
  path: string,
  method: Method,
  data: unknown,
  options: RequestOptions | undefined,
  allowRefresh: boolean
): Promise<T> {
  const header: Record<string, string> = {
    'content-type': 'application/json',
    // 契约 §0：全部 /api 请求（含查询）必须带 X-Source-Client
    'X-Source-Client': SOURCE_CLIENT
  };
  const token = getToken();
  if (token) {
    header.Authorization = `Bearer ${token}`;
  }

  return new Promise<T>((resolve, reject) => {
    const onUnauthorized = (): void => {
      if (allowRefresh && token) {
        refreshTokenOnce(token).then((newToken) => {
          if (!newToken) {
            failUnauthorized();
            reject(buildError(40101, '登录已过期，请重新绑定', 401));
            return;
          }
          // 用新令牌重放原请求一次；再次 401 不再刷新，直接清会话
          doRequest<T>(path, method, data, options, false).then(resolve, reject);
        });
        return;
      }
      failUnauthorized();
      reject(buildError(40101, '登录已过期，请重新绑定', 401));
    };

    wx.request({
      url: `${BASE_URL}${path}`,
      method,
      data: data ?? {},
      header,
      success(res) {
        if (res.statusCode === 401) {
          onUnauthorized();
          return;
        }
        const body = res.data as ApiResponse<T> | undefined;
        if (!body || typeof body.code !== 'number') {
          if (!options?.silent) {
            showErrorOnce('服务异常，请稍后重试');
          }
          reject(buildError(50000, '服务异常，请稍后重试', res.statusCode));
          return;
        }
        if (body.code === 40101) {
          onUnauthorized();
          return;
        }
        if (body.code !== 0) {
          if (body.code === 40003) {
            // 客户端缺陷：来源端缺失/非法，单独提示，不走通用文案
            showErrorOnce('客户端版本异常，请更新小程序');
          } else if (!options?.silent && body.message) {
            showErrorOnce(body.message);
          }
          reject(buildError(body.code, body.message, res.statusCode));
          return;
        }
        resolve(body.data);
      },
      fail(err) {
        if (!options?.silent) {
          showErrorOnce('网络异常，请稍后重试');
        }
        reject(buildError(50000, err.errMsg || '网络异常', 0));
      }
    });
  });
}

/** 带请求序号的列表查询统一走 utils/list-query.ts 的纯函数（可独立单测）。 */
export * as listQuery from './list-query';
