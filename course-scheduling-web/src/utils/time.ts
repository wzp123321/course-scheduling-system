/** 'HH:mm' → 当日分钟数：'09:30' → 570 */
export const timeToMinutes = (hhmm: string): number => {
  const [h, m] = hhmm.split(':')
  return Number(h) * 60 + Number(m)
};

/** 结束减开始（分钟），可负，用于起止校验提示 */
export const diffMinutes = (start: string, end: string): number => {
  return timeToMinutes(end) - timeToMinutes(start)
};

/** 时段区间文案：'09:00-10:30' */
export const formatSlotRange = (start: string, end: string): string => {
  return `${start}-${end}`
};

/** 半开区间重叠判断：aStart < bEnd && bStart < aEnd（HH:mm 可直接按字符串比较） */
export const isTimeOverlap = (aStart: string, aEnd: string, bStart: string, bEnd: string): boolean => {
  return aStart < bEnd && bStart < aEnd
};
