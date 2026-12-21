<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { updateStudentPrice } from '@/api/student'
import type { StudentPriceVO } from '@/types/student'
import { applyServerErrors, clearServerError } from '@/utils/form'
import { centsToYuan, formatYuan, yuanToCents } from '@/utils/money'
import {
  STUDENT_PRICE_MAX_CENTS,
  STUDENT_PRICE_MAX_YUAN,
  STUDENT_PRICE_MIN_CENTS,
  STUDENT_PRICE_MIN_YUAN,
  priceInputError,
} from './studentActions'

/**
 * 修改单价弹窗（frontend-design §4.3.3 / 契约 §5.5）：
 * 选择该生已有收费标准的学科，输入新单价（元 → 分提交）；只影响之后新生成的收费单，不修改已生成收费单的单价快照。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    studentId?: number
    studentName?: string
    prices?: StudentPriceVO[]
  }>(),
  {
    studentId: 0,
    studentName: '',
    prices: () => [],
  },
)

const emit = defineEmits<{
  (e: 'saved', price: StudentPriceVO): void
}>()

const formRef = ref<FormInstance>()
const subjectId = ref<number | null>(null)
const unitPriceYuan = ref<number | null>(null)
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const subjectOptions = computed(() => props.prices ?? [])
const currentPrice = computed(() => subjectOptions.value.find((item) => item.subjectId === subjectId.value) ?? null)
const multiSubject = computed(() => subjectOptions.value.length > 1)

const rules: FormRules = {
  subjectId: [
    {
      required: true,
      message: '请选择学科',
      trigger: ['change', 'blur'],
      validator: (_rule, value, callback) => {
        if (value === null || value === undefined || value === '') {
          callback(new Error('请选择学科'))
          return
        }
        callback()
      },
    },
  ],
  unitPriceYuan: [
    {
      required: true,
      trigger: ['change', 'blur'],
      validator: (_rule, value, callback) => {
        const message = priceInputError(value as number | null | undefined)
        callback(message ? new Error(message) : undefined)
      },
    },
  ],
}

function resetForm(): void {
  const first = subjectOptions.value[0] ?? null
  subjectId.value = first?.subjectId ?? null
  unitPriceYuan.value = first ? centsToYuan(first.unitPrice) : null
  serverErrors.value = {}
  void nextTick(() => formRef.value?.clearValidate())
}

watch([visible, () => props.studentId], ([show]) => {
  if (show) resetForm()
})

watch(subjectId, (id, oldId) => {
  if (id === null || id === undefined) return
  if (oldId !== undefined && oldId !== null) clearServerError(serverErrors, 'unitPrice')
  const hit = subjectOptions.value.find((item) => item.subjectId === id)
  if (hit) unitPriceYuan.value = centsToYuan(hit.unitPrice)
})

function onPriceInput(value: number | undefined): void {
  unitPriceYuan.value = value ?? null
  clearServerError(serverErrors, 'unitPrice')
}

function clearField(field: string): void {
  clearServerError(serverErrors, field)
}

async function submit(): Promise<void> {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid || subjectId.value === null) return
  const cents = yuanToCents(unitPriceYuan.value as number)
  if (cents < STUDENT_PRICE_MIN_CENTS || cents > STUDENT_PRICE_MAX_CENTS) {
    serverErrors.value = { ...serverErrors.value, unitPrice: '单价范围 0.01–99999 元/节' }
    return
  }
  submitting.value = true
  serverErrors.value = {}
  try {
    const res = await updateStudentPrice(props.studentId, subjectId.value, { unitPrice: cents })
    ElMessage.success('单价已更新')
    emit('saved', res)
    visible.value = false
  } catch (err) {
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="修改单价" width="440px" :close-on-click-modal="false" append-to-body>
    <el-form ref="formRef" :model="{ subjectId, unitPriceYuan }" :rules="rules" label-width="88px" @submit.prevent="submit">
      <el-form-item label="学生">
        <span class="cell-strong">{{ studentName || '—' }}</span>
      </el-form-item>
      <el-form-item label="学科" prop="subjectId" :error="serverErrors.subjectId">
        <el-select
          v-model="subjectId"
          placeholder="请选择学科"
          style="width: 100%"
          :disabled="!multiSubject"
          @change="clearField('subjectId')"
        >
          <el-option
            v-for="item in subjectOptions"
            :key="item.subjectId"
            :label="`${item.subjectName}（${formatYuan(item.unitPrice)}/节）`"
            :value="item.subjectId"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="新单价" prop="unitPriceYuan" :error="serverErrors.unitPrice">
        <div class="price-input">
          <el-input-number
            :model-value="unitPriceYuan ?? undefined"
            :min="STUDENT_PRICE_MIN_YUAN"
            :max="STUDENT_PRICE_MAX_YUAN"
            :step="10"
            :precision="2"
            controls-position="right"
            placeholder="单价"
            class="price-number"
            @update:model-value="onPriceInput"
          />
          <span class="muted price-unit">元/节</span>
        </div>
      </el-form-item>
    </el-form>
    <div class="hint-box">
      当前单价 {{ currentPrice ? formatYuan(currentPrice.unitPrice) : '—' }}/节。改价只影响之后新生成的收费单，不修改已生成收费单上的单价快照。
    </div>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.price-input {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.price-number {
  flex: 1;
}
.price-unit {
  font-size: 12px;
}
</style>
