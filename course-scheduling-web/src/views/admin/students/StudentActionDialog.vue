<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import { useDictsStore } from '@/stores/dicts'
import {
  closeStudent,
  pauseStudent,
  reopenStudent,
  resumeStudent,
  withdrawStudent,
} from '@/api/student'
import type { OpConfirmPayload } from '@/types/common'
import type {
  StudentAction,
  StudentListItemVO,
  StudentPriceInput,
  StudentReopenReq,
  StudentStateReq,
  StudentStateResultVO,
} from '@/types/student'
import { centsToYuan, yuanToCents } from '@/utils/money'
import {
  STUDENT_ACTION_CONFIG,
  STUDENT_PRICE_MAX_CENTS,
  STUDENT_PRICE_MAX_YUAN,
  STUDENT_PRICE_MIN_CENTS,
  STUDENT_PRICE_MIN_YUAN,
  priceInputError,
} from './studentActions'

/**
 * 学生状态操作弹窗（frontend-design §4.3.4 / 契约 §5.6）：
 * 结课 / 暂停 / 恢复 / 退课 / 复课统一走「备注 + 图片」确认弹窗；
 * 复课额外填写各学科当天单价（元输入、分提交）；退课成功由父组件按响应 settlement 打开结算结果弹窗。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    student?: StudentListItemVO | null
    action?: StudentAction | null
  }>(),
  {
    student: null,
    action: null,
  },
)

const emit = defineEmits<{
  (e: 'success', result: StudentStateResultVO): void
}>()

interface PriceRow {
  subjectId: number
  subjectName: string
  unitPriceYuan: number | null
}

const priceRows = ref<PriceRow[]>([])
const priceError = ref('')
const submitting = ref(false)
const dicts = useDictsStore()
const reasonType = ref('')
const reasonDetail = ref('')
const reasonOptions = computed(() => dicts.options('attendance_reason'))

const cfg = computed(() => (props.action ? STUDENT_ACTION_CONFIG[props.action] : null))
const isReopen = computed(() => props.action === 'reopen')
const studentName = computed(() => props.student?.name ?? '')

const buildPriceRows = (): void => {
  priceRows.value = (props.student?.prices ?? []).map((price) => ({
    subjectId: price.subjectId,
    subjectName: price.subjectName,
    unitPriceYuan: centsToYuan(price.unitPrice),
  }))
  priceError.value = ''
};

watch(
  [visible, () => props.action, () => props.student?.id],
  ([show]) => {
    if (show) {
      buildPriceRows()
      reasonType.value = ''
      reasonDetail.value = ''
      if (props.action === 'pause') void dicts.ensureLoaded()
    }
  },
)

const onPriceInput = (row: PriceRow, value: number | undefined): void => {
  row.unitPriceYuan = value ?? null
  priceError.value = ''
};

/** 校验复课单价表（至少一行，每行 0.01–99999 元/节）；通过时返回待提交的 prices */
const collectReopenPrices = (): StudentPriceInput[] | null => {
  if (priceRows.value.length === 0) {
    priceError.value = '该生缺少学科收费标准，无法复课'
    return null
  }
  const result: StudentPriceInput[] = []
  for (const row of priceRows.value) {
    const message = priceInputError(row.unitPriceYuan)
    if (message) {
      priceError.value = `${row.subjectName}：${message}`
      return null
    }
    const cents = yuanToCents(row.unitPriceYuan as number)
    if (cents < STUDENT_PRICE_MIN_CENTS || cents > STUDENT_PRICE_MAX_CENTS) {
      priceError.value = `${row.subjectName}：单价范围 0.01–99999 元/节`
      return null
    }
    result.push({ subjectId: row.subjectId, unitPrice: cents })
  }
  priceError.value = ''
  return result
};

