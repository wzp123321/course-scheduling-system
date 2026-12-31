<script setup lang="ts">
import { computed } from 'vue'
import { useEnumsStore } from '@/stores/enums'
import type { EnumName } from '@/stores/enums'
import type { StatusKind } from '@/types/common'

/**
 * 状态标签（frontend-design §3.6.3）：code → el-tag type + 文案。
 * 文案优先用后端下发的 `label`（*Label 字段），否则从 enums store 取（不写死枚举字典）；
 * 颜色表属于展示映射，不是业务枚举定义。StatusKind 定义于 types/common.ts。
 */
type TagType = 'primary' | 'success' | 'info' | 'warning' | 'danger'

const props = withDefaults(
  defineProps<{
    code: string
    /** 优先后端 *Label 字段 */
    label?: string
    kind: StatusKind
    /** 仅课次：status=PENDING && pausedPending=true 时按 PAUSED_PENDING 取色/取文案 */
    paused?: boolean
    size?: 'large' | 'default' | 'small'
  }>(),
  {
    label: '',
    paused: false,
    size: 'default',
  },
)

const KIND_ENUM: Record<StatusKind, EnumName> = {
  lesson: 'lessonStatus',
  student: 'studentStatus',
  course: 'courseStatus',
  bill: 'billStatus',
  refund: 'refundStatus',
  refundPending: 'refundPendingStatus',
  deduction: 'deductionState',
  billItemType: 'billItemType',
}

/** kind → code → el-tag type（对齐原型配色；未命中 → info） */
const TAG_TYPES: Record<StatusKind, Record<string, TagType>> = {
  lesson: {
    PENDING: 'primary',
    COMPLETED: 'success',
    PARTIAL: 'warning',
    DEFERRED_PENDING: 'warning',
    PAUSED_PENDING: 'warning',
    DEFERRED_SCHEDULED: 'info',
    RESCHEDULED: 'info',
    LEAVE: 'info',
    CANCELLED: 'info',
  },
  student: {
    ACTIVE: 'success',
    PAUSED: 'warning',
    CLOSED: 'info',
    WITHDRAWN: 'danger',
  },
  course: {
    ACTIVE: 'success',
    PAUSED: 'warning',
    CLOSED: 'info',
    WITHDRAWN: 'danger',
  },
  bill: {
    UNPAID: 'warning',
    PAID: 'success',
    CANCELLED: 'info',
  },
  refund: {
    PENDING_REFUND: 'warning',
    REFUNDED: 'success',
  },
  refundPending: {
    PENDING: 'warning',
    PROCESSED: 'success',
  },
  deduction: {
    PENDING: 'warning',
    BILLED: 'success',
    UNBILLED_REFUND: 'danger',
  },
  billItemType: {
    NORMAL: 'primary',
    PRIOR_MONTH: 'warning',
  },
}

const enums = useEnumsStore()

/** 实际取色 / 取文案的 code（课次暂停待排 → PAUSED_PENDING） */
const effectiveCode = computed(() => {
  if (props.kind === 'lesson' && props.paused && props.code === 'PENDING') return 'PAUSED_PENDING'
  return props.code ?? ''
})

const tagType = computed<TagType>(() => TAG_TYPES[props.kind]?.[effectiveCode.value] ?? 'info')

const text = computed(() => {
  const label = props.label?.trim()
  if (label) return label
  const enumLabel = enums.labelOf(KIND_ENUM[props.kind], effectiveCode.value)
  return enumLabel || effectiveCode.value
})
</script>

<template>
  <el-tag :type="tagType" :size="size" effect="light" class="status-tag">
    <span class="status-tag-dot" aria-hidden="true"></span>
    {{ text }}
  </el-tag>
</template>

<style scoped>
/* 呼吸发光点：颜色随 tag 语义色（currentColor），motion.css 统一动效与降级 */
.status-tag-dot {
  display: inline-block;
  width: 6px;
  height: 6px;
  margin-right: 5px;
  border-radius: 50%;
  background: currentColor;
  vertical-align: 1px;
}
</style>
