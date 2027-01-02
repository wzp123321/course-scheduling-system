/** 手机号：11 位，1 开头（契约 §2.1 / §5.2） */
export const PHONE_PATTERN = /^1\d{10}$/

/** 密码长度：8–20 位（契约 §2.1 / §2.5） */
export const PASSWORD_MIN_LENGTH = 8
export const PASSWORD_MAX_LENGTH = 20

export const isPhone = (value: string): boolean => {
  return PHONE_PATTERN.test(value)
};

/** 选填手机号：空串放行，非空须为 11 位手机号 */
export const isOptionalPhone = (value: string): boolean => {
  return value === '' || PHONE_PATTERN.test(value)
};

/** 密码不 trim，按原始字符数判断 8–20 位 */
export const isPassword = (value: string): boolean => {
  return value.length >= PASSWORD_MIN_LENGTH && value.length <= PASSWORD_MAX_LENGTH
};

export const isBlank = (value: string | null | undefined): boolean => {
  return value === null || value === undefined || value.trim() === ''
};

/** 超长判断（按字符数，空值放行） */
export const exceedsMaxLength = (value: string, max: number): boolean => {
  return value.length > max
};
