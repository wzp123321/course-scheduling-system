<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { getStudent, listStudents } from '@/api/student'
import { debounce } from '@/utils/debounce'

/**
 * 学生远程搜索下拉（frontend-design §3.6.5）：
 * 按姓名远程搜索学生（防抖 300ms，每页 20 条），v-model 绑定 studentId（null 表示不限）；
 * 选中后保留当前选项（即使后续搜索列表变化），供课次 / 收费单 / 退费单筛选复用。
 */
interface StudentOption {
  value: number
  label: string
  sub: string
}

const props = withDefaults(
  defineProps<{
    modelValue?: number | null
    placeholder?: string
    clearable?: boolean
    disabled?: boolean
  }>(),
  {
    modelValue: null,
    placeholder: '全部学生',
    clearable: true,
    disabled: false,
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: number | null): void
  (e: 'change', value: number | null): void
}>()

const options = ref<StudentOption[]>([])
/** 当前选中的选项（跨搜索保留，避免选项列表刷新后只显示数字 ID） */
const selected = ref<StudentOption | null>(null)
const loading = ref(false)

let seq = 0
/** 首次列表加载未完成前，选中项解析先等待列表结果，命中选项时避免多余的详情请求 */
let initialListDone = false
let resolveInitialList!: () => void
const initialListReady = new Promise<void>((resolve) => {
  resolveInitialList = resolve
})

const toOption = (student: { id: number; name: string; gradeLabel?: string | null }): StudentOption => {
  return { value: student.id, label: student.name, sub: student.gradeLabel || '' }
};

const fetchList = async (keyword: string): Promise<void> => {
  const my = ++seq
  loading.value = true
  try {
    const res = await listStudents({ keyword: keyword.trim() || undefined, page: 1, size: 20 })
    if (my !== seq) return
    options.value = (res?.list ?? []).map(toOption)
  } catch {
    // 错误提示已由请求层统一弹出；保留上次选项
  } finally {
    if (my === seq) loading.value = false
  }
};

const debouncedSearch = debounce((keyword: string) => {
  void fetchList(keyword)
}, 300)

const onSearch = (keyword: string): void => {
  loading.value = true
  debouncedSearch(keyword ?? '')
};

const onFocus = (): void => {
  if (options.value.length === 0 && !loading.value) void fetchList('')
};

const resolveSelected = async (id: number): Promise<void> => {
  // 首次列表可能已包含该学生：等首次加载完成再判断，命中则无需请求详情
  if (!initialListDone) await initialListReady
  if (props.modelValue !== id) return
  const hit = options.value.find((item) => item.value === id)
  if (hit) {
    selected.value = hit
    return
  }
  try {
    const detail = await getStudent(id, { meta: { silentError: true } })
    if (props.modelValue !== id) return
    selected.value = { value: detail.id, label: detail.name, sub: detail.gradeLabel || '' }
  } catch {
    if (props.modelValue === id) selected.value = null
  }
};

watch(
  () => props.modelValue,
  (id) => {
    if (id === null || id === undefined) {
      selected.value = null
      return
    }
    if (selected.value?.value === id) return
    void resolveSelected(id)
  },
  { immediate: true },
)

/** 选项 = 远程搜索结果 + 当前选中项（保证已选项始终有名称可展示） */
const mergedOptions = computed<StudentOption[]>(() => {
  const cur = selected.value
  if (cur && !options.value.some((item) => item.value === cur.value)) return [cur, ...options.value]
  return options.value
})

const onUpdate = (value: unknown): void => {
  const next = value === null || value === undefined || value === '' ? null : Number(value)
  if (next === null || Number.isNaN(next)) {
    selected.value = null
    emit('update:modelValue', null)
    emit('change', null)
    return
  }
  selected.value = mergedOptions.value.find((item) => item.value === next) ?? { value: next, label: String(next), sub: '' }
  emit('update:modelValue', next)
  emit('change', next)
};

onMounted(() => {
  void fetchList('').finally(() => {
    initialListDone = true
    resolveInitialList()
  })
})

onBeforeUnmount(() => {
  debouncedSearch.cancel()
})
</script>

<template>
  <el-select
    :model-value="props.modelValue ?? undefined"
    filterable
    remote
    :remote-method="onSearch"
    :clearable="clearable"
    :disabled="disabled"
    :loading="loading"
    :placeholder="placeholder"
    class="student-select"
    @update:model-value="onUpdate"
    @focus="onFocus"
  >
    <el-option v-for="item in mergedOptions" :key="item.value" :label="item.label" :value="item.value">
      <span>{{ item.label }}</span>
      <span v-if="item.sub" class="student-select-sub">{{ item.sub }}</span>
    </el-option>
  </el-select>
</template>

<style scoped>
.student-select {
  width: 100%;
}
.student-select-sub {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
