/**
 * 收费页：只读查询（tasks 6.1）。
 * 独立 month 状态（openspec design.md §5）；本月实际收费 = 已收合计（与 dashboard actualIncome 口径一致，
 * 不含退费单与未挂账退款）；已收 / 未收筛选走 fetchBills 的 status 参数；
 * 收费单明细行 + 折价扣减只读展示，点击行进半屏详情（fetchBillDetail）。
 * 小程序不实现任何账务写操作（无「标记已收」等按钮，收款在电脑端办理）。
 */
import { fetchBillDetail, fetchBills } from '../../api/bills';
import {
  createListQuery,
  ListQueryState,
  rejectQuery,
  resolveQuery,
  startQuery
} from '../../utils/list-query';
import {
  addMonths,
  billTagClass,
  countBillsByStatus,
  currentMonth,
  formatYuan,
  monthLabel,
  sumPaidAmount
} from '../../utils/month-view';
import { Bill, BillDetail } from '../../types/index';

/** 列表分页沿用接口默认 20，汇总流按 100 分页拉齐整月已收口径 */
const LIST_PAGE_SIZE = 20;
const SUMMARY_PAGE_SIZE = 100;
/** 汇总流翻页合并安全上限，避免异常 total 导致死循环 */
const MAX_SUMMARY_PAGES = 12;

export type BillFilter = 'ALL' | 'PAID' | 'UNPAID';

interface BillRowView {
  id: number;
  studentName: string;
  totalYuan: string;
  statusLabel: string;
  statusClass: string;
  paidDate: string;
  itemSummary: string;
  deductionYuan: string;
}

interface BillsSummaryView {
  paidYuan: string;
  paidCount: number;
  unpaidCount: number;
}

interface DetailItemRow {
  subjectName: string;
  sourceMonth: string;
  itemTypeLabel: string;
  summary: string;
  subtotalYuan: string;
}

interface DetailDeductionRow {
  date: string;
  subjectName: string;
  shortMinutes: number;
  amountYuan: string;
}

interface BillDetailView {
  studentName: string;
  month: string;
  statusLabel: string;
  statusClass: string;
  paidDate: string;
  remark: string;
  totalYuan: string;
  deductionYuan: string;
  items: DetailItemRow[];
  deductions: DetailDeductionRow[];
}

function statusOfFilter(filter: BillFilter): 'PAID' | 'UNPAID' | undefined {
  return filter === 'ALL' ? undefined : filter;
}

