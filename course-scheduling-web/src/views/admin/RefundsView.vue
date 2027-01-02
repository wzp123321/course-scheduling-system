<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import type { CSSProperties } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Download } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getRefund, listRefundPendings, listRefunds, markRefundRefunded, transferRefundPending } from '@/api/billing'
import { ApiError, toFieldErrorMap } from '@/api/error'
import { cleanParams } from '@/api/request'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import StatusTag from '@/components/StatusTag.vue'
import StudentSelect from '@/components/StudentSelect.vue'
import { usePagination } from '@/composables/usePagination'
import { useEnumsStore } from '@/stores/enums'
import { useAgentContextStore } from '@/stores/agentContext'
import type { RefundListItemVO, RefundPendingVO } from '@/types/billing'
import type { OpConfirmPayload } from '@/types/common'
import { formatDate, monthLabel, todayStr } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'
import { positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent'
import { exportRefundPendings, exportRefunds } from './exports/adminExport'
import RefundDetailDialog from './billing/RefundDetailDialog.vue'

/**
 * 退费单 + 未挂账退款（frontend-design §4.8.2 / 任务 7.1）：
 * 上半「未挂账退款」面板（状态 / 学生筛选 + 已转账），下半「退费单」面板（筛选 + 标记已退 + 详情）。
 * 两区块各自维护分页与弹窗状态，互不干扰；操作成功后仅刷新所属区块。
 */
const enums = useEnumsStore()
const route = useRoute()
const router = useRouter()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-refunds'

/* ------------------------------ 面板 A：未挂账退款 ------------------------------ */

const pendingQuery = reactive({
  status: '',
  studentId: null as number | null,
})
const pendingStatusOptions = computed(() => enums.options('refundPendingStatus'))

const {
  page: pendingPage,
  size: pendingSize,
  total: pendingTotal,
  list: pendingList,
  loading: pendingLoading,
  search: pendingSearch,
  reload: pendingReload,
  onSizeChange: onPendingSizeChange,
  onPageChange: onPendingPageChange,
} = usePagination<RefundPendingVO>((p) =>
  listRefundPendings({
    ...cleanParams({
      status: pendingQuery.status || undefined,
      studentId: pendingQuery.studentId ?? undefined,
    }),
    page: p.page,
    size: p.size,
  }),
)

const exporting = ref(false)
const onExportPending = async (): Promise<void> => {
  exporting.value = true
  try {
    const count = await exportRefundPendings(pendingQuery)
    ElMessage.success(`已导出 ${count} 条未挂账退款`)
  } catch {
    // 错误提示由请求层统一弹出
  } finally {
    exporting.value = false
  }
};

const onExportRefunds = async (): Promise<void> => {
  exporting.value = true
  try {
    const count = await exportRefunds(refundQuery)
    ElMessage.success(`已导出 ${count} 条退费单`)
  } catch {
    // 错误提示由请求层统一弹出
  } finally {
    exporting.value = false
  }
};

const transferState = reactive<{ visible: boolean; row: RefundPendingVO | null; loading: boolean }>({
  visible: false,
  row: null,
  loading: false,
})

const resetPendingFilters = (): void => {
  pendingQuery.status = ''
  pendingQuery.studentId = null
  void pendingSearch()
};

const openTransfer = (row: RefundPendingVO): void => {
  transferState.row = row
  transferState.visible = true
};

const transferHint = (row: RefundPendingVO | null): string => {
  if (!row) return ''
  return `${row.studentName} · ${row.subjectName} · ${monthLabel(row.sourceMonth)} 折价 ${formatYuan(row.amount)}`
};

const onTransferConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const row = transferState.row
  if (!row || transferState.loading) return
  transferState.loading = true
  try {
    await transferRefundPending(row.id, { remark: payload.remark, attachmentIds: payload.attachmentIds })
    ElMessage.success(`已标记转账：${row.studentName} ${formatYuan(row.amount)}`)
    transferState.visible = false
    void pendingReload()
  } catch (err) {
    if (err instanceof ApiError && err.code === 42205) {
      transferState.visible = false
      void pendingReload()
    }
  } finally {
    transferState.loading = false
  }
};

/* ------------------------------ 面板 B：退费单 ------------------------------ */

const refundQuery = reactive({
  status: '',
  studentId: null as number | null,
})
const refundStatusOptions = computed(() => enums.options('refundStatus'))

