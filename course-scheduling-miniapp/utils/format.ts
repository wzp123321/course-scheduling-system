/**
 * 展示层格式化纯函数（无 wx 依赖，可独立单测）。
 */

/** 手机号掩码：13800136204 → 138****6204（非 11 位原样返回） */
export const maskPhone = (phone: string): string => {
  const p = phone || '';
  return p.length === 11 ? `${p.slice(0, 3)}****${p.slice(7)}` : p;
};
