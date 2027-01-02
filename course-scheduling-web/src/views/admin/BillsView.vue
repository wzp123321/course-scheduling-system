<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Download } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getBill, markBillPaid, listBills, revokeBillPaid } from '@/api/billing'
import { ApiError, toFieldErrorMap } from '@/api/error'
import { cleanParams } from '@/api/request'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import StatusTag from '@/components/StatusTag.vue'
import StudentSelect from '@/components/StudentSelect.vue'
import { usePagination } from '@/composables/usePagination'
import { useEnumsStore } from '@/stores/enums'
import { useAgentContextStore } from '@/stores/agentContext'
import type { BillListItemVO } from '@/types/billing'
import type { OpConfirmPayload } from '@/types/common'
import { currentMonth, formatDate, monthLabel, todayStr } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import { monthQuery, positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent'
import { billSummaryText } from '@/utils/billingText'
import { exportBills } from './exports/adminExport'
import BillDetailBlock from '@/components/billing/BillDetailBlock.vue'
import BillDetailDialog from '@/components/billing/BillDetailDialog.vue'

/**
 * 收费单（frontend-design §4.8.1 / 任务 7.1）：月份 / 学生 / 状态筛选 + 分页列表 + 展开明细 +
 * 标记已收（收款日期）/ 撤销收款（备注必填）/ 详情（含操作记录）。
 * 按 §8-Q5 不渲染应收 / 已收 / 未收汇总卡（契约无汇总接口，按当前页计算会失真）。
 */
const enums = useEnumsStore()
const route = useRoute()
const router = useRouter()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-bills'

const query = reactive({
  month: currentMonth() as string,
  studentId: null as number | null,
  status: '',
})
const statusOptions = computed(() => enums.options('billStatus'))

const { page, size, total, list, loading, search, reload, onSizeChange, onPageChange } =
  usePagination<BillListItemVO>((p) =>
    listBills({
      ...cleanParams({
        month: query.month || undefined,
        studentId: query.studentId ?? undefined,
        status: query.status || undefined,
      }),
      page: p.page,
      size: p.size,
    }),
  )

const onMonthChange = (): void => {
  void search()
};

const onStudentChange = (): void => {
  void search()
};

const exporting = ref(false)
const onExport = async (): Promise<void> => {
  exporting.value = true
  try {
    const count = await exportBills(query)
    ElMessage.success(`已导出 ${count} 条收费单`)
  } catch {
    // 错误提示由请求层统一弹出
  } finally {
    exporting.value = false
  }
};

const resetFilters = (): void => {
  query.month = currentMonth()
  query.studentId = null
  query.status = ''
  void search()
};

onMounted(() => {
  void enums.ensureLoaded()
  void search()
})

/* ------------------------------ 弹窗状态 ------------------------------ */

const paidState = reactive<{ visible: boolean; bill: BillListItemVO | null; loading: boolean }>({
  visible: false,
  bill: null,
  loading: false,
})
const revokeState = reactive<{ visible: boolean; bill: BillListItemVO | null; loading: boolean }>({
  visible: false,
  bill: null,
  loading: false,
})
const detailState = reactive<{ visible: boolean; billId: number | null }>({
  visible: false,
  billId: null,
})

const paidDate = ref(todayStr())
const paidDateError = ref('')

/** 收款日期不得晚于今天（东八区，契约 §9.3） */
const disableFutureDate = (date: Date): boolean => {
  return formatDate(date) > todayStr()
};

const openPaid = (row: BillListItemVO): void => {
  paidState.bill = row
  paidDate.value = todayStr()
  paidDateError.value = ''
  paidState.visible = true
};

const openRevoke = (row: BillListItemVO): void => {
  revokeState.bill = row
  revokeState.visible = true
};

const openDetail = (row: BillListItemVO): void => {
  detailState.billId = row.id
  detailState.visible = true
};

const paidHint = (bill: BillListItemVO | null): string => {
  if (!bill) return ''
  return `${bill.studentName} · ${monthLabel(bill.month)} 收费单 · ${formatYuan(bill.totalAmount)}；确认后记录收款日期，收费单置为已收。`
};

const revokeHint = (bill: BillListItemVO | null): string => {
  if (!bill) return ''
  return `${bill.studentName} · ${monthLabel(bill.month)} 收费单，原收款日期 ${bill.paidDate ?? '—'}；撤销后改回未收并清空收款日期，操作留痕。`
};

const onPaidConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const bill = paidState.bill
  if (!bill || paidState.loading) return
  if (!paidDate.value) {
    ElMessage.warning('请选择收款日期')
    return
  }
  paidState.loading = true
  paidDateError.value = ''
  try {
    await markBillPaid(bill.id, {
      paidDate: paidDate.value,
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
    })
    ElMessage.success(`已标记已收：${bill.studentName} ${formatYuan(bill.totalAmount)}`)
    paidState.visible = false
    void reload()
  } catch (err) {
    const map = toFieldErrorMap(err)
    if (map?.paidDate) paidDateError.value = map.paidDate
    // 42205（状态已变更）由请求层提示后刷新列表，避免展示过期状态
    if (err instanceof ApiError && err.code === 42205) {
      paidState.visible = false
      void reload()
    }
  } finally {
    paidState.loading = false
  }
};

const onRevokeConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const bill = revokeState.bill
  if (!bill || revokeState.loading) return
  revokeState.loading = true
  try {
    await revokeBillPaid(bill.id, { remark: payload.remark, attachmentIds: payload.attachmentIds })
    ElMessage.success('已撤销收款，改回未收')
    revokeState.visible = false
    void reload()
  } catch (err) {
    if (err instanceof ApiError && err.code === 42205) {
      revokeState.visible = false
      void reload()
    }
  } finally {
    revokeState.loading = false
  }
};

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
watch(
  [
    () => query.month,
    () => query.studentId,
    () => detailState.visible,
    () => detailState.billId,
    () => paidState.visible,
    () => paidState.bill?.id,
    () => revokeState.visible,
    () => revokeState.bill?.id,
  ],
  () => {
    let billId: number | null = null
    if (detailState.visible) billId = detailState.billId
    else if (paidState.visible) billId = paidState.bill?.id ?? null
    else if (revokeState.visible) billId = revokeState.bill?.id ?? null
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'admin-bills',
      month: monthQuery(query.month) ?? undefined,
      studentId: query.studentId ?? undefined,
      billId: billId ?? undefined,
    })
  },
  { immediate: true },
)
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
const GUIDE_INVALID = '引导已失效，请在原页面重新办理'
let guideFullPath = ''
let guideRunning = false

const clearGuideQuery = async (): Promise<void> => {
  if (route.query.intent === undefined) return
  const rest = stripGuideQuery(route.query as Record<string, unknown>, [
    'intent',
    'billId',
    'studentId',
    'month',
  ])
  await router.replace({ path: route.path, query: rest })
};

const applyBillFilters = async (studentId: number | null, month: string | null): Promise<void> => {
  if (studentId !== null) query.studentId = studentId
  if (month !== null) query.month = month
  if (studentId !== null || month !== null) await search()
};

const loadBillForGuide = async (id: number): Promise<BillListItemVO | null> => {
  try {
    return await getBill(id)
  } catch {
    ElMessage.warning(GUIDE_INVALID)
    return null
  }
};

