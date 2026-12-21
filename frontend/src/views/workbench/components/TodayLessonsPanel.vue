<script setup lang="ts">
import { computed } from 'vue'
import StatusTag from '@/components/StatusTag.vue'
import type { WorkbenchLessonVO } from '@/types/workbench'
import { shortDate, weekdayLabel } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'

/** 今日课表（frontend-design §4.9.3）：是否可操作只读服务端 operable，前端不自行计算日期范围。 */
const props = defineProps<{
  lessons: WorkbenchLessonVO[]
  date?: string
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const subText = computed(() => {
  const date = props.date
  const day = date ? `${shortDate(date)} ${weekdayLabel(date)}` : '—'
  return `${day} · 课后手动点完成 / 部分上课 / 请假`
})

function readOnlyText(l: WorkbenchLessonVO): string {
  if (l.pausedPending) return '暂停待排不可操作'
  return l.status === 'PENDING' ? '不可操作' : '—'
}
</script>

<template>
  <div class="panel">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">今日课表</span>
        <span class="panel-sub">{{ subText }}</span>
      </div>
    </div>
    <div v-loading="loading">
      <template v-if="lessons.length > 0">
        <div v-for="l in lessons" :key="l.lessonId" class="today-item">
          <div class="today-time num">{{ l.slotStart }}-{{ l.slotEnd }}</div>
          <div class="today-main">
            <div class="today-name">
              {{ l.studentName }} · {{ l.subjectName }}
              <el-tag v-if="l.isMakeup" size="small" type="warning" effect="plain">顺延</el-tag>
            </div>
            <div class="today-sub">计划 {{ formatMinutes(l.plannedMinutes) }}<template v-if="l.pausedPending"> · 暂停待排</template></div>
          </div>
          <StatusTag kind="lesson" :code="l.status" :label="l.statusLabel" :paused="l.pausedPending" />
          <div class="op-links">
            <template v-if="l.operable">
              <el-button link type="primary" size="small" class="link-btn" @click="emit('complete', l)">完成</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" size="small" class="link-btn" @click="emit('partial', l)">部分上课</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" size="small" class="link-btn" @click="emit('leave', l)">请假</el-button>
            </template>
            <span v-else class="muted">{{ readOnlyText(l) }}</span>
          </div>
        </div>
      </template>
      <div v-else class="empty-line">今天没有课</div>
    </div>
  </div>
</template>