Page({
  data: {
    month: '',
    monthLabel: '',
    filter: 'ALL' as BillFilter,
    summary: { paidYuan: '0', paidCount: 0, unpaidCount: 0 } as BillsSummaryView,
    bills: [] as BillRowView[],
    listLoading: false,
    listError: false,
    listHasMore: false,
    detail: null as BillDetailView | null,
    detailLoading: false
  },

  // ---- 非渲染态：两条独立查询流（汇总=整月已收口径；列表=当前筛选） ----
  summaryState: createListQuery<Bill>('', SUMMARY_PAGE_SIZE),
  listState: createListQuery<Bill>('', LIST_PAGE_SIZE),
  detailRequestId: 0,
  inited: false,

  onLoad() {
    const month = currentMonth();
    this.summaryState = createListQuery<Bill>('', SUMMARY_PAGE_SIZE);
    this.listState = createListQuery<Bill>('', LIST_PAGE_SIZE);
    this.setData({ month, monthLabel: monthLabel(month) });
  },

  onShow() {
    if (this.inited) {
      return;
    }
    this.inited = true;
    this.loadSummary();
    this.loadList();
  },

  // ---------- 月份切换（收费页独立月份状态） ----------

  onPrevMonth() {
    this.changeMonth(addMonths(this.data.month, -1));
  },

  onNextMonth() {
    this.changeMonth(addMonths(this.data.month, 1));
  },

  onMonthChange(event: WechatMiniprogram.PickerChange) {
    const value = event.detail.value;
    if (typeof value === 'string' && value !== this.data.month) {
      this.changeMonth(value);
    }
  },

  changeMonth(month: string) {
    this.summaryState = createListQuery<Bill>('', SUMMARY_PAGE_SIZE);
    this.listState = createListQuery<Bill>('', LIST_PAGE_SIZE);
    this.setData({ month, monthLabel: monthLabel(month), detail: null });
    this.loadSummary();
    this.loadList();
  },

  // ---------- 已收 / 未收筛选（服务端 status 参数） ----------

  onFilterChange(event: WechatMiniprogram.TouchEvent) {
    const filter = event.currentTarget.dataset.filter as BillFilter;
    if ((filter !== 'ALL' && filter !== 'PAID' && filter !== 'UNPAID') || filter === this.data.filter) {
      return;
    }
    this.setData({ filter });
    this.loadList();
  },

  onLoadMore() {
    if (!this.data.listHasMore || this.data.listLoading) {
      return;
    }
    const started = startQuery(this.listState, { append: true });
    this.listState = started.state;
    this.setData({ listLoading: true });
    this.fetchListPage(started.seq, started.page);
  },

  // ---------- 汇总：整月已收合计（分页拉齐，含分页重置 / 防竞态） ----------

  loadSummary() {
    const month = this.data.month;
    const started = startQuery(this.summaryState, { condition: month });
    this.summaryState = started.state;
    this.fetchSummaryPage(started.seq, started.page, month);
  },

  fetchSummaryPage(seq: number, page: number, month: string) {
    fetchBills(month, undefined, page, SUMMARY_PAGE_SIZE)
      .then((result) => {
        const state = resolveQuery(this.summaryState, seq, { list: result.list, total: result.total });
        this.summaryState = state;
        if (seq !== state.seq || month !== this.data.month) {
          return; // 过期响应 / 月份已切换：丢弃
        }
        if (state.hasMore && state.page < MAX_SUMMARY_PAGES) {
          const next = startQuery(state, { append: true });
          this.summaryState = next.state;
          this.fetchSummaryPage(next.seq, next.page, month);
          return;
        }
        const counts = countBillsByStatus(this.summaryState.items);
        this.setData({
          summary: {
            paidYuan: formatYuan(sumPaidAmount(this.summaryState.items)),
            paidCount: counts.paidCount,
            unpaidCount: counts.unpaidCount
          }
        });
      })
      .catch(() => {
        const state = rejectQuery(this.summaryState, seq);
        this.summaryState = state;
        if (seq !== state.seq || month !== this.data.month) {
          return;
        }
        this.setData({ summary: { paidYuan: '0', paidCount: 0, unpaidCount: 0 } });
      });
  },

  // ---------- 列表：当前筛选下的收费单（分页 + 防竞态） ----------

  listCondition(): string {
    return `${this.data.month}|${this.data.filter}`;
  },

  loadList() {
    const started = startQuery(this.listState, { condition: this.listCondition() });
    this.listState = started.state;
    this.setData({ listLoading: true, listError: false });
    this.fetchListPage(started.seq, started.page);
  },

  fetchListPage(seq: number, page: number) {
    const month = this.data.month;
    const status = statusOfFilter(this.data.filter);
    fetchBills(month, status, page, LIST_PAGE_SIZE)
      .then((result) => {
        const state = resolveQuery(this.listState, seq, { list: result.list, total: result.total });
        this.listState = state;
        if (seq !== state.seq || month !== this.data.month) {
          return; // 过期响应：已被更新的请求取代
        }
        this.applyList();
      })
      .catch(() => {
        const state = rejectQuery(this.listState, seq);
        this.listState = state;
        if (seq !== state.seq || month !== this.data.month) {
          return;
        }
        this.setData({ bills: [], listLoading: false, listError: true, listHasMore: false });
      });
  },

  applyList() {
    const bills: BillRowView[] = this.listState.items.map((bill) => ({
      id: bill.id,
      studentName: bill.studentName,
      totalYuan: formatYuan(bill.totalAmount),
      statusLabel: bill.statusLabel,
      statusClass: billTagClass(bill.status),
      paidDate: bill.paidDate ?? '',
      itemSummary: bill.items
        .map((item) => `${item.lessonCount} 节 × ¥${formatYuan(item.unitPrice)}`)
        .join('，'),
      deductionYuan: bill.deductionTotal > 0 ? formatYuan(bill.deductionTotal) : ''
    }));
    this.setData({
      bills,
      listLoading: false,
      listHasMore: this.listState.hasMore
    });
  },

  // ---------- 详情半屏面板（fetchBillDetail，只读） ----------

  onOpenDetail(event: WechatMiniprogram.TouchEvent) {
    const id = Number(event.currentTarget.dataset.id);
    if (!id) {
      return;
    }
    const requestId = this.detailRequestId + 1;
    this.detailRequestId = requestId;
    this.setData({ detailLoading: true });
    fetchBillDetail(id)
      .then((detail: BillDetail) => {
        if (requestId !== this.detailRequestId) {
          return; // 竞态：仅展示最后一次点击的详情
        }
        this.setData({
          detailLoading: false,
          detail: {
            studentName: detail.studentName,
            month: detail.month,
            statusLabel: detail.statusLabel,
            statusClass: billTagClass(detail.status),
            paidDate: detail.paidDate ?? '',
            remark: detail.remark ?? '',
            // 契约 §1.6：totalAmount = Σitems.subtotal − deductionTotal（分）
            totalYuan: formatYuan(detail.totalAmount),
            deductionYuan: detail.deductionTotal > 0 ? formatYuan(detail.deductionTotal) : '',
            items: detail.items.map((item) => ({
              subjectName: item.subjectName,
              sourceMonth: item.sourceMonth,
              itemTypeLabel: item.itemTypeLabel,
              summary: `${item.lessonCount} 节 × ¥${formatYuan(item.unitPrice)}`,
              subtotalYuan: formatYuan(item.subtotal)
            })),
            deductions: detail.deductions.map((deduction) => ({
              date: deduction.sourceLessonDate ?? '',
              subjectName: deduction.subjectName,
              shortMinutes: deduction.shortMinutes,
              amountYuan: formatYuan(deduction.deductionAmount)
            }))
          }
        });
      })
      .catch(() => {
        if (requestId !== this.detailRequestId) {
          return;
        }
        this.setData({ detailLoading: false });
      });
  },

  onCloseDetail() {
    this.setData({ detail: null });
  },

  noop() {
    // 阻止冒泡占位：详情面板内部点击不关闭面板
  }
});