const {
  page: refundPage,
  size: refundSize,
  total: refundTotal,
  list: refundList,
  loading: refundLoading,
  search: refundSearch,
  reload: refundReload,
  onSizeChange: onRefundSizeChange,
  onPageChange: onRefundPageChange,
} = usePagination<RefundListItemVO>((p) =>
  listRefunds({
    ...cleanParams({
      status: refundQuery.status || undefined,
      studentId: refundQuery.studentId ?? undefined,
    }),
    page: p.page,
    size: p.size,
  }),
)

const refundedState = reactive<{ visible: boolean; row: RefundListItemVO | null; loading: boolean }>({
  visible: false,
  row: null,
  loading: false,
})
const detailState = reactive<{ visible: boolean; refundId: number | null }>({
  visible: false,
  refundId: null,
})

const refundDate = ref(todayStr())
const refundDateError = ref('')

/** 到账日期不得晚于今天（东八区，契约 §10.3） */
const disableFutureDate = (date: Date): boolean => {
  return formatDate(date) > todayStr()
};

const resetRefundFilters = (): void => {
  refundQuery.status = ''
  refundQuery.studentId = null
  void refundSearch()
};

const openRefunded = (row: RefundListItemVO): void => {
  refundedState.row = row
  refundDate.value = todayStr()
  refundDateError.value = ''
  refundedState.visible = true
};

const openDetail = (row: RefundListItemVO): void => {
  detailState.refundId = row.id
  detailState.visible = true
};

const refundedHint = (row: RefundListItemVO | null): string => {
  if (!row) return ''
  return `${row.studentName} · 退费单 ${formatYuan(row.totalAmount)} · ${monthLabel(row.billMonth)}`
};

const refundDetailText = (row: RefundListItemVO): string => {
  return (
    (row.items ?? [])
      .map((item) => `${item.subjectName} ${item.lessonCount} 节 × ${formatYuan(item.unitPrice)}`)
      .join('，') || '—'
  )
};

const onRefundedConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const row = refundedState.row
  if (!row || refundedState.loading) return
  if (!refundDate.value) {
    ElMessage.warning('请选择到账日期')
    return
  }
  refundedState.loading = true
  refundDateError.value = ''
  try {
    await markRefundRefunded(row.id, {
      refundDate: refundDate.value,
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
    })
    ElMessage.success(`已标记已退：${row.studentName} ${formatYuan(row.totalAmount)}`)
    refundedState.visible = false
    void refundReload()
  } catch (err) {
    const map = toFieldErrorMap(err)
    if (map?.refundDate) refundDateError.value = map.refundDate
    if (err instanceof ApiError && err.code === 42205) {
      refundedState.visible = false
      void refundReload()
    }
  } finally {
    refundedState.loading = false
  }
};

onMounted(() => {
  void enums.ensureLoaded()
  void pendingSearch()
  void refundSearch()
})

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
const guidedPendingId = ref<number | null>(null)

watch(
  [
    () => transferState.visible,
    () => transferState.row?.id,
    () => refundedState.visible,
    () => refundedState.row?.id,
    () => detailState.visible,
    () => detailState.refundId,
  ],
  () => {
    let refundId: number | null = null
    let refundPendingId: number | null = null
    if (transferState.visible) refundPendingId = transferState.row?.id ?? null
    else if (refundedState.visible) refundId = refundedState.row?.id ?? null
    else if (detailState.visible) refundId = detailState.refundId
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'admin-refunds',
      refundId: refundId ?? undefined,
      refundPendingId: refundPendingId ?? undefined,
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
    'refundId',
    'refundPendingId',
    'studentId',
  ])
  await router.replace({ path: route.path, query: rest })
};

const loadRefundForGuide = async (id: number): Promise<RefundListItemVO | null> => {
  try {
    return await getRefund(id)
  } catch {
    ElMessage.warning(GUIDE_INVALID)
    return null
  }
};

/** 未挂账退款无按 ID 详情接口：逐页（size=100）查找并校验状态，绝不取第一页猜一行 */
const findPendingRefund = async (id: number): Promise<RefundPendingVO | null | 'error'> => {
  try {
    let page = 1
    for (;;) {
      const res = await listRefundPendings({ page, size: 100 })
      const list = Array.isArray(res?.list) ? res.list : []
      const found = list.find((row) => row.id === id)
      if (found) return found
      const total = typeof res?.total === 'number' ? res.total : list.length
      if (list.length === 0 || page * 100 >= total) return null
      page += 1
    }
  } catch {
    ElMessage.warning('查询未挂账退款失败，请稍后重试')
    return 'error'
  }
};

