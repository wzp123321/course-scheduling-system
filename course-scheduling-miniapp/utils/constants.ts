/**
 * 小程序公共常量（HTTP 状态 / 业务码 / 提示时长）。
 * 业务码口径见 docs/design/api-contract.md §1.2；此处仅收敛代码里直接比较的字面量。
 */

/** HTTP 状态码 */
export const HTTP_STATUS = {
  OK: 200,
  UNAUTHORIZED: 401
} as const;

/** 契约 §1.2 业务码 */
export const BIZ_CODE = {
  OK: 0,
  /** 参数校验失败 */
  PARAM_INVALID: 40001,
  /** 来源端缺失/非法 */
  SOURCE_CLIENT_INVALID: 40003,
  /** 未登录或登录已失效 */
  UNAUTHENTICATED: 40101,
  /** 课后记录已存在 */
  NOTE_EXISTS: 40903,
  /** 系统内部错误 */
  INTERNAL_ERROR: 50000
} as const;

/** 轻提示：最长展示字符数与停留时长（毫秒） */
export const TOAST_MAX_CHARS = 16;
export const TOAST_DURATION_MS = 1600;
