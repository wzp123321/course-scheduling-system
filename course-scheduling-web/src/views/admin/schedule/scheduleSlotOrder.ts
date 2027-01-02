/** 时段列展示顺序：按开始时间升序（FR-18）。
 *
 * 时段模板 sortOrder 允许重复（两个时段可同为 1），接口按 sortOrder ASC, id ASC
 * 返回时会出现「10:00-12:00 排在 09:00-10:30 之前」的乱序。此处按 startTime
 * 字典序（HH:mm 格式字典序即时间序）稳定重排；startTime 相同保持原相对顺序。
 */
export const sortSlotsByStartTime = <T extends { startTime: string }>(slots: T[]): T[] => {
  return [...slots].sort((a, b) => {
    if (a.startTime !== b.startTime) return a.startTime < b.startTime ? -1 : 1
    return 0
  })
};
