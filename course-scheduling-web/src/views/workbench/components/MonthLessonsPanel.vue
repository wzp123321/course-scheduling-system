<script setup lang="ts">
import { computed } from 'vue'
import StatusTag from '@/components/StatusTag.vue'
import { useEnumsStore } from '@/stores/enums'
import type { WorkbenchLessonVO, WorkbenchMonthLessonsVO } from '@/types/workbench'
import { formatSlotRange } from '@/utils/time'

/** 本月排课：查看 + 本月已过日期（operable=true）补点，未来日期只读。 */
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

const enums = useEnumsStore()
const lessons = computed<WorkbenchLessonVO[]>(() => props.data?.lessons ?? [])

function readOnlyText(l: WorkbenchLessonVO): string {
  if (l.pausedPending) return enums.labelOf('lessonStatus', 'PAUSED_PENDING')
  return l.status === 'PENDING' ? '未到上课日' : '—'
}

function rowClassName({ row }: { row: WorkbenchLessonVO }): string {
  return props.guidedLessonId === row.lessonId ? 'agent-guided-lesson' : ''
}
</script>

<template>
  <div class="wb-tab-body">
    <el-table
      :data="lessons"
      v-loading="loading"
      empty-text="本月暂无排课"
      row-key="lessonId"
      height="100%"
      :row-class-name="rowClassName"
    >
      <el-table-column label="日期" min-width="104">
        <template #default="{ row }"><span class="num">{{ row.lessonDate }}</span></template>
      </el-table-column>
      <el-table-column label="时段" min-width="116">
        <template #default="{ row }">
          <span class="num">{{ formatSlotRange(row.slotStart, row.slotEnd) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="学生" min-width="130">
        <template #default="{ row }">
          <span>{{ row.studentName }}</span>
          <el-tag v-if="row.isMakeup" type="warning" effect="plain">顺延</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="学科" min-width="90" prop="subjectName" />
      <el-table-column label="状态" min-width="100">
        <template #default="{ row }">
          <StatusTag kind="lesson" :code="row.status" :label="row.statusLabel" :paused="row.pausedPending" />
        </template>
      </el-table-column>
      <el-table-column label="操作" min-width="180">
        <template #default="{ row }">
          <div class="op-links">
            <template v-if="row.operable">
              <el-button link type="primary" class="link-btn" @click="emit('complete', row)">完成</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" class="link-btn" @click="emit('partial', row)">部分上课</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" class="link-btn" @click="emit('leave', row)">请假</el-button>
            </template>
            <span v-else class="muted">{{ readOnlyText(row) }}</span>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.wb-tab-body {
  flex: 1;
  min-height: 0;
  padding: 12px 16px 0;
  display: flex;
  flex-direction: column;
}
</style>