const callAction = (
  action: StudentAction,
  id: number,
  base: StudentStateReq,
  prices: StudentPriceInput[] | null,
): Promise<StudentStateResultVO> => {
  switch (action) {
    case 'close':
      return closeStudent(id, base)
    case 'pause':
      return pauseStudent(id, base)
    case 'resume':
      return resumeStudent(id, base)
    case 'withdraw':
      return withdrawStudent(id, base)
    case 'reopen': {
      const req: StudentReopenReq = { ...base, prices: prices ?? [] }
      return reopenStudent(id, req)
    }
  }
};

const onConfirm = async (payload: OpConfirmPayload): Promise<void> => {
  const action = props.action
  const id = props.student?.id
  if (!action || id === undefined || id === null || submitting.value) return

  let reason: Pick<StudentStateReq, 'reasonType' | 'reasonDetail'> = {}
  if (action === 'pause') {
    const detail = reasonDetail.value.trim()
    if (!reasonType.value) {
      ElMessage.warning('请选择暂停原因')
      return
    }
    if (!detail) {
      ElMessage.warning('请填写原因说明')
      return
    }
    reason = { reasonType: reasonType.value, reasonDetail: detail }
  }

  let prices: StudentPriceInput[] | null = null
  if (action === 'reopen') {
    prices = collectReopenPrices()
    if (!prices) return
  }

  const base: StudentStateReq = { ...reason, remark: payload.remark, attachmentIds: payload.attachmentIds }
  submitting.value = true
  try {
    const result = await callAction(action, id, base, prices)
    ElMessage.success(STUDENT_ACTION_CONFIG[action].successText(studentName.value))
    visible.value = false
    emit('success', result)
  } catch {
    // 42206（当前状态不允许）、42210（数据异常）等由请求层统一提示；弹窗保持打开
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <OpConfirmDialog
    v-if="cfg"
    v-model="visible"
    :title="cfg.title"
    :hint="cfg.hint(studentName)"
    :ok-text="cfg.okText"
    :danger="cfg.danger"
    :loading="submitting"
    @confirm="onConfirm"
  >
    <template v-if="action === 'pause'">
      <el-form-item label="暂停原因类目（必填）">
        <el-select v-model="reasonType" placeholder="请选择原因类目" style="width: 100%">
          <el-option v-for="opt in reasonOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="原因说明（必填）">
        <el-input v-model="reasonDetail" type="textarea" :rows="3" :maxlength="500" show-word-limit placeholder="请具体说明原因" />
      </el-form-item>
    </template>
    <template v-if="isReopen">
      <el-form-item label="复课单价（元/节，按当天单价重新收费）" required>
        <div class="reopen-prices">
          <div v-for="row in priceRows" :key="row.subjectId" class="reopen-row">
            <span class="reopen-subject">{{ row.subjectName }}</span>
            <el-input-number
              :model-value="row.unitPriceYuan ?? undefined"
              :min="STUDENT_PRICE_MIN_YUAN"
              :max="STUDENT_PRICE_MAX_YUAN"
              :step="10"
              :precision="2"
              controls-position="right"
              :disabled="submitting"
              class="reopen-number"
              @update:model-value="onPriceInput(row, $event)"
            />
            <span class="muted reopen-unit">元/节</span>
          </div>
          <div v-if="priceRows.length === 0" class="muted">该生缺少学科收费标准，请先维护单价后再复课</div>
        </div>
        <div v-if="priceError" class="price-error">{{ priceError }}</div>
      </el-form-item>
    </template>
  </OpConfirmDialog>
</template>

<style scoped>
.reopen-prices {
  width: 100%;
}
.reopen-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.reopen-row:last-child {
  margin-bottom: 0;
}
.reopen-subject {
  width: 64px;
  flex-shrink: 0;
  color: var(--el-text-color-primary);
}
.reopen-number {
  flex: 1;
}
.reopen-unit {
  font-size: 12px;
  flex-shrink: 0;
}
.price-error {
  width: 100%;
  margin-top: 4px;
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 1.6;
}
</style>
