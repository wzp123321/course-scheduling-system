<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { InfoFilled, Search } from '@element-plus/icons-vue'
import { monthLabel } from '@/utils/date'
import {
  countDraftScheduleExportLessons,
  countScheduleExportLessons,
  pickScheduleExportStudents,
  type ScheduleExportFormat,
  type ScheduleExportStudent,
} from './scheduleExport'

/** 按学生导出月历课表：日期为行、时段为列，单元格只显示勾选学生；可生成 Excel 或 PNG。 */
const props = defineProps<{
  modelValue: boolean
  students: ScheduleExportStudent[]
  month: string
  subjectName: string
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'export', payload: { studentIds: number[]; format: ScheduleExportFormat }): void
}>()

const keyword = ref('')
const selectedIds = ref<number[]>([])
const format = ref<ScheduleExportFormat>('xlsx')

const filteredStudents = computed(() => {
  const word = keyword.value.trim().toLocaleLowerCase()
  if (!word) return props.students
  return props.students.filter(
    (student) =>
      student.name.toLocaleLowerCase().includes(word) || student.gradeLabel.toLocaleLowerCase().includes(word),
  )
})

const selectedStudents = computed(() => pickScheduleExportStudents(props.students, selectedIds.value))
const selectedLessonCount = computed(() => countScheduleExportLessons(selectedStudents.value))
const selectedDraftCount = computed(() => countDraftScheduleExportLessons(selectedStudents.value))
const allFilteredSelected = computed(
  () => filteredStudents.value.length > 0 && filteredStudents.value.every((student) => selectedIds.value.includes(student.id)),
)
const canExport = computed(() => selectedIds.value.length > 0 && !props.loading)

watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) return
    keyword.value = ''
    selectedIds.value = []
    format.value = 'xlsx'
  },
)

// 月份 / 学科切换或重新加载后，剔除已经不在名单里的 id。
watch(
  () => props.students,
  (students) => {
    const valid = new Set(students.map((student) => student.id))
    selectedIds.value = selectedIds.value.filter((id) => valid.has(id))
  },
)

const close = (): void => {
  if (!props.loading) emit('update:modelValue', false)
};

const onVisibleChange = (value: boolean): void => {
  if (!value && props.loading) return
  emit('update:modelValue', value)
};

const toggleAllFiltered = (): void => {
  const filteredIds = filteredStudents.value.map((student) => student.id)
  if (allFilteredSelected.value) {
    const remove = new Set(filteredIds)
    selectedIds.value = selectedIds.value.filter((id) => !remove.has(id))
    return
  }
  const next = new Set(selectedIds.value)
  for (const id of filteredIds) next.add(id)
  selectedIds.value = [...next]
};

const clearSelected = (): void => {
  selectedIds.value = []
};

