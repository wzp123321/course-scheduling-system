/**
 * 列表查询状态机（纯函数，无 wx 依赖，可独立单测）。
 * 口径依据 openspec design.md §4：列表查询统一带请求序号防竞态，
 * 失败清空列表与总数，查询条件变化重置分页。
 *
 * 用法：
 *   let state = createListQuery<Biz>('cond-a', 20);
 *   const { state: s1, seq } = startQuery(state, { condition: 'cond-b' }); // 条件变化 → seq+1、page 重置 1
 *   state = s1;
 *   api.fetchList(cond, page).then(
 *     (res) => { state = resolveQuery(state, seq, res); },     // 旧序号响应被丢弃
 *     () => { state = rejectQuery(state, seq); }                // 当前序号失败 → 清空列表与总数
 *   );
 */

export interface PagedList<T> {
  list: T[];
  total: number;
}

export interface ListQueryState<T> {
  /** 最近一次发起请求的序号；响应序号 < 该值即为过期，直接丢弃 */
  seq: number;
  /** 查询条件指纹（条件变化即重置分页） */
  condition: string;
  page: number;
  size: number;
  items: T[];
  total: number;
  /** 是否还有下一页（resolve 后按 total 计算） */
  hasMore: boolean;
}

export const createListQuery = <T>(condition: string, size = 20): ListQueryState<T> => {
  return {
    seq: 0,
    condition,
    page: 1,
    size,
    items: [],
    total: 0,
    hasMore: false
  };
};

export interface StartQueryOptions {
  /** 新条件；不传表示沿用当前条件（加载下一页） */
  condition?: string;
  /** true = 追加模式（翻页），false = 首屏替换 */
  append?: boolean;
}

/**
 * 发起一次查询：序号递增；条件变化时重置回第 1 页。
 * 返回新状态与本次请求序号，调用方须在回调里带回该序号。
 */
export const startQuery = <T>(
  state: ListQueryState<T>,
  options?: StartQueryOptions
): { state: ListQueryState<T>; seq: number; page: number } => {
  const conditionChanged =
    options?.condition !== undefined && options.condition !== state.condition;
  const page = options?.append && !conditionChanged ? state.page + 1 : 1;
  return {
    state: {
      ...state,
      seq: state.seq + 1,
      condition: options?.condition ?? state.condition,
      page,
      // 条件变化即重置分页口径：翻页沿用已有列表等待追加，条件变化保留旧列表直到新响应替换
      hasMore: conditionChanged ? false : state.hasMore
    },
    seq: state.seq + 1,
    page
  };
};

/**
 * 成功响应：仅当响应序号 == 当前状态序号时生效（防竞态：过期响应直接丢弃原样返回）。
 * page 1 替换列表，page > 1 追加。
 */
export const resolveQuery = <T>(
  state: ListQueryState<T>,
  seq: number,
  result: PagedList<T>
): ListQueryState<T> => {
  if (seq !== state.seq) {
    return state;
  }
  const items =
    state.page > 1 ? [...state.items, ...result.list] : result.list;
  const total = result.total;
  return {
    ...state,
    items,
    total,
    hasMore: items.length < total
  };
};

/**
 * 失败响应：仅当序号匹配时清空列表与总数（过期失败不影响已生效数据）。
 */
export const rejectQuery = <T>(
  state: ListQueryState<T>,
  seq: number
): ListQueryState<T> => {
  if (seq !== state.seq) {
    return state;
  }
  return {
    ...state,
    items: [],
    total: 0,
    hasMore: false
  };
};

/** 响应数据兜底：分页接口 data 意外为 null 时返回空页，避免 resolveQuery 收到 null。 */
export const emptyPage = <T>(): PagedList<T> => {
  return { list: [], total: 0 };
};
