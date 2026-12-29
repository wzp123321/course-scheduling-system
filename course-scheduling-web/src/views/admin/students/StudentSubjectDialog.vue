<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { addStudentSubject } from '@/api/student'
import { useSubjectsStore } from '@/stores/subjects'
import type { StudentDetailVO } from '@/types/student'
import { applyServerErrors, clearServerError } from '@/utils/form'
import { yuanToCents } from '@/utils/money'
import {
  STUDENT_PRICE_MAX_CENTS,
  STUDENT_PRICE_MAX_YUAN,
  STUDENT_PRICE_MIN_CENTS,
  STUDENT_PRICE_MIN_YUAN,
  priceInputError,
} from './studentActions'

/**
 * 既有学生新增学科：只列出尚未配置收费标准的启用学科。
 * 成功后服务端同时生成收费标准与一轮在读课程，不生成课次、不改已有收费单。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    studentId?: number
    studentName?: string
    existingSubjectIds?: number[]
  }>(),
  {
    studentId: 0,
    studentName: '',
    existingSubjectIds: () => [],
  },
)

const emit = defineEmits<{
  (e: 'saved', detail: StudentDetailVO): void
}>()

const subjectsStore = useSubjectsStore()
const formRef = ref<FormInstance>()
const subjectId = ref<number | null>(null)
const unitPriceYuan = ref<number | null>(null)
const serverErrors = ref<Record<string, string>>({})
const submitting = ref(false)

const subjectOptions = computed(() =>
  subjectsStore.enabled.filter((item) => !props.existingSubjectIds.includes(item.id)),
)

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
  subjectId.value = null
  unitPriceYuan.value = null
  serverErrors.value = {}
  void nextTick(() => formRef.value?.clearValidate())
}

watch(visible, (show) => {
  if (show) {
    resetForm()
    void subjectsStore.loadEnabled()
  }
})

watch(subjectOptions, (options) => {
  if (visible.value && subjectId.value === null && options.length === 1) {
    subjectId.value = options[0].id
  }
})

function onPriceInput(value: number | undefined): void {
  unitPriceYuan.value = value ?? null
  clearServerError(serverErrors, 'unitPrice')
}

function clearField(field: string): void {
  clearServerError(serverErrors, field)
}

async function submit(): Promise<void> {
  if (submitting.value || subjectOptions.value.length === 0) return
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
    const detail = await addStudentSubject(props.studentId, { subjectId: subjectId.value, unitPrice: cents })
    ElMessage.success('学科已新增，可前往排课页为该学科排课')
    emit('saved', detail)
    visible.value = false
  } catch (err) {
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="新增学科" width="440px" :close-on-click-modal="false" append-to-body>
    <el-form
      ref="formRef"
      :model="{ subjectId, unitPriceYuan }"
      :rules="rules"
      label-width="88px"
      @submit.prevent="submit"
    >
      <el-form-item label="学生">
        <span class="cell-strong">{{ studentName || '—' }}</span>
      </el-form-item>
      <el-form-item label="学科" prop="subjectId" :error="serverErrors.subjectId">
        <el-select
          v-model="subjectId"
          placeholder="请选择要新增的学科"
          style="width: 100%"
          :disabled="subjectOptions.length <= 1"
          @change="clearField('subjectId')"
        >
          <el-option v-for="item in subjectOptions" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="单价" prop="unitPriceYuan" :error="serverErrors.unitPrice">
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
    <div v-if="subjectOptions.length === 0" class="hint-box">当前没有尚未配置的启用学科，无需新增。</div>
    <div v-else class="hint-box">
      新增后立即生成该学科收费标准与一轮在读课程，不生成课次，也不修改已生成收费单；随后可前往排课页安排该学科课程。
    </div>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="submitting"
        :disabled="subjectOptions.length === 0"
        @click="submit"
      >
        确认新增
      </el-button>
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
