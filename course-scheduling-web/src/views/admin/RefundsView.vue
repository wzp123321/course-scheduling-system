<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listRefundPendings, listRefunds, markRefundRefunded, transferRefundPending } from '@/api/billing'
import { ApiError, toFieldErrorMap } from '@/api/error'
import { cleanParams } from '@/api/request'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import StatusTag from '@/components/StatusTag.vue'
import StudentSelect from '@/components/StudentSelect.vue'
import { usePagination } from '@/composables/usePagination'
import { useEnumsStore } from '@/stores/enums'
import type { RefundListItemVO, RefundPendingVO } from '@/types/billing'
import type { OpConfirmPayload } from '@/types/common'
import { formatDate, monthLabel, todayStr } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'
import RefundDetailDialog from './billing/RefundDetailDialog.vue'

/**
 * 退费单 + 未挂账退款（frontend-design §4.8.2 / 任务 7.1）：
 * 上半「未挂账退款」面板（状态 / 学生筛选 + 已转账），下半「退费单」面板（筛选 + 标记已退 + 详情）。
 * 两区块各自维护分页与弹窗状态，互不干扰；操作成功后仅刷新所属区块。
 */
const enums = useEnumsStore()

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

const transferState = reactive<{ visible: boolean; row: RefundPendingVO | null; loading: boolean }>({
  visible: false,
  row: null,
  loading: false,
})

function resetPendingFilters(): void {
  pendingQuery.status = ''
  pendingQuery.studentId = null
  void pendingSearch()
}

function openTransfer(row: RefundPendingVO): void {
  transferState.row = row
  transferState.visible = true
}

function transferHint(row: RefundPendingVO | null): string {
  if (!row) return ''
  return `${row.studentName} · ${row.subjectName} · 来源 ${monthLabel(row.sourceMonth)} 部分上课少上折价 ${formatYuan(row.amount)}；请确认已线下转账给家长，标记后本笔从待办清除。`
}

async function onTransferConfirm(payload: OpConfirmPayload): Promise<void> {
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
}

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
function disableFutureDate(date: Date): boolean {
  return formatDate(date) > todayStr()
}

function resetRefundFilters(): void {
  refundQuery.status = ''
  refundQuery.studentId = null
  void refundSearch()
}

function openRefunded(row: RefundListItemVO): void {
  refundedState.row = row
  refundDate.value = todayStr()
  refundDateError.value = ''
  refundedState.visible = true
}

function openDetail(row: RefundListItemVO): void {
  detailState.refundId = row.id
  detailState.visible = true
}

function refundedHint(row: RefundListItemVO | null): string {
  if (!row) return ''
  return `${row.studentName} · 退费单 ${formatYuan(row.totalAmount)}（原 ${monthLabel(row.billMonth)} 收费单）；请确认已线下转账给家长，标记后不可撤销。`
}

function refundDetailText(row: RefundListItemVO): string {
  return (
    (row.items ?? [])
      .map((item) => `${item.subjectName} ${item.lessonCount} 节 × ${formatYuan(item.unitPrice)}`)
      .join('，') || '—'
  )
}

async function onRefundedConfirm(payload: OpConfirmPayload): Promise<void> {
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
}

onMounted(() => {
  void enums.ensureLoaded()
  void pendingSearch()
  void refundSearch()
})
</script>

<template>
  <!-- 面板 A：未挂账退款 -->
  <div class="panel">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">未挂账退款</span>
        <span class="panel-sub">少上课次因次月停课 / 退课无收费单可挂的折价；线下转账给家长后点「已转账」</span>
      </div>
    </div>

    <div class="filters panel-filters">
      <el-radio-group v-model="pendingQuery.status" size="small" @change="pendingSearch">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button v-for="opt in pendingStatusOptions" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
      <StudentSelect v-model="pendingQuery.studentId" class="panel-student" @change="pendingSearch" />
      <el-button @click="resetPendingFilters">重置</el-button>
    </div>

    <el-table :data="pendingList" v-loading="pendingLoading" row-key="id" empty-text="暂无未挂账退款">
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

    <div class="panel-foot">
      <el-pagination
        background
        size="small"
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
  <div class="panel">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">退费单</span>
        <span class="panel-sub">退课整退结算生成：各科未上节数 × 原收费单单价快照；线下转账后标记已退</span>
      </div>
    </div>

    <div class="filters panel-filters">
      <el-radio-group v-model="refundQuery.status" size="small" @change="refundSearch">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button v-for="opt in refundStatusOptions" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio-button>
      </el-radio-group>
      <StudentSelect v-model="refundQuery.studentId" class="panel-student" @change="refundSearch" />
      <el-button @click="resetRefundFilters">重置</el-button>
    </div>

    <el-table :data="refundList" v-loading="refundLoading" row-key="id" empty-text="暂无退费单">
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

    <div class="panel-foot">
      <el-pagination
        background
        size="small"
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
      <div class="field-tip muted">到账日期不得晚于今天</div>
      <div v-if="refundDateError" class="field-error">{{ refundDateError }}</div>
    </el-form-item>
  </OpConfirmDialog>

  <!-- 退费单详情 + 操作记录 -->
  <RefundDetailDialog v-model="detailState.visible" :refund-id="detailState.refundId" />
</template>

<style scoped>
.panel-filters {
  padding: 10px 16px;
  border-bottom: 1px solid #f0f1f3;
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
  color: #d03050;
  font-size: 12px;
  line-height: 1.6;
}
</style>
