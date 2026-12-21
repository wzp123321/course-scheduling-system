<script setup lang="ts">
import { ref, watch } from 'vue'
import { getRefund } from '@/api/billing'
import StatusTag from '@/components/StatusTag.vue'
import OperationTimeline from '@/components/OperationTimeline.vue'
import type { RefundDetailVO } from '@/types/billing'
import { monthLabel } from '@/utils/date'
import { formatYuan } from '@/utils/money'

/**
 * 退费单详情弹窗（frontend-design §4.8.2）：打开时按 refundId 拉取详情，
 * 展示基本信息 + 退费明细（学科 / 退课节数 / 单价快照 / 小计）+ 操作记录时间线。
 */
const visible = defineModel<boolean>({ default: false })

const props = defineProps<{
  refundId: number | null
}>()

const detail = ref<RefundDetailVO | null>(null)
const loading = ref(false)

async function load(id: number): Promise<void> {
  loading.value = true
  try {
    detail.value = await getRefund(id)
  } catch {
    // 错误提示由请求层统一弹出；保留上次内容
  } finally {
    loading.value = false
  }
}

watch(
  [visible, () => props.refundId],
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
  <el-dialog v-model="visible" title="退费单详情" width="560px" append-to-body v-loading="loading">
    <template v-if="detail">
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="学生">{{ detail.studentName }}</el-descriptions-item>
        <el-descriptions-item label="原收费单">{{ monthLabel(detail.billMonth) }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <StatusTag kind="refund" :code="detail.status" :label="detail.statusLabel" />
        </el-descriptions-item>
        <el-descriptions-item label="退费日期">{{ detail.refundDate || '—' }}</el-descriptions-item>
        <el-descriptions-item label="金额">
          <span class="danger-text num">{{ formatYuan(detail.totalAmount) }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="备注">{{ detail.remark || '—' }}</el-descriptions-item>
      </el-descriptions>

      <div class="drawer-sec">
        <div class="drawer-sec-title">退费明细</div>
        <div v-if="detail.items?.length" class="refund-items">
          <div v-for="item in detail.items" :key="item.id" class="exp-row">
            <span>{{ item.subjectName }} · {{ item.lessonCount }} 节 × {{ formatYuan(item.unitPrice) }}（单价快照）</span>
            <span class="num">{{ formatYuan(item.subtotal) }}</span>
          </div>
          <div class="exp-row total">
            <span>合计</span>
            <span class="num">{{ formatYuan(detail.totalAmount) }}</span>
          </div>
        </div>
        <div v-else class="empty-line">暂无明细</div>
      </div>

      <div class="drawer-sec">
        <div class="drawer-sec-title">操作记录</div>
        <OperationTimeline :logs="detail.operationLogs ?? []" />
      </div>
    </template>
    <div v-else-if="!loading" class="empty-line">暂无数据</div>
  </el-dialog>
</template>
