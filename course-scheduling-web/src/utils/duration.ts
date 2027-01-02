/** 分钟 → 小时（保留 2 位小数）：90 → 1.5 */
export const minutesToHours = (minutes: number): number => {
  return Math.round((minutes / 60) * 100) / 100
};

/** 小时 → 分钟（四舍五入）：1.5 → 90 */
export const hoursToMinutes = (hours: number): number => {
  return Math.round(hours * 60)
};

/** 时长文案：'2 小时' / '1.5 小时'；空值 '—' */
export const formatMinutes = (minutes: number | null | undefined): string => {
  if (minutes === null || minutes === undefined || Number.isNaN(minutes)) return '—'
  return `${minutesToHours(minutes)} 小时`
};
