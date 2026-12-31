<script setup lang="ts">
import { computed } from 'vue'
import type { WorkbenchLessonVO, WorkbenchMissedLessonsVO } from '@/types/workbench'
import { shortDate } from '@/utils/date'
import { formatSlotRange } from '@/utils/time'
import LessonActionButtons from '@/components/LessonActionButtons.vue'

/** 上月漏点：服务端对上月 PENDING 放行补点，补点后不再出现在列表。 */
const props = defineProps<{
  data: WorkbenchMissedLessonsVO | null
  loading: boolean
  guidedLessonId?: number | null
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const lessons = computed(() => props.data?.lessons ?? [])

function rowClassName({ row }: { row: WorkbenchLessonVO }): string {
  return [
    row.operable ? 'is-actionable' : '',
    props.guidedLessonId === row.lessonId ? 'agent-guided-lesson' : '',
  ]
    .filter(Boolean)
    .join(' ')
}

function timeRange(lesson: WorkbenchLessonVO): string {
  return formatSlotRange(lesson.slotStart, lesson.slotEnd).replace(' - ', '–')
}
</script>

<template>
  <div class="ml-wrap">
    <el-table
      v-loading="loading"
      :data="lessons"
      row-key="lessonId"
      :row-class-name="rowClassName"
      class="ml-table"
      empty-text="上月没有漏点课次"
      :border="false"
    >
      <el-table-column label="日期 / 时段" min-width="146">
        <template #default="{ row }">
          <div class="ml-date">
            <strong>{{ shortDate(row.lessonDate) }}</strong>
            <span>{{ timeRange(row) }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="学生" min-width="126">
        <template #default="{ row }">
          <div class="ml-student">
            <strong>{{ row.studentName }}</strong>
            <span v-if="row.isMakeup" class="ml-makeup">顺延</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="学科" min-width="74" prop="subjectName" />
      <el-table-column label="状态" min-width="108">
        <template #default="{ row }">
          <span class="ml-status"><i />{{ row.statusLabel }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" min-width="184" align="right">
        <template #default="{ row }">
          <LessonActionButtons
            :operable="row.operable"
            @complete="emit('complete', row)"
            @partial="emit('partial', row)"
            @leave="emit('leave', row)"
          />
          <span v-if="!row.operable" class="ml-note">{{ row.status === 'PENDING' ? '未到操作范围' : '—' }}</span>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.ml-wrap {
  min-width: 0;
}
.ml-table {
  --el-table-border-color: var(--wbv-line-soft);
  --el-table-header-bg-color: var(--wbv-surface);
  --el-table-row-hover-bg-color: var(--wbv-surface);
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  color: var(--wbv-text);
  font-size: var(--wbv-font-base);
}
.ml-table :deep(th.el-table__cell) {
  height: 38px;
  padding: 0;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-weight: 500;
}
.ml-table :deep(td.el-table__cell) {
  padding: 12px 0;
}
.ml-table :deep(.cell) {
  padding: 0 12px;
}
.ml-table :deep(.el-table__body tr.is-actionable > td.el-table__cell) {
  background: var(--wbv-accent-soft);
}
.ml-table :deep(.el-table__body tr.agent-guided-lesson > td.el-table__cell) {
  box-shadow: inset 0 2px 0 var(--el-color-primary-light-5), inset 0 -2px 0 var(--el-color-primary-light-5);
}
.ml-date {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.ml-date strong {
  color: var(--wbv-text);
  font-size: var(--wbv-font-base);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.ml-date span {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-variant-numeric: tabular-nums;
  line-height: 1.35;
}
.ml-student {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.ml-student strong {
  overflow: hidden;
  font-size: var(--wbv-font-base);
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ml-makeup {
  flex: 0 0 auto;
  color: var(--el-color-warning);
  font-size: var(--wbv-font-xs);
}
.ml-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}
.ml-status i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--el-color-warning-light-3);
}
.ml-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
  white-space: nowrap;
}
.ml-action {
  margin: 0 !important;
  padding: 2px 4px;
  color: var(--wbv-accent);
  font-size: var(--wbv-font-xs);
}
.ml-action.primary {
  font-weight: 600;
}
.ml-action.quiet {
  color: var(--wbv-text-2);
}
.ml-note {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
</style>
