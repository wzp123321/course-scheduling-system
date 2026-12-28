<script setup lang="ts">
import { computed } from 'vue'
import StatusTag from '@/components/StatusTag.vue'
import { useEnumsStore } from '@/stores/enums'
import type { WorkbenchLessonVO } from '@/types/workbench'
import { shortDate, weekdayLabel } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'

/** 今日课表时间轴：是否可操作只读服务端 operable，前端不自行计算日期范围。 */
const props = defineProps<{
  lessons: WorkbenchLessonVO[]
  date?: string
  loading: boolean
  guidedLessonId?: number | null
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const enums = useEnumsStore()

const subText = computed(() => {
  const date = props.date
  return date ? `${shortDate(date)} ${weekdayLabel(date)} · 逐节点完成` : '今天 · 逐节点完成'
})
const doneCount = computed(
  () => props.lessons.filter((l) => l.status === 'COMPLETED' || l.status === 'PARTIAL').length,
)
const donePct = computed(() =>
  props.lessons.length ? Math.round((doneCount.value / props.lessons.length) * 100) : 0,
)

function dotClass(l: WorkbenchLessonVO): string {
  if (l.status === 'COMPLETED') return 'done'
  if (l.status === 'PARTIAL') return 'partial'
  if (l.status === 'LEAVE' || l.pausedPending) return 'muted'
  return 'pending'
}

function readOnlyText(l: WorkbenchLessonVO): string {
  if (l.pausedPending) return enums.labelOf('lessonStatus', 'PAUSED_PENDING')
  return l.status === 'PENDING' ? '未到操作范围' : '已处理'
}
</script>

<template>
  <div class="panel timeline-card">
    <div class="panel-head br timeline-head">
      <div class="panel-title-wrap">
        <span class="panel-title">今日课表</span>
        <span class="panel-sub">{{ subText }}</span>
      </div>
      <div class="timeline-progress">
        <span class="num">{{ doneCount }}/{{ lessons.length }} 已完成</span>
        <span class="mini-track"><i :style="{ width: donePct + '%' }" /></span>
      </div>
    </div>
    <div v-loading="loading" class="timeline-body">
      <template v-if="lessons.length > 0">
        <div
          v-for="l in lessons"
          :key="l.lessonId"
          class="tl-item"
          :class="[dotClass(l), { 'agent-guided-lesson': guidedLessonId === l.lessonId }]"
          :data-lesson-id="l.lessonId"
        >
          <div class="tl-rail">
            <span class="tl-dot" />
            <span class="tl-line" />
          </div>
          <div class="tl-time num">{{ l.slotStart }}<small>{{ l.slotEnd }}</small></div>
          <div class="tl-main">
            <div class="tl-title">
              <strong>{{ l.studentName }}</strong>
              <span class="tl-subject">{{ l.subjectName }}</span>
              <el-tag v-if="l.isMakeup" type="warning" effect="plain">顺延</el-tag>
            </div>
            <div class="tl-meta">计划 {{ formatMinutes(l.plannedMinutes) }}<template v-if="l.pausedPending"> · 暂停待排</template></div>
          </div>
          <StatusTag kind="lesson" :code="l.status" :label="l.statusLabel" :paused="l.pausedPending" />
          <div class="tl-ops">
            <template v-if="l.operable">
              <el-button link type="primary" class="link-btn" @click="emit('complete', l)">完成</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" class="link-btn" @click="emit('partial', l)">部分上课</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" class="link-btn" @click="emit('leave', l)">请假</el-button>
            </template>
            <span v-else class="muted tl-readonly">{{ readOnlyText(l) }}</span>
          </div>
        </div>
      </template>
      <div v-else class="empty-line">今天没有课，可以安排备课或排课</div>
    </div>
  </div>
</template>

<style scoped>
.timeline-card {
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.timeline-head {
  justify-content: space-between;
  flex-shrink: 0;
}
.timeline-progress {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.mini-track {
  width: 72px;
  height: 5px;
  border-radius: 3px;
  background: var(--el-fill-color);
  overflow: hidden;
}
.mini-track i {
  display: block;
  height: 100%;
  background: var(--el-color-primary);
  transition: width 0.3s ease;
}
.timeline-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px 16px 12px;
}
.tl-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 10px;
  border-radius: 6px;
  border: 1px solid transparent;
  transition: background 0.15s, border-color 0.15s;
}
.tl-item:hover {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color-light);
}
/* 助手 daily 引导定位的高亮行（不改变任何操作按钮/权限） */
.tl-item.agent-guided-lesson {
  background: var(--el-color-warning-light-9);
}
.tl-rail {
  position: relative;
  width: 14px;
  align-self: stretch;
  display: flex;
  justify-content: center;
  flex-shrink: 0;
}
.tl-dot {
  position: absolute;
  top: 8px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--el-color-primary);
  box-shadow: 0 0 0 3px var(--el-color-primary-light-9);
}
.tl-item.done .tl-dot {
  background: var(--el-color-success);
  box-shadow: 0 0 0 3px var(--el-color-success-light-9);
}
.tl-item.partial .tl-dot {
  background: var(--el-color-warning);
  box-shadow: 0 0 0 3px var(--el-color-warning-light-9);
}
.tl-item.muted .tl-dot {
  background: var(--el-color-info-light-5);
  box-shadow: 0 0 0 3px var(--el-fill-color);
}
.tl-line {
  position: absolute;
  top: 20px;
  bottom: -14px;
  width: 1px;
  background: var(--el-border-color-light);
}
.tl-item:last-child .tl-line {
  display: none;
}
.tl-time {
  width: 54px;
  flex-shrink: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  line-height: 1.2;
}
.tl-time small {
  display: block;
  font-size: 11px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.tl-main {
  flex: 1;
  min-width: 0;
}
.tl-title {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.tl-title strong {
  font-size: 14px;
  color: var(--el-text-color-primary);
  font-weight: 600;
}
.tl-subject {
  font-size: 12px;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color);
  padding: 1px 6px;
  border-radius: 3px;
}
.tl-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 3px;
}
.tl-ops {
  flex-shrink: 0;
}
.tl-readonly {
  font-size: 12px;
}
</style>
