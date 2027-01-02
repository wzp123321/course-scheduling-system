<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { createStudent, getStudent, updateStudent } from '@/api/student'
import { useEnumsStore } from '@/stores/enums'
import { useDictsStore } from '@/stores/dicts'
import { useRegionsStore } from '@/stores/regions'
import { useSubjectsStore } from '@/stores/subjects'
import type { StudentCreateReq, StudentDetailVO, StudentUpdateReq } from '@/types/student'
import { applyServerErrors, clearServerError, maxLenRule, optionalPhoneRule, required } from '@/utils/form'
import { yuanToCents } from '@/utils/money'
import {
  STUDENT_PRICE_MAX_CENTS,
  STUDENT_PRICE_MAX_YUAN,
  STUDENT_PRICE_MIN_CENTS,
  STUDENT_PRICE_MIN_YUAN,
  priceInputError,
} from './studentActions'

/**
 * 学生档案新增 / 编辑弹窗（frontend-design §4.3.2）：
 * - 新增：基本信息 + 每个启用学科一行收费标准（元输入、分提交）；保存后自动开设课程；
 * - 编辑：仅回填并修改档案字段，不改状态、单价与课程（改价走列表「更多 → 修改单价」）。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    /** null = 新增；非空 = 编辑 */
    studentId?: number | null
  }>(),
  {
    studentId: null,
  },
)

const emit = defineEmits<{
  (e: 'saved', student: StudentDetailVO): void
}>()

interface StudentForm {
  name: string
  gender: string
  gradeCode: string
  parentName: string
  parentPhone: string
  school: string
  provinceCode: string
  cityCode: string
  districtCode: string
  addressDetail: string
  remark: string
}

interface PriceRow {
  subjectId: number
  subjectName: string
  unitPriceYuan: number | null
}

const ADDRESS_MAX = 60

const enums = useEnumsStore()
const dicts = useDictsStore()
const regions = useRegionsStore()
const subjectsStore = useSubjectsStore()

const formRef = ref<FormInstance>()
const form = reactive<StudentForm>({
  name: '',
  gender: '',
  gradeCode: '',
  parentName: '',
  parentPhone: '',
  school: '',
  provinceCode: '',
  cityCode: '',
  districtCode: '',
  addressDetail: '',
  remark: '',
})
const restoringAddress = ref(false)
const priceRows = ref<PriceRow[]>([])
const priceErrors = ref<Record<number, string>>({})
const serverErrors = ref<Record<string, string>>({})
const loadingDetail = ref(false)
const loadingSubjects = ref(false)
const submitting = ref(false)

let initSeq = 0

const isEdit = computed(() => props.studentId !== null && props.studentId !== undefined)
const dialogTitle = computed(() => (isEdit.value ? '编辑学生' : '新增学生'))
const genderOptions = computed(() => enums.options('gender'))
const gradeOptions = computed(() => dicts.options('grade'))
const provinceOptions = computed(() => regions.options(1))
const cityOptions = computed(() => regions.options(2, form.provinceCode))
const districtParentCode = computed(() => form.cityCode || form.provinceCode)
const districtOptions = computed(() => regions.options(3, districtParentCode.value))
const addressPrefix = computed(() => {
  const provinceName = regions.nameOf(form.provinceCode)
  const cityName = form.cityCode ? regions.nameOf(form.cityCode) : ''
  const districtName = regions.nameOf(form.districtCode)
  return [provinceName, cityName && cityName !== provinceName ? cityName : '', districtName]
    .filter(Boolean)
    .join('')
})
const addressDetailMax = computed(() => Math.max(0, ADDRESS_MAX - addressPrefix.value.length))
const fullAddress = computed(() => addressPrefix.value + form.addressDetail.trim())
/** 新增且无启用学科时无法建档 */
const noEnabledSubject = computed(() => !isEdit.value && !loadingSubjects.value && priceRows.value.length === 0)

const rules: FormRules = {
  name: [required('请输入学生姓名'), maxLenRule(20)],
  gradeCode: [required('请选择年级')],
  parentName: [maxLenRule(20)],
  parentPhone: [optionalPhoneRule],
  school: [maxLenRule(30)],
  addressDetail: [
    {
      trigger: ['blur', 'change'],
      validator: (_rule, value, callback) => {
        if ((addressPrefix.value + String(value ?? '').trim()).length > ADDRESS_MAX) {
          callback(new Error(`家庭住址不能超过 ${ADDRESS_MAX} 个字符`))
          return
        }
        callback()
      },
    },
  ],
  remark: [maxLenRule(100)],
}

watch(
  () => form.provinceCode,
  (code) => {
    if (restoringAddress.value) return
    form.cityCode = ''
    form.districtCode = ''
    if (code) void regions.load(2, code)
  },
)
watch(
  () => form.cityCode,
  () => {
    if (restoringAddress.value) return
    form.districtCode = ''
  },
)
watch(districtParentCode, (code) => {
  if (code && !restoringAddress.value) void regions.load(3, code)
})