const handleGuideIntent = async (): Promise<void> => {
  const intent = singleQueryValue(route.query.intent)
  if (!intent) {
    guideFullPath = ''
    return
  }
  if (intent !== 'list' && intent !== 'mark-refunded' && intent !== 'mark-transferred') return
  const key = route.fullPath
  if (guideRunning || key === guideFullPath) return
  guideFullPath = key
  guideRunning = true
  try {
    const rawRefund = singleQueryValue(route.query.refundId)
    const rawPending = singleQueryValue(route.query.refundPendingId)
    const rawStudent = singleQueryValue(route.query.studentId)
    const refundId = rawRefund === null ? null : positiveIdQuery(rawRefund)
    const refundPendingId = rawPending === null ? null : positiveIdQuery(rawPending)
    const studentId = rawStudent === null ? null : positiveIdQuery(rawStudent)
    if (
      (rawRefund !== null && refundId === null) ||
      (rawPending !== null && refundPendingId === null) ||
      (rawStudent !== null && studentId === null)
    ) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    if (intent === 'list') {
      if (studentId !== null) {
        pendingQuery.studentId = studentId
        refundQuery.studentId = studentId
        await Promise.all([pendingSearch(), refundSearch()])
      }
      if (refundId !== null) {
        const detail = await loadRefundForGuide(refundId)
        if (!detail) return
        detailState.refundId = detail.id
        detailState.visible = true
      } else if (refundPendingId !== null) {
        guidedPendingId.value = pendingList.value.some((row) => row.id === refundPendingId) ? refundPendingId : null
      }
      return
    }
    if (intent === 'mark-refunded') {
      if (refundId === null) {
        ElMessage.warning(GUIDE_INVALID)
        return
      }
      const detail = await loadRefundForGuide(refundId)
      if (!detail) return
      if (detail.status !== 'PENDING_REFUND') {
        ElMessage.warning(GUIDE_INVALID)
        return
      }
      openRefunded(detail)
      return
    }
    // intent === 'mark-transferred'
    if (refundPendingId === null) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    const found = await findPendingRefund(refundPendingId)
    if (found === 'error') return
    if (!found || found.status !== 'PENDING') {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    guidedPendingId.value = found.id
    openTransfer(found)
  } finally {
    guideRunning = false
    await clearGuideQuery()
  }
};

const pendingCellStyle = ({ row }: { row: RefundPendingVO }): CSSProperties =>
  guidedPendingId.value !== null && row.id === guidedPendingId.value
    ? { backgroundColor: 'var(--el-color-warning-light-9)' }
    : {}

const pendingRowClassName = ({ row }: { row: RefundPendingVO }): string => {
  return guidedPendingId.value !== null && row.id === guidedPendingId.value ? 'agent-guided-row' : ''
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
  <!-- 面板 A：未挂账退款 -->
  <div class="panel panel-fill">
    <div class="filters panel-filters">
      <span class="panel-section-title">未挂账退款</span>
      <el-radio-group v-model="pendingQuery.status" @change="pendingSearch">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button v-for="opt in pendingStatusOptions" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
      <StudentSelect v-model="pendingQuery.studentId" class="panel-student" @change="pendingSearch" />
      <el-button @click="resetPendingFilters">重置</el-button>
      <el-button :icon="Download" :loading="exporting" @click="onExportPending">导出</el-button>
    </div>

    <div class="table-scroll">
      <el-table
        :data="pendingList"
        v-loading="pendingLoading"
        row-key="id"
        empty-text="暂无未挂账退款"
        height="100%"
        :row-class-name="pendingRowClassName"
        :cell-style="pendingCellStyle"
      >
      <el-table-column type="index" label="序号" width="60" align="center" />
      <el-table-column label="学生" width="92">
        <template #default="{ row }"><span class="cell-strong">{{ row.studentName }}</span></template>
      </el-table-column>
      <el-table-column label="学科" width="90">
        <template #default="{ row }">{{ row.subjectName }}</template>
      </el-table-column>
      <el-table-column label="来源" min-width="240">
        <template #default="{ row }">
          <div>{{ row.sourceLessonDate || '—' }} · 少上 {{ formatMinutes(row.shortMinutes) }} / 计划 {{ formatMinutes(row.plannedMinutes) }}</div>
          <div class="cell-sub">来源月份 {{ monthLabel(row.sourceMonth) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="金额" width="110" align="right">
        <template #default="{ row }"><span class="num">{{ formatYuan(row.amount) }}</span></template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <StatusTag kind="refundPending" :code="row.status" :label="row.statusLabel" />
        </template>
      </el-table-column>
      <el-table-column label="处理时间" width="160">
        <template #default="{ row }"><span class="num muted">{{ row.processedAt || '—' }}</span></template>
      </el-table-column>
      <el-table-column label="备注" min-width="140">
        <template #default="{ row }">
          <span class="muted cell-ellipsis" :title="row.remark || ''">{{ row.remark || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="96" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === 'PENDING'" link type="primary" class="link-btn" @click="openTransfer(row)">
            已转账
          </el-button>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <div class="panel-foot">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="pendingTotal"
        :page-sizes="[10, 20, 50]"
        v-model:current-page="pendingPage"
        v-model:page-size="pendingSize"
        @current-change="onPendingPageChange"
        @size-change="onPendingSizeChange"
      />
    </div>
  </div>

  <!-- 面板 B：退费单 -->
  <div class="panel panel-fill">
    <div class="filters panel-filters">
      <span class="panel-section-title">退费单</span>
      <el-radio-group v-model="refundQuery.status" @change="refundSearch">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button v-for="opt in refundStatusOptions" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
      <StudentSelect v-model="refundQuery.studentId" class="panel-student" @change="refundSearch" />
      <el-button @click="resetRefundFilters">重置</el-button>
      <el-button :icon="Download" :loading="exporting" @click="onExportRefunds">导出</el-button>
    </div>

    <div class="table-scroll">
      <el-table :data="refundList" v-loading="refundLoading" row-key="id" empty-text="暂无退费单" height="100%">
      <el-table-column type="index" label="序号" width="60" align="center" />
      <el-table-column label="学生" width="92">
        <template #default="{ row }"><span class="cell-strong">{{ row.studentName }}</span></template>
      </el-table-column>
      <el-table-column label="原收费单" width="110">
        <template #default="{ row }">{{ monthLabel(row.billMonth) }}</template>
      </el-table-column>
      <el-table-column label="退费明细" min-width="220">
        <template #default="{ row }"><span>{{ refundDetailText(row) }}</span></template>
      </el-table-column>
      <el-table-column label="金额" width="110" align="right">
        <template #default="{ row }"><span class="danger-text num">{{ formatYuan(row.totalAmount) }}</span></template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <StatusTag kind="refund" :code="row.status" :label="row.statusLabel" />
        </template>
      </el-table-column>
      <el-table-column label="退费日期" width="110">
        <template #default="{ row }"><span class="num muted">{{ row.refundDate || '—' }}</span></template>
      </el-table-column>
      <el-table-column label="备注" min-width="140">
        <template #default="{ row }">
          <span class="muted cell-ellipsis" :title="row.remark || ''">{{ row.remark || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <div class="op-links">
            <el-button v-if="row.status === 'PENDING_REFUND'" link type="primary" class="link-btn" @click="openRefunded(row)">
              标记已退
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
        :total="refundTotal"
        :page-sizes="[10, 20, 50]"
        v-model:current-page="refundPage"
        v-model:page-size="refundSize"
        @current-change="onRefundPageChange"
        @size-change="onRefundSizeChange"
      />
    </div>
  </div>

  <!-- 未挂账退款：备注 + 图片（≤3） -->
  <OpConfirmDialog
    v-model="transferState.visible"
    title="确认已转账"
    ok-text="确认已转账"
    :hint="transferHint(transferState.row)"
    :loading="transferState.loading"
    @confirm="onTransferConfirm"
  />

  <!-- 退费单标记已退：到账日期必填 + 备注 + 图片（≤3） -->
  <OpConfirmDialog
    v-model="refundedState.visible"
    title="标记已退"
    ok-text="确认已退"
    :hint="refundedHint(refundedState.row)"
    :loading="refundedState.loading"
    @confirm="onRefundedConfirm"
  >
    <el-form-item label="到账日期（必填）" required>
      <el-date-picker
        v-model="refundDate"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="到账日期"
        :disabled-date="disableFutureDate"
        :disabled="refundedState.loading"
        style="width: 100%"
      />
      <div v-if="refundDateError" class="field-error">{{ refundDateError }}</div>
    </el-form-item>
  </OpConfirmDialog>

  <!-- 退费单详情 + 操作记录 -->
  <RefundDetailDialog v-model="detailState.visible" :refund-id="detailState.refundId" />
</template>

<style scoped>
.panel-filters {
  padding: 10px 16px;
  border-bottom: 1px solid var(--el-border-color-light);
  flex-shrink: 0;
}
.panel-section-title {
  margin-right: 4px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  font-weight: 600;
  line-height: 1.3;
  white-space: nowrap;
}
.panel-student {
  width: 180px;
}
.cell-ellipsis {
  display: inline-block;
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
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