const handleGuideIntent = async (): Promise<void> => {
  const intent = singleQueryValue(route.query.intent)
  if (!intent) {
    guideFullPath = ''
    return
  }
  if (intent !== 'list' && intent !== 'mark-paid' && intent !== 'revoke-paid') return
  const key = route.fullPath
  if (guideRunning || key === guideFullPath) return
  guideFullPath = key
  guideRunning = true
  try {
    const rawBill = singleQueryValue(route.query.billId)
    const rawStudent = singleQueryValue(route.query.studentId)
    const rawMonth = singleQueryValue(route.query.month)
    const billId = rawBill === null ? null : positiveIdQuery(rawBill)
    const studentId = rawStudent === null ? null : positiveIdQuery(rawStudent)
    const month = rawMonth === null ? null : monthQuery(rawMonth)
    if (
      (rawBill !== null && billId === null) ||
      (rawStudent !== null && studentId === null) ||
      (rawMonth !== null && month === null)
    ) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    if (intent === 'list') {
      await applyBillFilters(studentId, month)
      if (billId !== null) {
        const detail = await loadBillForGuide(billId)
        if (!detail) return
        detailState.billId = detail.id
        detailState.visible = true
      }
      return
    }
    if (billId === null) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    const detail = await loadBillForGuide(billId)
    if (!detail) return
    if (intent === 'mark-paid') {
      if (detail.status !== 'UNPAID') {
        ElMessage.warning(GUIDE_INVALID)
        return
      }
      openPaid(detail)
      return
    }
    if (detail.status !== 'PAID') {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    openRevoke(detail)
  } finally {
    guideRunning = false
    await clearGuideQuery()
  }
};

watch(
  () => route.query,
  () => {
    void handleGuideIntent()
  },
  { immediate: true },
)
</script>

<template>
  <div class="panel panel-fill">
    <div class="filters bill-filters">
      <el-date-picker
        v-model="query.month"
        type="month"
        value-format="YYYY-MM"
        placeholder="全部月份"
        clearable
        style="width: 150px"
        @change="onMonthChange"
      />
      <StudentSelect v-model="query.studentId" class="bill-student" @change="onStudentChange" />
      <el-radio-group v-model="query.status" @change="search">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button v-for="opt in statusOptions" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
      <el-button @click="resetFilters">重置</el-button>
      <el-button :icon="Download" :loading="exporting" @click="onExport">导出</el-button>
    </div>

    <div class="table-scroll">
      <el-table :data="list" v-loading="loading" row-key="id" empty-text="暂无收费单" height="100%">
      <el-table-column type="expand">
        <template #default="{ row }">
          <div class="expand">
            <BillDetailBlock :bill="row" />
          </div>
        </template>
      </el-table-column>
      <el-table-column type="index" label="序号" width="60" align="center" />
      <el-table-column label="账单号" width="90">
        <template #default="{ row }"><span class="num muted">#{{ row.id }}</span></template>
      </el-table-column>
      <el-table-column label="月份" width="100">
        <template #default="{ row }">{{ monthLabel(row.month) }}</template>
      </el-table-column>
      <el-table-column label="学生" width="92">
        <template #default="{ row }"><span class="cell-strong">{{ row.studentName }}</span></template>
      </el-table-column>
      <el-table-column label="学科明细" min-width="230">
        <template #default="{ row }"><span>{{ billSummaryText(row) }}</span></template>
      </el-table-column>
      <el-table-column label="金额" width="110" align="right">
        <template #default="{ row }"><span class="cell-strong num">{{ formatYuan(row.totalAmount) }}</span></template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <StatusTag kind="bill" :code="row.status" :label="row.statusLabel" />
        </template>
      </el-table-column>
      <el-table-column label="收款日期" width="110">
        <template #default="{ row }"><span class="num muted">{{ row.paidDate || '—' }}</span></template>
      </el-table-column>
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <div class="op-links">
            <el-button v-if="row.status === 'UNPAID'" link type="primary" class="link-btn" @click="openPaid(row)">
              标记已收
            </el-button>
            <el-button v-else-if="row.status === 'PAID'" link type="primary" class="link-btn" @click="openRevoke(row)">
              撤销收款
            </el-button>
            <span v-else class="muted">—</span>
            <span class="op-divider">|</span>
            <el-button link type="primary" class="link-btn" @click="openDetail(row)">详情</el-button>
          </div>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <div class="panel-foot">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :page-sizes="[10, 20, 50]"
        v-model:current-page="page"
        v-model:page-size="size"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>

  <!-- 标记已收：收款日期必填 + 备注 + 图片（≤3） -->
  <OpConfirmDialog
    v-model="paidState.visible"
    title="标记已收"
    ok-text="确认已收"
    :hint="paidHint(paidState.bill)"
    :loading="paidState.loading"
    @confirm="onPaidConfirm"
  >
    <el-form-item label="收款日期（必填）" required>
      <el-date-picker
        v-model="paidDate"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="收款日期"
        :disabled-date="disableFutureDate"
        :disabled="paidState.loading"
        style="width: 100%"
      />
      <div v-if="paidDateError" class="field-error">{{ paidDateError }}</div>
    </el-form-item>
  </OpConfirmDialog>

  <!-- 撤销收款：备注必填 + 图片（≤3） -->
  <OpConfirmDialog
    v-model="revokeState.visible"
    title="撤销收款"
    ok-text="确认撤销"
    danger
    :hint="revokeHint(revokeState.bill)"
    :require-remark="true"
    :loading="revokeState.loading"
    @confirm="onRevokeConfirm"
  />

  <!-- 收费单详情 + 操作记录 -->
  <BillDetailDialog v-model="detailState.visible" :bill-id="detailState.billId" />
</template>

<style scoped>
.bill-filters {
  padding: 10px 16px;
  border-bottom: 1px solid var(--el-border-color-light);
  flex-shrink: 0;
}
.bill-student {
  width: 180px;
}
.field-tip {
  font-size: 12px;
  line-height: 1.6;
}
.field-error {
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 1.6;
}
</style>
