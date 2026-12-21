<script setup lang="ts">
import { computed } from 'vue'
import StatusTag from '@/components/StatusTag.vue'
import type { SubjectVO } from '@/types/subject'
import type { WorkbenchLessonVO, WorkbenchMonthLessonsVO } from '@/types/workbench'
import { monthLabel } from '@/utils/date'
import { formatSlotRange } from '@/utils/time'

/** 本月排课（frontend-design §4.9.5）：查看 + 本月已过日期（operable=true）补点，未来日期只读。 */
const props = defineProps<{
  data: WorkbenchMonthLessonsVO | null
  subjects: SubjectVO[]
  subjectId: number
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'update:subjectId', id: number): void
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const lessons = computed<WorkbenchLessonVO[]>(() => props.data?.lessons ?? [])
const subText = computed(() => `${monthLabel(props.data?.month)} · 共 ${props.data?.total ?? 0} 节`)

function onSubjectChange(value: number | string): void {
  emit('update:subjectId', Number(value))
}

function readOnlyText(l: WorkbenchLessonVO): string {
  if (l.pausedPending) return '暂停待排'
  return l.status === 'PENDING' ? '未到上课日' : '—'
}
</script>

<template>
  <div class="panel">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">本月排课</span>
        <span class="panel-sub">{{ subText }}</span>
      </div>
      <el-radio-group :model-value="subjectId" size="small" class="subject-switch" @update:model-value="onSubjectChange">
        <el-radio-button :value="0">全部学科</el-radio-button>
        <el-radio-button v-for="s in subjects" :key="s.id" :value="s.id">{{ s.name }}</el-radio-button>
      </el-radio-group>
    </div>
    <el-table :data="lessons" v-loading="loading" empty-text="本月暂无排课" row-key="lessonId" size="small">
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
          <el-tag v-if="row.isMakeup" size="small" type="warning" effect="plain">顺延</el-tag>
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
              <el-button link type="primary" size="small" class="link-btn" @click="emit('complete', row)">完成</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" size="small" class="link-btn" @click="emit('partial', row)">部分上课</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" size="small" class="link-btn" @click="emit('leave', row)">请假</el-button>
            </template>
            <span v-else class="muted">{{ readOnlyText(row) }}</span>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.subject-switch {
  margin-left: auto;
}
</style>