const submit = (): void => {
  if (!canExport.value) return
  emit('export', { studentIds: [...selectedIds.value], format: format.value })
};
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="导出排课表"
    width="min(620px, calc(100vw - 32px))"
    class="schedule-export-dialog"
    :close-on-click-modal="!loading"
    :close-on-press-escape="!loading"
    :show-close="!loading"
    @update:model-value="onVisibleChange"
  >
    <div class="export-step">
      <div class="export-step-head">
        <span class="step-num">1</span>
        <span class="step-title">选择学生</span>
      </div>

      <div class="student-tools">
        <el-input v-model="keyword" placeholder="搜索姓名或年级" clearable maxlength="30">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button link type="primary" :disabled="!filteredStudents.length" @click="toggleAllFiltered">
          {{ allFilteredSelected ? (keyword.trim() ? '取消全选结果' : '取消全选') : keyword.trim() ? '全选结果' : '全选' }}
        </el-button>
        <el-button link :disabled="!selectedIds.length || loading" @click="clearSelected">清空</el-button>
      </div>

      <div class="student-pick">
        <el-checkbox-group v-model="selectedIds" class="student-group">
          <el-checkbox
            v-for="student in filteredStudents"
            :key="student.id"
            :value="student.id"
            border
            class="student-check"
          >
            <span class="student-check-label">
              <span class="student-name">{{ student.name }}</span>
              <span class="student-meta">
                {{ student.gradeLabel || '年级未填' }} · {{ student.lessons.length ? `${student.lessons.length} 节` : '暂无排课' }}
              </span>
            </span>
          </el-checkbox>
        </el-checkbox-group>
        <el-empty v-if="!filteredStudents.length" :image-size="54" description="没有符合条件的学生" />
      </div>

      <div class="selection-summary">
        <span>已选 <b>{{ selectedIds.length }}</b> 人</span>
        <span>共 <b>{{ selectedLessonCount }}</b> 节</span>
        <span v-if="selectedDraftCount > 0" class="draft-summary">含 {{ selectedDraftCount }} 项未保存草稿</span>
      </div>
    </div>

    <div class="export-step">
      <div class="export-step-head">
        <span class="step-num">2</span>
        <span class="step-title">选择导出格式</span>
      </div>

      <el-radio-group v-model="format" class="format-options">
        <el-radio value="xlsx" border class="format-option">
          <span class="format-option-label">
            <span class="format-title">Excel 表格</span>
            <span class="format-desc">日期 × 时间段的月历表格</span>
          </span>
        </el-radio>
        <el-radio value="png" border class="format-option">
          <span class="format-option-label">
            <span class="format-title">图片（PNG）</span>
            <span class="format-desc">同一月历网格的单张图片</span>
          </span>
        </el-radio>
      </el-radio-group>

      <div class="export-note">
        <el-icon><InfoFilled /></el-icon>
        <span>
          导出范围：{{ monthLabel(month) }} · {{ subjectName }}（含跨学科课次）
          <template v-if="selectedDraftCount > 0"> · {{ selectedDraftCount }} 项未保存草稿，保存后生效</template>
        </span>
      </div>
    </div>

    <template #footer>
      <el-button :disabled="loading" @click="close">取消</el-button>
      <el-button type="primary" :loading="loading" :disabled="!canExport" @click="submit">
        {{ loading ? '正在生成…' : format === 'xlsx' ? '导出 Excel' : '生成图片' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.export-step + .export-step {
  margin-top: 20px;
}
.export-step-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.step-num {
  display: inline-flex;
  width: 20px;
  height: 20px;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 600;
}
.step-title {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}
.student-tools {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 8px;
}
.student-tools .el-input {
  flex: 1;
}
.student-tools .el-button {
  margin-left: 4px;
}
.student-pick {
  max-height: 226px;
  overflow: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}
.student-group {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  padding: 10px;
}
.student-check {
  width: 100%;
  height: auto;
  min-height: 34px;
  margin: 0;
  padding: 7px 9px;
  background: var(--el-bg-color);
}
.student-check-label {
  min-width: 0;
  flex: 1;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px;
  overflow: hidden;
}
.student-name {
  overflow: hidden;
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.student-meta {
  flex-shrink: 0;
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.selection-summary {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.selection-summary b {
  color: var(--el-text-color-primary);
  font-weight: 600;
}
.draft-summary {
  margin-left: auto;
  color: var(--el-color-warning-dark-2);
}
.format-options {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  align-items: stretch;
}
.format-option {
  display: flex;
  align-items: flex-start;
  width: 100%;
  height: auto;
  margin: 0;
  padding: 11px 12px;
  white-space: normal;
}
.format-option-label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  line-height: 1.45;
  white-space: normal;
}
.format-title {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}
.format-desc {
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
  font-weight: 400;
}
.export-note {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 10px;
  padding: 9px 10px;
  border-radius: 4px;
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.export-note .el-icon {
  flex-shrink: 0;
  margin-top: 3px;
  color: var(--el-color-primary);
}
@media (max-width: 560px) {
  .student-group,
  .format-options {
    grid-template-columns: 1fr;
  }
}
</style>
