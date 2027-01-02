/**
 * 列表查询状态机单测：
 * - 请求序号防竞态（旧响应序号不一致直接丢弃）
 * - 失败清空列表与总数
 * - 查询条件变化重置分页
 * - 翻页追加与 hasMore
 */
import {
  createListQuery,
  startQuery,
  resolveQuery,
  rejectQuery,
  emptyPage,
  ListQueryState
} from '../utils/list-query';

interface Item {
  id: number;
}

const pageOf = (ids: number[], total: number): { list: Item[]; total: number } => {
  return { list: ids.map((id) => ({ id })), total };
};

describe('createListQuery', () => {
  test('初始状态：seq=0、page=1、列表为空', () => {
    const state = createListQuery<Item>('month:2026-12', 20);
    expect(state.seq).toBe(0);
    expect(state.condition).toBe('month:2026-12');
    expect(state.page).toBe(1);
    expect(state.size).toBe(20);
    expect(state.items).toEqual([]);
    expect(state.total).toBe(0);
    expect(state.hasMore).toBe(false);
  });
});

describe('请求序号防竞态', () => {
  test('条件变化后，旧序号响应被丢弃，新序号响应生效', () => {
    let state: ListQueryState<Item> = createListQuery<Item>('month:2026-12');
    const first = startQuery(state); // seq=1
    state = first.state;
    expect(first.seq).toBe(1);

    // 条件变化（月份切换）触发第二次查询 seq=2
    const second = startQuery(state, { condition: 'month:2027-01' });
    state = second.state;
    expect(second.seq).toBe(2);
    expect(second.page).toBe(1);

    // 旧响应（seq=1）迟到：直接丢弃，状态不变
    const stale = resolveQuery(state, 1, pageOf([101, 102], 2));
    expect(stale).toBe(state);
    expect(stale.items).toEqual([]);

    // 新响应（seq=2）生效
    state = resolveQuery(state, 2, pageOf([201, 202, 203], 5));
    expect(state.items.map((i) => i.id)).toEqual([201, 202, 203]);
    expect(state.total).toBe(5);
    expect(state.hasMore).toBe(true);
  });

  test('过期失败响应不影响已生效数据', () => {
    let state = createListQuery<Item>('cond');
    const q1 = startQuery(state);
    state = q1.state;
    state = resolveQuery(state, q1.seq, pageOf([1, 2], 2));

    const q2 = startQuery(state, { condition: 'cond2' });
    state = q2.state;

    // seq=1 的失败回调迟到：不清空已生效列表
    const rejected = rejectQuery(state, q1.seq);
    expect(rejected).toBe(state);
    expect(state.items.map((i) => i.id)).toEqual([1, 2]);
  });

  test('每次发起查询序号严格递增', () => {
    let state = createListQuery<Item>('c');
    const seqs: number[] = [];
    for (let i = 0; i < 5; i++) {
      const q = startQuery(state, { condition: `c${i}` });
      state = q.state;
      seqs.push(q.seq);
    }
    expect(seqs).toEqual([1, 2, 3, 4, 5]);
  });
});

describe('失败清空列表与总数', () => {
  test('当前序号失败后 items 与 total 被清空', () => {
    let state = createListQuery<Item>('cond');
    const q = startQuery(state);
    state = q.state;
    state = resolveQuery(state, q.seq, pageOf([1, 2, 3], 3));
    expect(state.items.length).toBe(3);

    const fail = startQuery(state, { condition: 'cond' });
    state = fail.state;
    state = rejectQuery(state, fail.seq);
    expect(state.items).toEqual([]);
    expect(state.total).toBe(0);
    expect(state.hasMore).toBe(false);
  });
});

describe('查询条件变化重置分页', () => {
  test('条件不变翻页：page 递增并追加', () => {
    let state = createListQuery<Item>('cond');
    const first = startQuery(state);
    state = first.state;
    state = resolveQuery(state, first.seq, pageOf([1, 2], 4));

    const second = startQuery(state, { append: true });
    expect(second.page).toBe(2);
    state = second.state;
    state = resolveQuery(state, second.seq, pageOf([3, 4], 4));
    expect(state.items.map((i) => i.id)).toEqual([1, 2, 3, 4]);
    expect(state.hasMore).toBe(false);
  });

  test('条件变化：page 重置为 1，响应后替换（而非追加）列表', () => {
    let state = createListQuery<Item>('2026-12');
    const first = startQuery(state);
    state = first.state;
    state = resolveQuery(state, first.seq, pageOf([1, 2], 2));

    const changed = startQuery(state, { condition: '2027-01' });
    state = changed.state;
    expect(state.page).toBe(1);
    expect(state.condition).toBe('2027-01');

    state = resolveQuery(state, changed.seq, pageOf([9], 1));
    expect(state.items.map((i) => i.id)).toEqual([9]);
  });

  test('翻页请求失败：清空列表（保守口径：失败即清空）', () => {
    let state = createListQuery<Item>('cond');
    const first = startQuery(state);
    state = first.state;
    state = resolveQuery(state, first.seq, pageOf([1, 2], 5));

    const second = startQuery(state, { append: true });
    state = second.state;
    state = rejectQuery(state, second.seq);
    expect(state.items).toEqual([]);
    expect(state.total).toBe(0);
  });
});

describe('emptyPage', () => {
  test('空页兜底', () => {
    expect(emptyPage()).toEqual({ list: [], total: 0 });
  });
});