const resetForm = (): void => {
  form.name = ''
  form.gender = ''
  form.gradeCode = ''
  form.parentName = ''
  form.parentPhone = ''
  form.school = ''
  form.provinceCode = ''
  form.cityCode = ''
  form.districtCode = ''
  form.addressDetail = ''
  form.remark = ''
  priceRows.value = []
  priceErrors.value = {}
  serverErrors.value = {}
  void nextTick(() => formRef.value?.clearValidate())
};

const initAdd = async (my: number): Promise<void> => {
  loadingSubjects.value = true
  try {
    const subjects = await subjectsStore.loadEnabled()
    if (my !== initSeq) return
    priceRows.value = (subjects ?? []).map((subject) => ({
      subjectId: subject.id,
      subjectName: subject.name,
      unitPriceYuan: null,
    }))
  } finally {
    if (my === initSeq) loadingSubjects.value = false
  }
};

const initEdit = async (id: number, my: number): Promise<void> => {
  loadingDetail.value = true
  try {
    const detail = await getStudent(id)
    if (my !== initSeq) return
    form.name = detail.name ?? ''
    form.gender = detail.gender ?? ''
    form.gradeCode = detail.gradeCode ?? ''
    form.parentName = detail.parentName ?? ''
    form.parentPhone = detail.parentPhone ?? ''
    form.school = detail.school ?? ''
    restoringAddress.value = true
    const parsed = await regions.parseAddress(detail.address ?? '')
    if (my !== initSeq) return
    form.provinceCode = detail.provinceCode || parsed.provinceCode
    form.cityCode = detail.cityCode || parsed.cityCode
    form.districtCode = detail.districtCode || parsed.districtCode
    form.addressDetail = parsed.detail
    form.remark = detail.remark ?? ''
  } catch {
    // 错误提示已由请求层统一弹出；表单保持空白
  } finally {
    restoringAddress.value = false
    if (my === initSeq) loadingDetail.value = false
  }
};

const init = async (): Promise<void> => {
  const my = ++initSeq
  resetForm()
  void enums.ensureLoaded()
  void dicts.ensureLoaded()
  void regions.load(1)
  if (props.studentId !== null && props.studentId !== undefined) {
    await initEdit(props.studentId, my)
  } else {
    await initAdd(my)
  }
};

watch([visible, () => props.studentId], ([show]) => {
  if (show) void init()
})

/** `address` 是后端字段错误键：表单把省市区与具体地址拼成一个 address 提交，任一子项变动都清除该错误 */
const clearErr = (field: keyof StudentForm | 'address'): void => {
  clearServerError(serverErrors, field)
};

const clearPriceError = (subjectId: number): void => {
  if (!(subjectId in priceErrors.value)) return
  const next = { ...priceErrors.value }
  delete next[subjectId]
  priceErrors.value = next
};

const onPriceInput = (row: PriceRow, value: number | undefined): void => {
  row.unitPriceYuan = value ?? null
  clearPriceError(row.subjectId)
};

/** 校验新增时的分学科收费标准（必填、0.01–99999 元/节，换算后 1–9999900 分） */
const validatePriceRows = (): boolean => {
  const errors: Record<number, string> = {}
  for (const row of priceRows.value) {
    const message = priceInputError(row.unitPriceYuan)
    if (message) {
      errors[row.subjectId] = message
      continue
    }
    const cents = yuanToCents(row.unitPriceYuan as number)
    if (cents < STUDENT_PRICE_MIN_CENTS || cents > STUDENT_PRICE_MAX_CENTS) {
      errors[row.subjectId] = '单价范围 0.01–99999 元/节'
    }
  }
  priceErrors.value = errors
  return Object.keys(errors).length === 0
};

