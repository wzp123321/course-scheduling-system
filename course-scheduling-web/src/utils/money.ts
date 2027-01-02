/** 元 → 分（四舍五入到整数分） */
export const yuanToCents = (v: number | string): number => {
  return Math.round(Number(v) * 100)
};

/** 分 → 元（用于输入框回填） */
export const centsToYuan = (cents: number): number => {
  return cents / 100
};

/**
 * 分 → 人民币展示文案：¥ + 千分位 + 最多 2 位小数（整元不带小数）。
 * 20000 → '¥200'；15050 → '¥150.50'；1860000 → '¥18,600'；-100 → '−¥1'
 */
export const formatYuan = (cents: number | null | undefined): string => {
  if (cents === null || cents === undefined || Number.isNaN(cents)) return '—'
  const rounded = Math.round(cents)
  const negative = rounded < 0
  const abs = Math.abs(rounded)
  const yuan = Math.floor(abs / 100)
  const fen = abs % 100
  const integerPart = String(yuan).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  const text = fen > 0 ? `¥${integerPart}.${String(fen).padStart(2, '0')}` : `¥${integerPart}`
  return negative ? `−${text}` : text
};

/** 单价区间展示：均空 '—'；相等 ¥x；否则 ¥min – ¥max */
export const formatPriceRange = (min: number | null | undefined, max: number | null | undefined): string => {
  const hasMin = min !== null && min !== undefined
  const hasMax = max !== null && max !== undefined
  if (!hasMin && !hasMax) return '—'
  if (hasMin && !hasMax) return formatYuan(min)
  if (!hasMin && hasMax) return formatYuan(max)
  if (min === max) return formatYuan(min)
  return `${formatYuan(min)} – ${formatYuan(max)}`
};
