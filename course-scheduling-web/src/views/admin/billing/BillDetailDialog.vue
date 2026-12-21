<script setup lang="ts">
import { ref, watch } from 'vue'
import { getBill } from '@/api/billing'
import StatusTag from '@/components/StatusTag.vue'
import OperationTimeline from '@/components/OperationTimeline.vue'
import type { BillDetailVO } from '@/types/billing'
import { monthLabel } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import BillDetailBlock from './BillDetailBlock.vue'

/**
 * 收费单详情弹窗（frontend-design §4.8.1）：打开时按 billId 拉取详情，
 * 展示基本信息 + 明细/少上扣减/合计（复用 BillDetailBlock）+ 操作记录时间线。
 */
const visible = defineModel<boolean>({ default: false })

const props = defineProps<{
  billId: number | null
}>()

const detail = ref<BillDetailVO | null>(null)
const loading = ref(false)

async function load(id: number): Promise<void> {
  loading.value = true
  try {
    detail.value = await getBill(id)
  } catch {
    // 错误提示由请求层统一弹出；保留上次内容
  } finally {
    loading.value = false
  }
}

watch(
  [visible, () => props.billId],
  ([show, id]) => {
    if (show && id !== null) {
      void load(id)
    } else if (!show) {
      detail.value = null
    }
  },
  { immediate: true },
)
</script>

<template>
  <el-dialog v-model="visible" title="收费单详情" width="600px" append-to-body v-loading="loading">
    <template v-if="detail">
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="月份">{{ monthLabel(detail.month) }}</el-descriptions-item>
        <el-descriptions-item label="学生">{{ detail.studentName }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <StatusTag kind="bill" :code="detail.status" :label="detail.statusLabel" />
        </el-descriptions-item>
        <el-descriptions-item label="收款日期">{{ detail.paidDate || '—' }}</el-descriptions-item>
        <el-descriptions-item label="金额">
          <span class="cell-strong num">{{ formatYuan(detail.totalAmount) }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="备注">{{ detail.remark || '—' }}</el-descriptions-item>
      </el-descriptions>

      <div class="drawer-sec">
        <div class="drawer-sec-title">收费明细</div>
        <BillDetailBlock :bill="detail" />
      </div>

      <div class="drawer-sec">
        <div class="drawer-sec-title">操作记录</div>
        <OperationTimeline :logs="detail.operationLogs ?? []" />
      </div>
    </template>
    <div v-else-if="!loading" class="empty-line">暂无数据</div>
  </el-dialog>
</template>
