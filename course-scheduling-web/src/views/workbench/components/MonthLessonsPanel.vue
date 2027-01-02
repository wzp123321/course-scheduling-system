<script setup lang="ts">
import { computed } from 'vue'
import type { CSSProperties } from 'vue'
import type { WorkbenchLessonVO, WorkbenchMonthLessonsVO } from '@/types/workbench'
import { shortDate } from '@/utils/date'
import { formatSlotRange } from '@/utils/time'
import LessonActionButtons from '@/components/LessonActionButtons.vue'
import RoleAvatar from '@/components/RoleAvatar.vue'

/** 月度课程明细：已上/待记录都在这里按课次办理，服务端返回的分页与排序不被前端改写。 */
const props = defineProps<{
  data: WorkbenchMonthLessonsVO | null
  loading: boolean
  guidedLessonId?: number | null
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const lessons = computed(() => props.data?.lessons ?? [])

const HEADER_CELL_STYLE: CSSProperties = {
  height: '38px',
  padding: '0',
  color: 'var(--wbv-text-3)',
  fontSize: 'var(--wbv-font-xs)',
  fontWeight: 500,
}

const cellStyle = ({ row }: { row: WorkbenchLessonVO }): CSSProperties => {
  const style: CSSProperties = { padding: '12px 0' }
  if (row.operable) style.backgroundColor = 'var(--wbv-accent-soft)'
  if (props.guidedLessonId === row.lessonId) {
    style.boxShadow =
      'inset 0 2px 0 var(--el-color-primary-light-5), inset 0 -2px 0 var(--el-color-primary-light-5)'
  }
  return style
}

const rowClassName = ({ row }: { row: WorkbenchLessonVO }): string => {
  return [
    row.operable ? 'is-actionable' : '',
    props.guidedLessonId === row.lessonId ? 'agent-guided-lesson' : '',
  ]
    .filter(Boolean)
    .join(' ')
};

const statusTone = (status: string): string => {
  if (status === 'COMPLETED') return 'success'
  if (status === 'PARTIAL') return 'warning'
  if (status === 'PENDING' || status === 'DEFERRED_PENDING') return 'neutral'
  return 'muted'
};

const timeRange = (lesson: WorkbenchLessonVO): string => {
  return formatSlotRange(lesson.slotStart, lesson.slotEnd).replace(' - ', '–')
};

/** 学生姓名为空时列表文本用占位符，头像仍照常渲染。 */
const studentNameText = (name: string | null | undefined): string => {
  return name?.trim() || '未命名学生'
};
</script>

<template>
  <div class="ml-wrap">
    <el-table
      v-loading="loading"
      :data="lessons"
      row-key="lessonId"
      :row-class-name="rowClassName"
      :header-cell-style="HEADER_CELL_STYLE"
      :cell-style="cellStyle"
      class="ml-table"
      empty-text="这个月还没有课程记录"
      :border="false"
    >
      <el-table-column label="日期 / 时段" min-width="150">
        <template #default="{ row }">
          <div class="ml-date">
            <strong>{{ shortDate(row.lessonDate) }}</strong>
            <span>{{ timeRange(row) }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="学生" min-width="144">
        <template #default="{ row }">
          <div class="ml-student">
            <RoleAvatar role="STUDENT" :size="24" :name="row.studentName" />
            <strong>{{ studentNameText(row.studentName) }}</strong>
            <span v-if="row.isMakeup" class="ml-makeup">顺延</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="学科" min-width="80">
        <template #default="{ row }"><span class="ml-subject">{{ row.subjectName }}</span></template>
      </el-table-column>

      <el-table-column label="状态" min-width="160">
        <template #default="{ row }">
          <div class="ml-status-cell">
            <span :class="['ml-status', `tone-${statusTone(row.status)}`]">
              <i /><span>{{ row.statusLabel }}</span>
            </span>
            <span v-if="row.status === 'PARTIAL' && row.actualMinutes !== null" class="ml-subline">
              实上 {{ row.actualMinutes }} 分钟 · 少上 {{ row.shortMinutes }} 分钟
            </span>
            <span v-else-if="row.operable" class="ml-subline ml-need">待记录</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="操作" min-width="190" align="right">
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
.ml-date,
.ml-status-cell {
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
.ml-date span,
.ml-subline {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-variant-numeric: tabular-nums;
  line-height: 1.35;
}
.ml-student {
  display: flex;
  align-items: center;
  gap: 8px;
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
.ml-subject {
  color: var(--wbv-text-2);
}
.ml-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  width: fit-content;
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}
.ml-status i {
  width: 5px;
  height: 5px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: currentColor;
}
.tone-success {
  color: var(--el-color-success);
}
.tone-warning {
  color: var(--el-color-warning);
}
.tone-neutral {
  color: var(--wbv-text-2);
}
.tone-muted {
  color: var(--wbv-text-3);
}
.ml-need {
  color: var(--el-color-warning);
}
.ml-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
  white-space: nowrap;
}
.ml-action {
  margin: 0;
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