const submit = async (): Promise<void> => {
  if (submitting.value || noEnabledSubject.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!isEdit.value && !validatePriceRows()) return

  const base: StudentUpdateReq = {
    name: form.name.trim(),
    gender: form.gender || undefined,
    gradeCode: form.gradeCode,
    address: fullAddress.value,
    parentName: form.parentName.trim(),
    parentPhone: form.parentPhone.trim(),
    school: form.school.trim(),
    remark: form.remark.trim(),
  }
  const editingId = props.studentId
  submitting.value = true
  serverErrors.value = {}
  try {
    let detail: StudentDetailVO
    if (editingId !== null && editingId !== undefined) {
      detail = await updateStudent(editingId, base)
      ElMessage.success('已保存学生资料')
    } else {
      const req: StudentCreateReq = {
        ...base,
        prices: priceRows.value.map((row) => ({ subjectId: row.subjectId, unitPrice: yuanToCents(row.unitPriceYuan as number) })),
      }
      detail = await createStudent(req)
      ElMessage.success('已新增学生，已自动开设课程')
    }
    emit('saved', detail)
    visible.value = false
  } catch (err) {
    // 40001 字段错误回填；其他错误码（40902、42201 等）已由请求层提示，弹窗保持打开
    applyServerErrors(serverErrors, err)
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="dialogTitle"
    width="560px"
    :close-on-click-modal="false"
    append-to-body
  >
    <el-form
      ref="formRef"
      v-loading="loadingDetail"
      :model="form"
      :rules="rules"
      label-width="88px"
      @submit.prevent="submit"
    >
      <el-row :gutter="12">
        <el-col :span="12">
          <el-form-item label="姓名" prop="name" :error="serverErrors.name">
            <el-input v-model="form.name" maxlength="20" show-word-limit clearable placeholder="学生姓名" @input="clearErr('name')" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="年级" prop="gradeCode" :error="serverErrors.gradeCode">
            <el-select v-model="form.gradeCode" placeholder="请选择年级" filterable style="width: 100%" @change="clearErr('gradeCode')">
              <el-option v-for="opt in gradeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="性别" prop="gender" :error="serverErrors.gender">
            <el-select
              v-model="form.gender"
              clearable
              placeholder="选填"
              style="width: 100%"
              @change="clearErr('gender')"
            >
              <el-option v-for="opt in genderOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="家长联系人" prop="parentName" :error="serverErrors.parentName">
            <el-input
              v-model="form.parentName"
              maxlength="20"
              show-word-limit
              clearable
              placeholder="选填"
              @input="clearErr('parentName')"
            />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="家长电话" prop="parentPhone" :error="serverErrors.parentPhone">
            <el-input
              v-model="form.parentPhone"
              maxlength="11"
              clearable
              placeholder="家长手机号，选填"
              @input="clearErr('parentPhone')"
            />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="就读学校" prop="school" :error="serverErrors.school">
            <el-input v-model="form.school" maxlength="30" show-word-limit clearable placeholder="选填" @input="clearErr('school')" />
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="家庭住址" :error="serverErrors.address">
            <div class="stu-address">
              <el-select
                v-model="form.provinceCode"
                filterable
                clearable
                placeholder="省 / 直辖市"
                @change="clearErr('address')"
              >
                <el-option v-for="opt in provinceOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
              <el-select
                v-model="form.cityCode"
                :disabled="!form.provinceCode"
                filterable
                clearable
                placeholder="市"
                @change="clearErr('address')"
              >
                <el-option v-for="opt in cityOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
              <el-select
                v-model="form.districtCode"
                :disabled="!districtParentCode"
                filterable
                clearable
                placeholder="区 / 县"
                @change="clearErr('address')"
              >
                <el-option v-for="opt in districtOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
            </div>
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="具体地址" prop="addressDetail" :error="serverErrors.address">
            <el-input
              v-model="form.addressDetail"
              :maxlength="addressDetailMax"
              show-word-limit
              clearable
              placeholder="街道、门牌号等，选填"
              @input="clearErr('address')"
            />
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="备注" prop="remark" :error="serverErrors.remark">
            <el-input
              v-model="form.remark"
              type="textarea"
              :rows="2"
              maxlength="100"
              show-word-limit
              clearable
              placeholder="选填"
              @input="clearErr('remark')"
            />
          </el-form-item>
        </el-col>
      </el-row>

      <!-- 新增：分学科收费标准（每个启用学科一行） -->
      <template v-if="!isEdit">
        <div v-loading="loadingSubjects" class="stu-price-sec">
          <el-form-item
            v-for="row in priceRows"
            :key="row.subjectId"
            :label="row.subjectName"
            required
            :error="priceErrors[row.subjectId] || ''"
          >
            <div class="stu-price-input">
              <el-input-number
                :model-value="row.unitPriceYuan ?? undefined"
                :min="STUDENT_PRICE_MIN_YUAN"
                :max="STUDENT_PRICE_MAX_YUAN"
                :step="10"
                :precision="2"
                controls-position="right"
                placeholder="单价"
                class="stu-price-number"
                @update:model-value="onPriceInput(row, $event)"
              />
              <span class="muted stu-price-unit">元/节</span>
            </div>
          </el-form-item>
          <div v-if="serverErrors.prices" class="stu-form-error">{{ serverErrors.prices }}</div>
          <div v-if="noEnabledSubject" class="hint-box stu-price-tip">暂无启用学科，无法建档</div>
        </div>
      </template>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="noEnabledSubject" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.stu-address {
  display: flex;
  gap: 8px;
  width: 100%;
}
.stu-address .el-select {
  flex: 1;
  min-width: 0;
}
.stu-price-sec {
  min-height: 40px;
}
.stu-price-input {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.stu-price-number {
  flex: 1;
  max-width: 220px;
}
.stu-price-unit {
  font-size: 12px;
}
.stu-price-tip {
  padding-left: 88px;
  margin-top: 4px;
}
.stu-form-error {
  padding-left: 88px;
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 1.6;
}
</style>
