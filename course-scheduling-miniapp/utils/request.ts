/**
 * 统一请求层。
 * 口径依据：
 * - docs/design/api-contract.md §0/§1.5：全部 /api 请求须带 X-Source-Client（含查询），写请求由后端落 operation_log.source_client；
 * - openspec/changes/miniapp-teacher-mobile/design.md §4：注入 Authorization，401 清令牌回授权页，40003 单独提示。
 * 错误提示只弹一次（并发失败不重复弹），静默模式由调用方（如轮询 / 刷新）声明。
 */

/** 网关地址：上线前替换为实际 HTTPS 域名（需在微信公众平台配置合法域名）。 */
export const BASE_URL = 'https://your-gateway.example.com';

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
import { getToken, clearSession } from './auth';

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
    wx.request({
      url: `${BASE_URL}${path}`,
      method,
      data: data ?? {},
      header,
      success(res) {
        if (res.statusCode === 401) {
          clearSession();
          redirectToAuth();
          reject(buildError(40101, '登录已过期，请重新绑定', res.statusCode));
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
